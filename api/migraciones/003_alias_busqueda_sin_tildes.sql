-- Migración 003 — alias de personaje y búsqueda sin tildes (R3-12).
--
-- Un personaje puede tener varios alias («El niño que vivió», «El Elegido»). La
-- búsqueda del listado ignora tildes y mayúsculas tanto en el nombre como en los
-- alias, de ahí la extensión UNACCENT. La tabla sigue el patrón de
-- NACIONALIDADES_CONFIRMADAS: clave compuesta y borrado en cascada con la ficha.

CREATE EXTENSION IF NOT EXISTS unaccent;

CREATE TABLE alias_personajes (
    personaje_id UUID NOT NULL,
    alias VARCHAR(160) NOT NULL,
    registrado_en TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT alias_personajes_pk PRIMARY KEY (personaje_id, alias),
    CONSTRAINT alias_personajes_personaje_fk FOREIGN KEY (personaje_id)
        REFERENCES personajes (id) ON DELETE CASCADE,
    CONSTRAINT alias_personajes_alias_valido CHECK (btrim(alias) <> '')
);

COMMENT ON TABLE alias_personajes IS
    'Alias conocidos de un personaje. El listado busca y filtra por ellos.';

-- Evita duplicados que solo difieren en mayúsculas o espacios.
CREATE UNIQUE INDEX alias_personajes_sin_mayusculas_idx
    ON alias_personajes (personaje_id, lower(btrim(alias)));

-- Apoyo al filtro por alias. La búsqueda parcial aplica UNACCENT en la consulta:
-- la función no es IMMUTABLE, así que no puede usarse en un índice de expresión
-- sin envolverla, y con el volumen del anuario no aporta.
CREATE INDEX alias_personajes_alias_idx
    ON alias_personajes (lower(btrim(alias)));
