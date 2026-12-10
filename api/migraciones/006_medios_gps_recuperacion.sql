-- Migración 006 — medios validados, GPS con fecha y origen y recuperación de
-- lotes (R3-25).
--
-- 1. El tipo compuesto TIPO_UBICACION registra CUÁNDO y CÓMO se fijó el GPS. La
--    API escribe `local`; el importador, `importacion`. Las coordenadas que ya
--    existían conservan sus valores y quedan con origen NULL hasta que se
--    vuelvan a escribir.
-- 2. MEDIOS admite vídeos: TIPO = 'video', MIME de vídeo, la duración real en
--    segundos (obligatoria en los vídeos y nula en las imágenes) y la huella
--    SHA-256 del archivo, que coteja el contenido de disco con la fila.
-- 3. La huella se indexa para detectar duplicados y para la limpieza de
--    referencias huérfanas.

-- ---------------------------------------------------------------------------
-- 1. GPS: fecha de actualización y origen dentro del compuesto
-- ---------------------------------------------------------------------------

ALTER TYPE tipo_ubicacion ADD ATTRIBUTE actualizada_en TIMESTAMPTZ CASCADE;
ALTER TYPE tipo_ubicacion ADD ATTRIBUTE origen VARCHAR(40) CASCADE;

COMMENT ON TYPE tipo_ubicacion IS
    'Ubicación GPS del personaje: coordenadas, nombre del lugar, fecha de la última escritura y su origen.';

ALTER TABLE personajes
    ADD CONSTRAINT personajes_ubicacion_origen_valido CHECK (
        ubicacion_muggle IS NULL
        OR (ubicacion_muggle).origen IS NULL
        OR (ubicacion_muggle).origen IN ('local', 'importacion')
    );

-- ---------------------------------------------------------------------------
-- 2. Medios: vídeo, duración y huella
-- ---------------------------------------------------------------------------

ALTER TABLE medios
    ADD COLUMN duracion_segundos NUMERIC(8, 3),
    ADD COLUMN huella CHAR(64);

ALTER TABLE medios DROP CONSTRAINT medios_tipo_valido;
ALTER TABLE medios DROP CONSTRAINT medios_mime_valido;

ALTER TABLE medios
    ADD CONSTRAINT medios_tipo_valido CHECK (tipo IN ('perfil', 'galeria', 'video')),
    ADD CONSTRAINT medios_mime_valido CHECK (
        mime IN ('image/jpeg', 'image/png', 'video/mp4', 'video/webm')
    ),
    -- El tipo, el MIME y la duración tienen que contar la misma historia: un
    -- vídeo siempre trae duración y una imagen nunca.
    ADD CONSTRAINT medios_formato_coherente CHECK (
        (tipo = 'video') = (mime LIKE 'video/%')
        AND (tipo = 'video') = (duracion_segundos IS NOT NULL)
    ),
    -- Mismo tope que DURACION_MAXIMA_SEGUNDOS del dominio (60 s).
    ADD CONSTRAINT medios_duracion_valida CHECK (
        duracion_segundos IS NULL
        OR (duracion_segundos > 0 AND duracion_segundos <= 60)
    ),
    ADD CONSTRAINT medios_huella_valida CHECK (
        huella IS NULL OR huella ~ '^[0-9a-f]{64}$'
    );

COMMENT ON COLUMN medios.tipo IS
    'perfil para el retrato vigente (uno por ficha), galeria para las imágenes adicionales y video para los archivos de vídeo.';
COMMENT ON COLUMN medios.duracion_segundos IS
    'Duración real leída del archivo de vídeo; NULL en las imágenes.';
COMMENT ON COLUMN medios.huella IS
    'SHA-256 del contenido: coteja el archivo del almacén con su fila.';

CREATE INDEX medios_huella_idx ON medios (huella);
