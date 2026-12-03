-- Migración 005 — medios de la ficha: retrato vigente y galería (R3-17).
--
-- Guarda los metadatos de cada archivo subido con multipart y su ruta relativa
-- al directorio de almacenamiento. El archivo en disco se nombra con un UUID
-- generado por la API, de modo que el nombre original del cliente nunca toca el
-- sistema de ficheros; la ruta se compone como medios/<personaje>/<uuid>.<ext>.
--
-- El índice parcial MEDIOS_UN_PERFIL_POR_PERSONAJE garantiza que cada ficha
-- tenga como mucho un retrato vigente: subir otro perfil borra el anterior en la
-- misma transacción. La clave foránea en cascada evita que queden referencias a
-- medios de una ficha que ya no existe.

CREATE TABLE medios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    personaje_id UUID NOT NULL,
    tipo VARCHAR(10) NOT NULL,
    mime VARCHAR(60) NOT NULL,
    bytes INTEGER NOT NULL,
    ruta TEXT NOT NULL,
    ancho INTEGER,
    alto INTEGER,
    creado_en TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT medios_personaje_fk FOREIGN KEY (personaje_id)
        REFERENCES personajes (id) ON DELETE CASCADE,
    CONSTRAINT medios_tipo_valido CHECK (tipo IN ('perfil', 'galeria')),
    -- El MIME es el real, detectado leyendo la cabecera del archivo.
    CONSTRAINT medios_mime_valido CHECK (mime IN ('image/jpeg', 'image/png')),
    -- Mismo límite que MAXIMO_BYTES del dominio (25 MiB).
    CONSTRAINT medios_bytes_validos CHECK (bytes > 0 AND bytes <= 26214400),
    CONSTRAINT medios_ruta_valida CHECK (
        btrim(ruta) <> ''
        AND ruta !~ '^/'
        AND ruta !~ '(^|/)\.\.(/|$)'
    ),
    CONSTRAINT medios_dimensiones_validas CHECK (
        (ancho IS NULL OR ancho > 0)
        AND (alto IS NULL OR alto > 0)
    )
);

COMMENT ON TABLE medios IS
    'Metadatos de los archivos multimedia de una ficha: retrato vigente o galería.';
COMMENT ON COLUMN medios.tipo IS
    'perfil para el retrato vigente (uno por ficha) y galeria para las imágenes adicionales.';
COMMENT ON COLUMN medios.mime IS
    'Tipo MIME real detectado al leer el archivo, no el declarado por el cliente.';
COMMENT ON COLUMN medios.ruta IS
    'Ruta relativa al directorio de almacenamiento; el nombre lo genera la API.';

CREATE UNIQUE INDEX medios_ruta_unica ON medios (ruta);

-- Un único retrato vigente por personaje.
CREATE UNIQUE INDEX medios_un_perfil_por_personaje
    ON medios (personaje_id)
    WHERE tipo = 'perfil';

CREATE INDEX medios_personaje_idx ON medios (personaje_id, tipo, creado_en);
