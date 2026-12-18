-- Migración 001 — esquema relacional y objeto-relacional del Anuario Digital.
--
-- Crea el tipo compuesto TIPO_UBICACION, las tablas CASAS, PERSONAJES y
-- NACIONALIDADES_CONFIRMADAS, y los disparadores que mantienen la coherencia
-- entre los valores provisionales (importados de PotterDB) y los confirmados
-- por el usuario. Las migraciones son inmutables: cualquier cambio se añade en
-- un archivo nuevo.

-- Tipo compuesto GPS: atributo nativo de PERSONAJES.ubicacion_muggle.
CREATE TYPE tipo_ubicacion AS (
    latitud NUMERIC(9, 6),
    longitud NUMERIC(9, 6),
    nombre_lugar VARCHAR(100)
);

COMMENT ON TYPE tipo_ubicacion IS
    'Ubicación GPS del personaje: coordenadas y nombre del lugar.';

CREATE TABLE casas (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    nombre VARCHAR(30) NOT NULL,
    CONSTRAINT casas_nombre_unico UNIQUE (nombre),
    CONSTRAINT casas_nombre_valido CHECK (btrim(nombre) <> ''),
    CONSTRAINT casas_nombre_permitido CHECK (
        nombre IN ('Gryffindor', 'Hufflepuff', 'Ravenclaw', 'Slytherin')
    )
);

COMMENT ON TABLE casas IS
    'Casas de Hogwarts. Solo admite las cuatro casas válidas; el personaje puede no tener casa.';

CREATE TABLE personajes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    fuente_id UUID,
    slug VARCHAR(160) NOT NULL,
    nombre VARCHAR(160) NOT NULL,
    casa_id UUID,
    rol VARCHAR(40),
    descripcion TEXT,
    fechanac_provisional TEXT,
    fechanac_confirmada DATE,
    nacionalidad_provisional TEXT,
    especie VARCHAR(60),
    genero VARCHAR(40),
    imagen_url TEXT,
    ubicacion_muggle tipo_ubicacion,
    creado_en TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_en TIMESTAMPTZ NOT NULL DEFAULT now(),
    version BIGINT NOT NULL DEFAULT 1,

    CONSTRAINT personajes_fuente_unica UNIQUE (fuente_id),
    CONSTRAINT personajes_slug_unico UNIQUE (slug),
    CONSTRAINT personajes_casa_fk FOREIGN KEY (casa_id) REFERENCES casas (id)
        ON UPDATE CASCADE ON DELETE SET NULL,
    CONSTRAINT personajes_nombre_valido CHECK (btrim(nombre) <> ''),
    CONSTRAINT personajes_slug_valido CHECK (slug ~ '^[a-z0-9]+(?:-[a-z0-9]+)*$'),
    CONSTRAINT personajes_version_positiva CHECK (version > 0),
    CONSTRAINT personajes_fecha_provisional_valida CHECK (
        fechanac_provisional IS NULL OR btrim(fechanac_provisional) <> ''
    ),
    CONSTRAINT personajes_nacionalidad_provisional_valida CHECK (
        nacionalidad_provisional IS NULL OR btrim(nacionalidad_provisional) <> ''
    ),
    -- Una fecha confirmada sustituye a la provisional: nunca conviven.
    CONSTRAINT personajes_fecha_exclusiva CHECK (
        fechanac_confirmada IS NULL OR fechanac_provisional IS NULL
    ),
    -- El compuesto puede ser NULL por completo, pero si existe debe estar
    -- completo y dentro de los rangos admitidos.
    CONSTRAINT personajes_ubicacion_valida CHECK (
        ubicacion_muggle IS NULL
        OR (
            (ubicacion_muggle).latitud IS NOT NULL
            AND (ubicacion_muggle).longitud IS NOT NULL
            AND (ubicacion_muggle).nombre_lugar IS NOT NULL
            AND (ubicacion_muggle).latitud BETWEEN -90 AND 90
            AND (ubicacion_muggle).longitud BETWEEN -180 AND 180
            AND btrim((ubicacion_muggle).nombre_lugar) <> ''
        )
    )
);

COMMENT ON TABLE personajes IS
    'Ficha estructurada de cada personaje: identidad, casa, rol y ubicación GPS.';
COMMENT ON COLUMN personajes.fuente_id IS
    'UUID del personaje en PotterDB. Nulo en los personajes creados localmente.';
COMMENT ON COLUMN personajes.fechanac_provisional IS
    'Fecha de nacimiento tal cual llega de la importación, como texto libre.';
COMMENT ON COLUMN personajes.fechanac_confirmada IS
    'Fecha de nacimiento confirmada por el usuario. Al rellenarla se borra la provisional.';
COMMENT ON COLUMN personajes.nacionalidad_provisional IS
    'Nacionalidad tal cual llega de la importación, como texto libre.';
COMMENT ON COLUMN personajes.ubicacion_muggle IS
    'Ubicación GPS (tipo compuesto TIPO_UBICACION); NULL si el personaje no tiene coordenadas.';

CREATE TABLE nacionalidades_confirmadas (
    personaje_id UUID NOT NULL,
    nacionalidad VARCHAR(60) NOT NULL,
    confirmada_en TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT nacionalidades_pk PRIMARY KEY (personaje_id, nacionalidad),
    CONSTRAINT nacionalidades_personaje_fk FOREIGN KEY (personaje_id)
        REFERENCES personajes (id) ON DELETE CASCADE,
    CONSTRAINT nacionalidades_nombre_valido CHECK (btrim(nacionalidad) <> '')
);

COMMENT ON TABLE nacionalidades_confirmadas IS
    'Nacionalidades confirmadas de un personaje: una o varias, elegidas en el combo box.';

-- Evita duplicados que solo difieren en mayúsculas o espacios.
CREATE UNIQUE INDEX nacionalidades_sin_mayusculas_idx
    ON nacionalidades_confirmadas (personaje_id, lower(btrim(nacionalidad)));

CREATE INDEX personajes_casa_idx ON personajes (casa_id);
-- Índice de expresión: permite filtrar por caja geográfica sin columnas extra.
CREATE INDEX personajes_ubicacion_idx
    ON personajes (((ubicacion_muggle).latitud), ((ubicacion_muggle).longitud));

-- Confirmar la fecha borra la provisional, también en la propia inserción.
CREATE FUNCTION personajes_confirmar_fecha() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.fechanac_confirmada IS NOT NULL THEN
        NEW.fechanac_provisional := NULL;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER personajes_fecha_confirmada
    BEFORE INSERT OR UPDATE ON personajes
    FOR EACH ROW EXECUTE FUNCTION personajes_confirmar_fecha();

-- Mantiene actualizado_en y la versión de bloqueo optimista en cada cambio.
CREATE FUNCTION personajes_marcar_actualizacion() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    -- clock_timestamp() y no now(): este último devuelve la hora de inicio de
    -- la transacción y dos cambios en la misma transacción quedarían iguales.
    NEW.actualizado_en := clock_timestamp();
    NEW.version := OLD.version + 1;
    RETURN NEW;
END;
$$;

CREATE TRIGGER personajes_marca_actualizacion
    BEFORE UPDATE ON personajes
    FOR EACH ROW EXECUTE FUNCTION personajes_marcar_actualizacion();

-- Confirmar una nacionalidad elimina la provisional del personaje.
CREATE FUNCTION nacionalidades_limpiar_provisional() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE personajes
       SET nacionalidad_provisional = NULL
     WHERE id = NEW.personaje_id
       AND nacionalidad_provisional IS NOT NULL;
    RETURN NULL;
END;
$$;

CREATE TRIGGER nacionalidades_confirmadas_limpiar_provisional
    AFTER INSERT ON nacionalidades_confirmadas
    FOR EACH ROW EXECUTE FUNCTION nacionalidades_limpiar_provisional();
