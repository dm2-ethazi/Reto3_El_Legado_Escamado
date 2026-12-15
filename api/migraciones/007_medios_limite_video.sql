-- Migración 007 — límite de tamaño propio para los vídeos.
--
-- El CHECK de la migración 005 fijaba 25 MiB para cualquier medio. Un vídeo de
-- 60 s grabado con el móvil puede superar ese tamaño, así que el tope depende
-- ahora del tipo: 25 MiB (26 214 400 bytes) en imágenes y 50 MiB
-- (52 428 800 bytes) en vídeos. Se recrea la restricción; las filas existentes
-- ya la cumplen.

ALTER TABLE medios DROP CONSTRAINT medios_bytes_validos;

ALTER TABLE medios
    ADD CONSTRAINT medios_bytes_validos CHECK (
        bytes > 0
        AND bytes <= CASE WHEN tipo = 'video' THEN 52428800 ELSE 26214400 END
    );

COMMENT ON CONSTRAINT medios_bytes_validos ON medios IS
    'Tamaño máximo por fila: 25 MiB en imágenes y 50 MiB en vídeos.';
