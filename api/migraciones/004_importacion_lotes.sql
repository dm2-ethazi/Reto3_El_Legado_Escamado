-- Migración 004 — lotes de importación de PotterDB (R3-15).
--
-- Registra cada ejecución de la importación con su estado, los recuentos de la
-- descarga y las huellas SHA-256 de los artefactos (páginas, CSV, XML y
-- binario). Un lote sólo pasa a COMPLETADO cuando todos los pasos terminan; un
-- fallo lo deja FALLIDO con su motivo y sin ningún personaje escrito, de modo
-- que nunca queda un lote parcial confirmado.
--
-- SINCRONIZACIONES guarda de qué lote y con qué huella salió cada ficha, lo que
-- permite reimportar conservando el UUID y comprobando que no se duplica nada.

CREATE TABLE lotes (
    id UUID PRIMARY KEY,
    origen TEXT NOT NULL,
    estado TEXT NOT NULL DEFAULT 'en_curso',
    paginas INTEGER NOT NULL DEFAULT 0,
    registros INTEGER NOT NULL DEFAULT 0,
    aceptados INTEGER NOT NULL DEFAULT 0,
    rechazados INTEGER NOT NULL DEFAULT 0,
    huella_paginas TEXT,
    huella_csv TEXT,
    huella_xml TEXT,
    huella_binario TEXT,
    ruta_binario TEXT,
    detalle TEXT,
    iniciado_en TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmado_en TIMESTAMPTZ,

    CONSTRAINT lotes_estado_valido CHECK (
        estado IN ('en_curso', 'completado', 'fallido')
    ),
    CONSTRAINT lotes_origen_valido CHECK (btrim(origen) <> ''),
    CONSTRAINT lotes_recuentos_validos CHECK (
        paginas >= 0
        AND registros >= 0
        AND aceptados >= 0
        AND rechazados >= 0
        AND aceptados + rechazados = registros
    ),
    -- Un lote confirmado tiene fecha de confirmación y ninguno más la tiene.
    CONSTRAINT lotes_confirmacion_coherente CHECK (
        (estado = 'completado') = (confirmado_en IS NOT NULL)
    ),
    CONSTRAINT lotes_fallo_con_motivo CHECK (
        estado <> 'fallido' OR btrim(detalle) <> ''
    )
);

COMMENT ON TABLE lotes IS
    'Una ejecución de la importación de PotterDB, con estado, recuentos y huellas.';
COMMENT ON COLUMN lotes.estado IS
    'en_curso mientras se escribe; completado sólo si todos los pasos terminaron; fallido con motivo.';
COMMENT ON COLUMN lotes.huella_paginas IS
    'SHA-256 de la lista ordenada de (página, huella) del JSON original de cada página.';
COMMENT ON COLUMN lotes.ruta_binario IS
    'Ruta relativa al directorio de almacenamiento del binario versionado con HMAC.';

CREATE INDEX lotes_estado_idx ON lotes (estado);

-- Una fila por página descargada: permite cotejar un lote multipágina por
-- número, recuento y huella del JSON original (A-03 a A-07).
CREATE TABLE lote_paginas (
    lote_id UUID NOT NULL,
    numero INTEGER NOT NULL,
    url TEXT NOT NULL,
    registros INTEGER NOT NULL,
    huella TEXT NOT NULL,

    CONSTRAINT lote_paginas_pk PRIMARY KEY (lote_id, numero),
    CONSTRAINT lote_paginas_lote_fk FOREIGN KEY (lote_id)
        REFERENCES lotes (id) ON DELETE CASCADE,
    CONSTRAINT lote_paginas_numero_positivo CHECK (numero > 0),
    CONSTRAINT lote_paginas_registros_validos CHECK (registros >= 0),
    CONSTRAINT lote_paginas_huella_valida CHECK (huella ~ '^[0-9a-f]{64}$')
);

COMMENT ON TABLE lote_paginas IS
    'Páginas descargadas en un lote: número, URL, recuento y huella del JSON original.';

CREATE TABLE sincronizaciones (
    fuente_id UUID PRIMARY KEY,
    personaje_id UUID NOT NULL,
    lote_id UUID,
    huella TEXT NOT NULL,
    importado_en TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT sincronizaciones_personaje_fk FOREIGN KEY (personaje_id)
        REFERENCES personajes (id) ON DELETE CASCADE,
    CONSTRAINT sincronizaciones_lote_fk FOREIGN KEY (lote_id)
        REFERENCES lotes (id) ON DELETE SET NULL,
    CONSTRAINT sincronizaciones_huella_valida CHECK (huella ~ '^[0-9a-f]{64}$')
);

COMMENT ON TABLE sincronizaciones IS
    'Origen de cada ficha importada: lote y huella del registro de PotterDB que la produjo.';

CREATE INDEX sincronizaciones_personaje_idx ON sincronizaciones (personaje_id);
CREATE INDEX sincronizaciones_lote_idx ON sincronizaciones (lote_id);
