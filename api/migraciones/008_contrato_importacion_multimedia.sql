-- Migración 008 — contrato de importación, control de campos, operaciones
-- pendientes, identidades/bajas y revisión de medios.
--
-- 1. LOTES recibe una secuencia monotónica única y un índice parcial que
--    impide dos lotes `en_curso` a la vez.
-- 2. La tabla antigua de procedencia por ficha pasa a llamarse
--    SINCRONIZACIONES_FICHAS; SINCRONIZACIONES guarda la cabecera de cada
--    lote con el formato del contrato (secuencia, origen, inicio, fin, estado,
--    insertados, actualizados y errores).
-- 3. CONTROL_CAMPOS guarda la precedencia por campo y por secuencia.
-- 4. OPERACIONES_PENDIENTES coordina las escrituras entre PostgreSQL y BaseX.
-- 5. IDENTIDADES conserva la correspondencia fuente_id → personaje_id y la
--    marca de baja para no resucitar fichas borradas.
-- 6. MEDIOS recibe la revisión que exige If-Match al eliminar.

ALTER TABLE lotes ADD COLUMN secuencia BIGSERIAL;
ALTER TABLE lotes ADD CONSTRAINT lotes_secuencia_unica UNIQUE (secuencia);
CREATE UNIQUE INDEX lotes_un_activo ON lotes (estado) WHERE estado = 'en_curso';

ALTER TABLE sincronizaciones RENAME TO sincronizaciones_fichas;

CREATE TABLE sincronizaciones (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    secuencia BIGINT NOT NULL UNIQUE,
    origen TEXT NOT NULL,
    inicio TIMESTAMPTZ NOT NULL DEFAULT now(),
    fin TIMESTAMPTZ,
    estado TEXT NOT NULL DEFAULT 'en_curso',
    insertados INTEGER NOT NULL DEFAULT 0,
    actualizados INTEGER NOT NULL DEFAULT 0,
    errores INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT sincronizaciones_estado_valido CHECK (
        estado IN ('en_curso', 'completado', 'fallido')
    ),
    CONSTRAINT sincronizaciones_recuentos_validos CHECK (
        insertados >= 0 AND actualizados >= 0 AND errores >= 0
    )
);

COMMENT ON TABLE sincronizaciones IS
    'Cabecera de cada lote sincronizado: secuencia única, origen, estado y recuentos.';

CREATE TABLE control_campos (
    personaje_id UUID NOT NULL,
    campo TEXT NOT NULL,
    modificado_localmente BOOLEAN NOT NULL DEFAULT false,
    modificado_en TIMESTAMPTZ,
    ultimo_lote_id UUID,
    secuencia_externa BIGINT,
    version INTEGER NOT NULL DEFAULT 1,
    estado_valor TEXT NOT NULL DEFAULT 'presente',

    CONSTRAINT control_campos_pk PRIMARY KEY (personaje_id, campo),
    CONSTRAINT control_campos_personaje_fk FOREIGN KEY (personaje_id)
        REFERENCES personajes (id) ON DELETE CASCADE,
    CONSTRAINT control_campos_lote_fk FOREIGN KEY (ultimo_lote_id)
        REFERENCES lotes (id) ON DELETE SET NULL,
    CONSTRAINT control_campos_campo_valido CHECK (btrim(campo) <> ''),
    CONSTRAINT control_campos_version_valida CHECK (version >= 1),
    CONSTRAINT control_campos_estado_valido CHECK (
        estado_valor IN ('presente', 'nulo_intencional', 'perdido')
    )
);

COMMENT ON TABLE control_campos IS
    'Precedencia por campo: marca local, última secuencia externa aplicada y estado del valor.';

CREATE TABLE operaciones_pendientes (
    operacion_id UUID PRIMARY KEY,
    lote_id UUID,
    personaje_id UUID,
    fase TEXT NOT NULL,
    estado TEXT NOT NULL DEFAULT 'PENDIENTE',
    version INTEGER,
    datos_operacion JSONB NOT NULL DEFAULT '{}'::jsonb,
    intentos INTEGER NOT NULL DEFAULT 0,
    ultimo_error TEXT,
    actualizado_en TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT operaciones_lote_fk FOREIGN KEY (lote_id)
        REFERENCES lotes (id) ON DELETE SET NULL,
    CONSTRAINT operaciones_fase_valida CHECK (btrim(fase) <> ''),
    CONSTRAINT operaciones_estado_valido CHECK (
        estado IN ('PENDIENTE', 'PARCIAL', 'COMPLETADO', 'FALLIDO')
    ),
    CONSTRAINT operaciones_intentos_validos CHECK (intentos >= 0)
);

COMMENT ON TABLE operaciones_pendientes IS
    'Registro persistente de operaciones coordinadas entre PostgreSQL y BaseX.';

CREATE INDEX operaciones_pendientes_personaje_idx
    ON operaciones_pendientes (personaje_id, estado);
CREATE INDEX operaciones_pendientes_lote_idx
    ON operaciones_pendientes (lote_id, estado);

CREATE TABLE identidades (
    fuente_id UUID PRIMARY KEY,
    personaje_id UUID NOT NULL,
    baja_en TIMESTAMPTZ
);

COMMENT ON TABLE identidades IS
    'Correspondencia estable fuente_id → personaje_id y marca de baja para impedir resurrecciones.';

CREATE INDEX identidades_personaje_idx ON identidades (personaje_id);

ALTER TABLE medios
    ADD COLUMN revision INTEGER NOT NULL DEFAULT 1;

ALTER TABLE medios
    ADD CONSTRAINT medios_revision_valida CHECK (revision >= 1);
