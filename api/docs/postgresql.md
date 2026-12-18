# PostgreSQL en R3-04 — esquema, CASAS y GPS

Documentación del esquema relacional y objeto-relacional que enlaza fichas,
casas y ubicaciones. Cubre las tareas del issue R3-04: migraciones con UUID,
`fuente_id` único, casa opcional con las cuatro casas iniciales, el tipo
compuesto `TIPO_UBICACION` y la justificación frente a una tabla auxiliar 1:1.

## 1. Migraciones

Las migraciones viven en `api/migraciones/` y son inmutables: cada archivo se
aplica una sola vez y se registra en `migraciones_aplicadas` con su suma SHA-256.
Editar una migración ya aplicada se rechaza; los cambios se añaden en un archivo
nuevo.

| Versión | Archivo | Contenido |
| --- | --- | --- |
| 001 | `001_esquema_inicial.sql` | Tipo `tipo_ubicacion`, tablas `casas`, `personajes` y `nacionalidades_confirmadas`, restricciones, índices y disparadores |
| 002 | `002_casas_iniciales.sql` | Las cuatro casas válidas con UUID fijos |
| 003 | `003_alias_busqueda_sin_tildes.sql` | Extensión `unaccent` y tabla `alias_personajes` (R3-12) |
| 004 | `004_importacion_lotes.sql` | Tablas `lotes`, `lote_paginas` y `sincronizaciones` de la importación (R3-15) |
| 005 | `005_multimedia.sql` | Tabla `medios` con un único retrato vigente por ficha (R3-17) |
| 006 | `006_medios_gps_recuperacion.sql` | GPS con fecha y origen, vídeos con duración y huella en `medios` (R3-25) |
| 007 | `007_medios_limite_video.sql` | Tope de tamaño por tipo: 25 MiB en imágenes y 50 MiB en vídeos |
| 008 | `008_contrato_importacion_multimedia.sql` | Secuencia y lote único activo, `sincronizaciones` del contrato, `sincronizaciones_fichas`, `control_campos`, `operaciones_pendientes`, `identidades` y `medios.revision` |

Aplicación manual:

```bash
cd api && .venv/Scripts/python.exe -m app.db.migrador
```

En Docker la aplica el servicio de un solo uso `migraciones`; la API espera a que
termine correctamente (`service_completed_successfully`) antes de arrancar.

## 2. Tablas y restricciones

### CASAS

| Columna | Tipo | Restricción |
| --- | --- | --- |
| `id` | UUID | PK, `gen_random_uuid()` |
| `nombre` | VARCHAR(30) | UNIQUE, no vacío y limitado a las cuatro casas |

Solo admite `Gryffindor`, `Hufflepuff`, `Ravenclaw` y `Slytherin`. La casa del
personaje es opcional (`casa_id` NULL).

### PERSONAJES

| Columna | Tipo | Notas |
| --- | --- | --- |
| `id` | UUID | PK; identidad interna estable |
| `fuente_id` | UUID | UNIQUE, NULL en personajes creados localmente |
| `slug` | VARCHAR(160) | UNIQUE, `^[a-z0-9]+(?:-[a-z0-9]+)*$` |
| `nombre` | VARCHAR(160) | NOT NULL, no vacío |
| `casa_id` | UUID | FK a `casas`, `ON DELETE SET NULL` |
| `rol` | VARCHAR(40) | `alumno`, `profesor`, … |
| `descripcion` | TEXT | |
| `fechanac_provisional` | TEXT | fecha tal cual llega de PotterDB |
| `fechanac_confirmada` | DATE | fecha confirmada por el usuario |
| `nacionalidad_provisional` | TEXT | nacionalidad tal cual llega de PotterDB |
| `especie`, `genero` | VARCHAR | |
| `imagen_url` | TEXT | |
| `ubicacion_muggle` | `tipo_ubicacion` | compuesto GPS, NULL si no hay datos |
| `creado_en`, `actualizado_en` | TIMESTAMPTZ | |
| `version` | BIGINT | bloqueo optimista; el disparador la incrementa |

Restricciones destacadas:

- `personajes_ubicacion_valida`: si el compuesto no es NULL, exige los tres
  subcampos, latitud en [-90, 90], longitud en [-180, 180] y nombre no vacío.
- `personajes_fecha_exclusiva`: una fecha confirmada nunca convive con una
  provisional.
- `personajes_fuente_unica` y `personajes_slug_unico`: evitan duplicados de
  importación y de URL.

Índices: `personajes_casa_idx` (filtros por casa) y `personajes_ubicacion_idx`,
índice de expresión sobre `((ubicacion_muggle).latitud)` y
`((ubicacion_muggle).longitud)` para las cajas geográficas del cliente Android.

### NACIONALIDADES_CONFIRMADAS

| Columna | Tipo | Restricción |
| --- | --- | --- |
| `personaje_id` | UUID | FK a `personajes`, `ON DELETE CASCADE` |
| `nacionalidad` | VARCHAR(60) | PK compuesta con el personaje, no vacía |
| `confirmada_en` | TIMESTAMPTZ | |

Es la parte confirmada de la nacionalidad: un personaje puede tener varias
(selección múltiple del combo box). Un índice único sobre
`(personaje_id, lower(btrim(nacionalidad)))` impide duplicados que solo cambian
mayúsculas o espacios.

### ALIAS_PERSONAJES

| Columna | Tipo | Restricción |
| --- | --- | --- |
| `personaje_id` | UUID | FK a `personajes`, `ON DELETE CASCADE` |
| `alias` | VARCHAR(160) | PK compuesta con el personaje, no vacía |
| `registrado_en` | TIMESTAMPTZ | |

Apodos confirmados del personaje («El niño que vivió»). Un alias se puede
compartir entre personajes, así que la unicidad es por pareja personaje-alias,
con un índice único sobre `(personaje_id, lower(btrim(alias)))` que impide
duplicados que solo cambian mayúsculas o espacios.

La migración 003 crea además la extensión `unaccent`, que es lo que permite que
`alias=nino` encuentre `El niño que vivió`. `unaccent` no es `IMMUTABLE`, así que
no se usa en índices: el filtro aplica `unaccent(lower(...))` en la consulta y el
volumen del anuario no justifica envolverla. Al ser una búsqueda parcial, el
filtro no puede apoyarse en `alias_personajes_alias_idx`; recorrer los alias de
cada personaje sigue siendo despreciable con estas cifras.

## 3. Valores provisionales y confirmados

Flujo acordado con el equipo:

1. La importación de PotterDB escribe `fechanac_provisional` y
   `nacionalidad_provisional` como texto, sin interpretar formatos ambiguos
   (`c. 1980`, `31 de julio de 1980`).
2. El usuario confirma. Al escribir `fechanac_confirmada`, el disparador
   `personajes_fecha_confirmada` borra la provisional, también en la propia
   inserción; la restricción `personajes_fecha_exclusiva` lo garantiza después.
3. Al insertar una fila en `nacionalidades_confirmadas`, el disparador
   `nacionalidades_limpiar_provisional` borra `nacionalidad_provisional`.
4. `personajes_marcar_actualizacion` actualiza `actualizado_en` con
   `clock_timestamp()` (no `now()`, que devuelve la hora de inicio de la
   transacción) e incrementa `version`.

## 4. Tipo compuesto GPS

```sql
CREATE TYPE tipo_ubicacion AS (
    latitud NUMERIC(9, 6),
    longitud NUMERIC(9, 6),
    nombre_lugar VARCHAR(100),
    actualizada_en TIMESTAMPTZ,
    origen VARCHAR(40)
);
```

Las dos últimas columnas las añade la migración 006 con
`ALTER TYPE … ADD ATTRIBUTE … CASCADE`: `actualizada_en` guarda cuándo se
escribió el GPS y `origen` dice de dónde salió (`local` lo escribe la API e
`importacion` el importador). Una ubicación anterior a 006 conserva sus
coordenadas y queda con `origen` nulo hasta que se vuelva a escribir.

### Por qué un compuesto y no una tabla auxiliar 1:1

La ubicación no es una entidad: no tiene identidad propia, no se comparte entre
personajes y siempre se lee junto a la ficha. Una tabla `ubicaciones 1:1`
obligaría a un `JOIN` en cada consulta, añadiría una FK y un riesgo de huérfanos
que nadie necesita, y no aportaría atributos propios. El compuesto:

- se guarda en la misma fila, así que leer la ficha no requiere `JOIN`;
- expresa la semántica real: **o hay ubicación completa, o no hay ninguna**;
- permite reemplazar la ubicación completa con un solo `UPDATE` atómico;
- distingue `NULL` (sin ubicación) de un compuesto con subcampos nulos, algo que
  tres columnas sueltas no distinguen.

Limitaciones asumidas y documentadas: un tipo compuesto no admite `CHECK` en su
definición, por eso las reglas viven en `personajes_ubicacion_valida`; y no se
puede indexar un subcampo directamente, de ahí el índice de expresión.

### Adaptación con psycopg

`app/db/tipos.py` registra el tipo en cada conexión:

```python
informacion = CompositeInfo.fetch(conexion, "tipo_ubicacion")
register_composite(
    informacion,
    conexion,
    factory=Ubicacion,
    make_object=lambda valores, _info: Ubicacion(*valores),
    make_sequence=lambda ubicacion, _info: ubicacion.a_secuencia(),
)
```

Con eso, `SELECT ubicacion_muggle` devuelve una instancia de `Ubicacion` y pasar
una `Ubicacion` como parámetro la serializa como `(latitud, longitud,
nombre_lugar, actualizada_en, origen)`, sin construir el `ROW` a mano. El orden
importa: es el de `ALTER TYPE`. Si el tipo aún no existe (base sin migrar),
`registrar_tipos` devuelve `False`.

## 5. Consultas de prueba

Inserción con GPS:

```sql
INSERT INTO personajes (slug, nombre, rol, ubicacion_muggle)
VALUES ('harry-potter', 'Harry Potter', 'alumno',
        ROW(51.507351, -0.127758, 'Londres', now(), 'local')::tipo_ubicacion);
```

Lectura de subcampos:

```sql
SELECT (ubicacion_muggle).latitud, (ubicacion_muggle).longitud,
       (ubicacion_muggle).nombre_lugar
  FROM personajes WHERE slug = 'harry-potter';
```

Actualización de la ubicación completa:

```sql
UPDATE personajes
   SET ubicacion_muggle = ROW(
           41.387397, 2.168568, 'Barcelona', now(), 'local'
       )::tipo_ubicacion
 WHERE slug = 'harry-potter';
```

Filtrado por caja geográfica (punto A-11 del cliente Android):

```sql
SELECT nombre
  FROM personajes
 WHERE (ubicacion_muggle).latitud BETWEEN 35 AND 45
   AND (ubicacion_muggle).longitud BETWEEN -5 AND 5;
```

Eliminación:

```sql
UPDATE personajes SET ubicacion_muggle = NULL WHERE slug = 'harry-potter';
```

Diferencia entre compuesto nulo y compuesto parcial:

```sql
SELECT ROW(NULL, NULL, NULL, NULL, NULL)::tipo_ubicacion IS NULL,  -- true
       ROW(NULL, 1, 'Sitio', NULL, 'local')::tipo_ubicacion IS NULL;  -- false
```

Fechas y nacionalidades:

```sql
UPDATE personajes SET fechanac_provisional = 'c. 1980' WHERE slug = 'harry-potter';
UPDATE personajes SET fechanac_confirmada = DATE '1980-07-31' WHERE slug = 'harry-potter';
-- fechanac_provisional queda NULL

INSERT INTO nacionalidades_confirmadas (personaje_id, nacionalidad)
SELECT id, 'británica' FROM personajes WHERE slug = 'harry-potter';
-- nacionalidad_provisional del personaje queda NULL
```

## 6. Verificación ejecutada

Con PostgreSQL 16 en Docker y `POSTGRES_PUERTO=55432`:

| Comprobación | Resultado |
| --- | --- |
| `python -m app.db.migrador` (instalación limpia) | aplica 001 y 002 |
| Segunda ejecución del migrador | «La base de datos ya estaba al día» |
| `pytest` | 31 pruebas en verde |
| Ficha sin casa | aceptada, `casa_id = NULL` |
| FK de casa inexistente | `ForeignKeyViolation` |
| GPS insertar/leer/actualizar/filtrar/eliminar | correcto, subcampos y compuesto devueltos como `Ubicacion` |
| Compuesto incompleto o fuera de rango | `CheckViolation` |
| Fecha confirmada | borra la provisional, incluso al insertar |
| Nacionalidades múltiples | se guardan y borran la provisional |
| Duplicado con mayúsculas | `UniqueViolation` |
| `docker restart` de PostgreSQL | datos, tipo y migraciones intactos |
| Migrador dentro de la imagen | aplica ambas migraciones en una base vacía |

Pendiente de ejecutar por el equipo: `docker compose up --build -d` completo
(API + PostgreSQL + BaseX + migraciones). En este equipo hay un contenedor
`anuario-postgres` detenido perteneciente a otra copia del repositorio
(`Desktop/Reto3/api`) cuyo nombre choca con el de este proyecto.

## 7. Importación y control de sincronización (migraciones 004 y 008)

La importación de R3-15 añade tres tablas en la migración 004 y la migración 008
las adapta al contrato. El detalle del flujo está en
[importacion.md](importacion.md).

| Tabla | Contenido |
| --- | --- |
| `lotes` | Una fila por ejecución: estado (`en_curso`, `completado`, `fallido`), `secuencia` única, recuentos y huellas de páginas, CSV, XML y binario, ruta del binario, motivo del fallo y fechas |
| `lote_paginas` | Una fila por página descargada: número, URL, recuento y huella SHA-256 del JSON original |
| `sincronizaciones` | Cabecera de cada lote: `secuencia` única, `origen`, `inicio`, `fin`, `estado`, `insertados`, `actualizados` y `errores` |
| `sincronizaciones_fichas` | Procedencia de cada ficha: `fuente_id`, `personaje_id`, lote y huella del registro de PotterDB; es la antigua `sincronizaciones`, renombrada en 008 |
| `control_campos` | Precedencia por campo: clave `(personaje_id, campo)`, marca `modificado_localmente`, `modificado_en`, `ultimo_lote_id`, `secuencia_externa`, `version` y `estado_valor` |
| `operaciones_pendientes` | Coordinación entre almacenes: `operacion_id`, `lote_id`, `personaje_id`, fase (`CSV`, `BASEX`, `BINARIO`, `POSTGRESQL`), `estado`, `version`, `datos_operacion`, `intentos`, `ultimo_error` y `actualizado_en` |
| `identidades` | Correspondencia `fuente_id` → `personaje_id` con marca de baja `baja_en` |

Restricciones destacadas: `aceptados + rechazados = registros`; un lote
`completado` siempre tiene `confirmado_en` y ninguno más lo tiene; un lote
`fallido` siempre tiene `detalle`; las huellas son 64 caracteres hexadecimales.
La migración 008 añade el índice único `lotes_secuencia_unica` y el índice
parcial único `lotes_un_activo` sobre `estado = 'en_curso'`, de modo que solo
hay un lote activo a la vez. También añade las restricciones de `control_campos`
(clave única por personaje y campo, campo no vacío, versión positiva y estados
`presente`, `nulo_intencional` o `perdido`) y de `operaciones_pendientes`
(estado admitido, fase no vacía e intentos no negativos). `identidades` tiene
`fuente_id` como clave primaria y un índice por `personaje_id`.

**Binario del lote.** El formato es la versión 3: cabecera `ANUBIN` con versión,
UUID del lote, `secuencia` y recuento firmados con HMAC-SHA256, y cuerpo
MessagePack con un mapa `version`, `lote_id`, `secuencia`, `fecha`, `recuento`
y `personajes` (fichas normalizadas). La recuperación verifica la firma, el lote,
la secuencia y el recuento antes de deserializar el cuerpo.

**Upsert con control por campo.** Cada campo importable se actualiza solo si
`control_campos` no lo marca como modificado localmente y su
`secuencia_externa` no es posterior a la secuencia del lote. Un valor ausente o
`null` del origen no borra un dato existente, el slug y el GPS se conservan y
los alias locales no se borran. La importación registra la secuencia en
`control_campos` y en la cabecera de `sincronizaciones`; una baja con `baja_en`
no nulo en `identidades` impide resucitar la ficha.

**Detección de la ficha existente.** Antes del upsert, el importador busca cada
registro entre las fichas ya importadas (`fuente_id` no nulo) por `fuente_id`, por
`slug`, por nombre normalizado (`unaccent` y minúsculas) con
`fechanac_provisional` o por nombre normalizado con `imagen_url`. Si la encuentra
con otro `fuente_id`, conserva el UUID, el slug y los datos locales, y reasigna el
`fuente_id` en `personajes`, `identidades` y `sincronizaciones_fichas`. Una ficha
local (`fuente_id` nulo) no se toca.

## 8. Tabla de medios (migración 005)

La subida de imágenes de R3-17 añade una tabla; el detalle del flujo está en
[multimedia.md](multimedia.md).

| Columna | Tipo | Notas |
| --- | --- | --- |
| `id` | UUID | PK, `gen_random_uuid()`; es el UUID de los endpoints de lectura |
| `personaje_id` | UUID | FK a `personajes` con `ON DELETE CASCADE` |
| `tipo` | VARCHAR(10) | `perfil` (retrato vigente), `galeria` o `video` |
| `mime` | VARCHAR(60) | MIME real detectado: `image/jpeg`, `image/png`, `video/mp4` o `video/webm` |
| `bytes` | INTEGER | Positivo; hasta 26 214 400 (25 MiB) en imágenes y 52 428 800 (50 MiB) en vídeos (migración 007) |
| `ruta` | TEXT | Relativa y sin `..`; nombre generado por la API |
| `ancho`, `alto` | INTEGER | Opcionales, positivos si existen; nulos en los vídeos |
| `duracion_segundos` | NUMERIC(8, 3) | Duración real del vídeo, entre 0 y 60; nula en las imágenes |
| `huella` | CHAR(64) | SHA-256 del contenido, en hexadecimal |
| `creado_en` | TIMESTAMPTZ | Fecha del alta, que publica la API |
| `revision` | INTEGER | Empieza en 1 (migración 008), nunca menor que 1; la API la publica como `revision` y `ETag` y la usa con `If-Match` |

Restricciones destacadas: `medios_ruta_unica` evita dos filas para el mismo
archivo y el índice parcial `medios_un_perfil_por_personaje`
(`WHERE tipo = 'perfil'`) garantiza un único retrato vigente; el reemplazo borra
el anterior y lo inserta en la misma transacción. La clave foránea en cascada
deja la ficha sin filas de medios al darla de baja; los archivos que quedan en el
almacén los retira la limpieza de huérfanos de R3-25.

La migración 006 añade `duracion_segundos` y `huella` y sustituye las
dos restricciones de tipo y MIME por tres: `medios_tipo_valido`,
`medios_mime_valido` y `medios_formato_coherente`, que exige que un vídeo traiga
siempre duración y una imagen nunca. `medios_duracion_valida` repite el tope de
60 s del dominio y `medios_huella_valida` exige 64 caracteres hexadecimales.
La migración 008 añade `revision` con valor por defecto 1 y la restricción
`medios_revision_valida` (`revision >= 1`). La API expone la revisión en los
metadatos y en `ETag`, y `DELETE /api/v1/multimedia/{id}` acepta `If-Match`:
una revisión antigua devuelve `409` sin borrar nada. El borrado específico del
retrato es `DELETE /api/v1/personajes/{id}/multimedia/perfil`.

## 9. Alcance de esta documentación

Las tablas de importación, control y coordinación se describen en la sección 7
y en [importacion.md](importacion.md). La revisión y el borrado condicional de
medios se detallan en [multimedia.md](multimedia.md). Las reglas del esquema
inicial (migraciones 001–007) se mantienen tal como se describen arriba.
