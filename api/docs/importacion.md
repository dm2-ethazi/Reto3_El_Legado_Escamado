# Importación de PotterDB y flujo CSV, BaseX, binario y PostgreSQL (R3-15)

Este documento cubre el issue **R3-15: implementar la importación PotterDB y el
flujo CSV, BaseX, binario y PostgreSQL**. La importación es reproducible y
auditable: cada paso deja un artefacto en disco con su huella SHA-256 y el lote
sólo se confirma cuando todos han terminado, de modo que nunca queda un lote
parcial.

## 1. Orden del flujo

```text
PotterDB (HTTPX)  →  JSON por página + huella
                  →  normalización (aceptados y rechazos)
                  →  CSV técnico (se relee y se valida)
                  →  CSV público de cinco columnas
                  →  XML del lote (validado contra el XSD en BaseX)
                  →  binario versionado firmado con HMAC
                  →  PostgreSQL (upsert por fuente_id + lote completado)
```

El orden no es negociable: si algo falla antes del último paso, el lote queda
`fallido` con su motivo y **no se escribe ni una ficha**.

```bash
cd api
.venv/Scripts/python.exe -m app.importacion.cli            # todas las páginas
.venv/Scripts/python.exe -m app.importacion.cli --maximo-paginas 2   # prueba
.venv/Scripts/python.exe -m app.importacion.cli --tamano-pagina 50
```

`CLAVE_HMAC` es obligatoria: sin clave de firma la orden termina con error antes
de descargar nada. El código de salida es `0` si el lote se confirma y `1` si
falla.

## 2. Descarga paginada (`app/importacion/potterdb.py`)

- Se pide `page[number]` y `page[size]` (máximo 100) contra `POTTERDB_URL`.
- Ante **429 y 5xx** se reintenta hasta `POTTERDB_REINTENTOS` veces, respetando
  `Retry-After` con un tope de 2 s; un 4xx distinto de 429 no se reintenta.
- Los fallos de transporte también se reintentan y, agotados, se traducen a
  `APIExternaException` (HTTP 502).
- **Ciclos**: si la paginación devuelve una página ya descargada, se aborta con
  error en lugar de repetir registros. La página siguiente se lee de
  `meta.pagination.next` y, si no está, de `links.next`.
- Cada página se guarda en `paginas/pagina-00N.json` con su **huella SHA-256**.
  Esa huella es la que después coteja el lote.

## 3. Normalización (`app/importacion/normalizacion.py`)

| Campo de PotterDB | Destino | Regla |
| --- | --- | --- |
| `id` | `fuente_id` | UUID obligatorio; si falta o no es UUID, el registro se rechaza |
| `name` | `nombre` | espacios colapsados, máximo 160; vacío ⇒ rechazo |
| `slug` | `slug` | se usa si cumple `^[a-z0-9]+(-[a-z0-9]+)*$`; si no, se genera del nombre |
| `house` | `casa` | se reduce a las cuatro casas; cualquier otro valor queda `NULL` |
| `jobs` | `rol` | `Profesor` si algún oficio es de docencia; `Estudiante` en el resto |
| `born` | `nacimiento_provisional` | texto tal cual llega, máximo 60 |
| `nationality` | `nacionalidad_provisional` | texto tal cual, máximo 60 |
| `alias_names` | `alias` | recortados y deduplicados sin tildes ni mayúsculas |
| `species`, `gender`, `image` | `especie`, `genero`, `imagen_url` | longitudes de columna |

PotterDB no publica descripción: el campo existe en el modelo y en el CSV, pero
llega vacío y se rellena con las ediciones locales.

### Qué entra en el catálogo

El anuario recoge **alumnos y docentes de Hogwarts**, no las 5 410 fichas de
PotterDB. Una ficha entra cuando:

- tiene una de las cuatro casas (`house`), o
- es docente (profesor, maestro, director, subdirector o jefe de casa) y su
  oficio menciona Hogwarts, aunque no tenga casa.

Y se rechaza cuando el `name` no es el de una persona: cifras (`2-Headed Baby`,
`8-year-old Muggle girl`, `1980s Hogwarts Gobstones Tournament champion`),
palabras de relleno (`Unidentified 2010s Ravenclaw Girl`,
`Hufflepuff Wizard Duelling Champion`, `Cho Chang's friends`) o una sola letra.
Los paréntesis se descartan antes de comprobar, así que
`Narcissa Malfoy (née Black)` sigue siendo válido.

El rol lo decide el oficio: **`Profesor`** si alguno es de docencia
(`professor`, `teacher`, `headmaster`, `headmistress`, `master at`, `deputy head`,
`lecturer`) y **`Estudiante`** en el resto.

Los **rechazos** no interrumpen el lote: se escriben en `rechazos.csv` con su
`fuente_id` y su motivo, y se cuentan en el lote. Se rechaza un registro sin
nombre, sin UUID, sin `attributes`, repetido dentro del mismo lote (`fuente_id`
duplicado), que no sea alumno ni docente de Hogwarts o cuyo nombre no identifique
a una persona.

Los **UUID son estables**: si la ficha ya existía se conserva el suyo y, si es
nueva, se deriva de `fuente_id` con `uuid5` y un espacio de nombres fijo
(`ESPACIO_UUID`). Reimportar el mismo registro calcula el mismo identificador en
lugar de duplicarlo.

Los slugs se comprueban contra los ya ocupados: si otra ficha usa el mismo slug,
se añade un sufijo con los seis primeros caracteres del `fuente_id`.

### Cómo se detecta una ficha existente

PotterDB puede cambiar el `id` o el `slug` de un personaje entre dos
importaciones. Para no crear fichas duplicadas, el importador busca cada registro
en este orden y solo entre fichas ya importadas (`fuente_id` no nulo):

1. Por `fuente_id`.
2. Por `slug`.
3. Por nombre normalizado y `nacimiento_provisional`, si el origen trae
   nacimiento.
4. Por nombre normalizado e `imagen_url`, si el origen trae imagen.

El nombre normalizado aplica `unaccent` y minúsculas. Si encuentra la ficha con
otro `fuente_id`, la importación conserva su UUID, su slug y sus datos locales, y
reasigna el `fuente_id` nuevo en `personajes`, `identidades` y
`sincronizaciones_fichas`. Después aplica el control por campo sobre ese
`personaje_id`. Una ficha local (`fuente_id` nulo) nunca se toma como
coincidencia.

## 4. CSV técnico y CSV público (`app/importacion/csv_lote.py`)

CSV técnico, catorce columnas y UTF-8 con saltos `\n`:

```text
id, fuente_id, nombre, slug, casa, rol, descripcion, nacimiento_provisional,
nacionalidad_provisional, alias, especie, genero, imagen_url, huella
```

Los alias viajan como lista JSON (`["The Boy Who Lived"]`), así que una coma o
una comilla dentro de un alias no rompe la columna. Tras escribirlo **se relee y
se valida**: la cabecera debe coincidir exactamente, el número de filas debe ser
el esperado y los identificadores y huellas deben coincidir con lo escrito. Una
cabecera inválida o una fila con menos columnas aborta el lote (`PY-03`,
`PY-04`).

CSV público, exactamente cinco columnas:

```csv
id,nombre,casa,rol,descripcion
2b0c701a-cd8e-58ec-8b57-fabfff1d0ea9,Harry James Potter,Gryffindor,Estudiante,
```

Las tildes, las comillas, las comas y los saltos de línea se conservan: los
gestiona el módulo `csv` y una prueba de ida y vuelta compara la ficha completa.

## 5. XML del lote y XSD

El XML se construye **desde el CSV ya releído**, no desde la descarga, para que
lo que se valida y se firma sea exactamente lo que quedó en disco:

```xml
<personajes lote="…" registros="2" generado="2026-12-03T10:30:00Z">
  <personaje id="…" fuente_id="…" huella="…">
    <nombre>Harry Potter</nombre>
    <slug>harry-potter</slug>
    <casa>Gryffindor</casa>
    <rol>Estudiante</rol>
    <alias><alias>The Boy Who Lived</alias></alias>
  </personaje>
</personajes>
```

El esquema `xsd/lote_importacion.xsd` fija el orden de los elementos, los tipos
(UUID, huella de 64 hexadecimales, fecha ISO) y los máximos de longitud; los
elementos opcionales desaparecen cuando no hay valor. La validación y la
escritura van en la **misma consulta** de BaseX (`validate:xsd` + `db:put`), así
que un documento inválido nunca llega a la base. El documento se guarda en
`importaciones/<uuid-del-lote>.xml`, y `asegurar_base()` crea la base si aún no
existe.

## 6. Binario versionado en MessagePack con HMAC (`app/importacion/binario.py`)

| Desplazamiento | Tamaño | Contenido |
| --- | --- | --- |
| 0 | 6 | `ANUBIN` |
| 6 | 1 | versión del formato (`3`) |
| 7 | 16 | UUID del lote |
| 23 | 8 | secuencia monotónica del lote |
| 31 | 4 | recuento de fichas (aceptados) |
| 35 | 8 | longitud del cuerpo (big-endian) |
| 43 | n | cuerpo: mapa MessagePack con versión, lote, secuencia, fecha, recuento y objetos normalizados |
| 43 + n | 32 | HMAC-SHA256 de la cabecera y el cuerpo con `CLAVE_HMAC` |

El cuerpo es MessagePack válido: un mapa con `version`, `lote_id`, `secuencia`,
`fecha`, `recuento` y la lista `personajes` con los campos normalizados de cada
ficha. La cabecera firmada permite comprobar el lote, la secuencia y el recuento
**antes** de deserializar el MessagePack.

Al escribirlo se relee y se verifica: un byte alterado, otra clave, una longitud
incoherente, una versión desconocida o un cuerpo que no es MessagePack se
rechazan con `BinarioLoteError`. La huella del fichero se guarda en el lote
junto a su ruta relativa al almacenamiento.

## 7. Persistencia en PostgreSQL

Migraciones `004_importacion_lotes.sql` y `008_contrato_importacion_multimedia.sql`:

| Tabla | Contenido |
| --- | --- |
| `lotes` | Estado (`en_curso`, `completado`, `fallido`), secuencia única, recuentos, huellas, ruta del binario, motivo y fechas; un índice parcial impide dos lotes activos |
| `lote_paginas` | Una fila por página: número, URL, recuento y huella del JSON original |
| `sincronizaciones` | Cabecera de cada lote: `secuencia` única, `origen`, `inicio`, `fin`, `estado`, `insertados`, `actualizados` y `errores` |
| `sincronizaciones_fichas` | Procedencia por ficha: `fuente_id`, `personaje_id`, `lote_id` y huella del registro de origen |
| `control_campos` | Precedencia por campo: marca local, fecha, último lote, secuencia externa, versión y estado del valor |
| `operaciones_pendientes` | Registro persistente de operaciones y fases entre PostgreSQL y BaseX |
| `identidades` | Correspondencia `fuente_id` → `personaje_id` y marca de baja (`baja_en`) |

Restricciones destacadas: `aceptados + rechazados = registros`, un lote
`completado` siempre tiene `confirmado_en`, un lote `fallido` siempre tiene
`detalle` y las huellas deben ser 64 caracteres hexadecimales.

### Upsert con control por campo y secuencia

Cada campo importable se actualiza solo si `control_campos` no lo marca como
editado localmente y su `secuencia_externa` no es posterior a la secuencia del
lote. Un valor ausente o `null` del origen no borra un dato existente; el slug,
el GPS y los alias locales se conservan. La clave local no se limpia al
sincronizar.

El UUID efectivo lo devuelve el propio `RETURNING id`: si la ficha ya existía con
otro identificador se conserva el suyo y los alias y la sincronización se
escriben contra ese UUID. La ficha existente se busca por `fuente_id`, por
`slug`, por nombre normalizado con nacimiento provisional o por nombre
normalizado con imagen (apartado 3); si cambió el `fuente_id`, se actualiza en
`personajes`, `identidades` y `sincronizaciones_fichas`. Una baja persistente en `identidades` (`baja_en` no
nulo) no se resucita al reimportar ni al recuperar.

Todo ocurre en **una transacción**: las fichas, los alias, las páginas, el
control por campo, la cabecera de `sincronizaciones` y el cambio del lote a
`completado`. Si cualquier escritura falla, no queda nada a medias y el servicio
marca el lote como `fallido`.

## 8. Recuperación de un lote (R3-25)

`python -m app.importacion.recuperar <uuid-del-lote>` reanuda un lote `en_curso`
sin volver a consultar PotterDB. Las comprobaciones van en este orden:

1. **Firma, versión, lote, secuencia y recuento** del binario MessagePack. Un
   fichero de otro lote, un recuento distinto o un byte alterado se rechazan
   antes de deserializar las fichas.
2. **XML del lote contra el binario**: su raíz debe declarar el mismo lote y el
   mismo recuento que la cabecera firmada.
3. **CSV técnico contra el binario y el XML**: mismo número de filas y mismas
   huellas por `id`.
4. **Páginas** desde `paginas/pagina-00N.json`, con su huella SHA-256 y su
   recuento; los rechazos, desde `rechazos.csv`.
5. `aceptados + rechazados` debe sumar los registros descargados. Si no cuadra,
   el lote no se toca.

Solo entonces se guarda el XML en BaseX (validado contra el XSD) y se aplica el
`upsert` de PostgreSQL con el mismo `confirmar_lote` de la importación. Los dos
pasos son idempotentes (`db:put` por ruta y `ON CONFLICT (fuente_id)`), así que
reanudar dos veces deja las mismas fichas y no duplica ninguna. Un lote ya
`completado` solo se verifica.

`--solo-comprobar` no escribe nada: coteja por UUID las fichas del CSV con
PostgreSQL y con BaseX, e informa de las que faltan, las que sobran y si el
documento XML existe. Un lote manipulado devuelve código de salida `1`.

```bash
python -m app.importacion.recuperar 6f1c3a52-0d1e-4b7a-9f00-123456789abc
python -m app.importacion.recuperar 6f1c3a52-0d1e-4b7a-9f00-123456789abc --solo-comprobar
```

## 9. Artefactos en disco

```text
storage/importaciones/<uuid-del-lote>/
├── paginas/pagina-001.json   # JSON original de PotterDB + huella en el lote
├── personajes.csv            # CSV técnico de catorce columnas
├── personajes-publico.csv    # CSV público de cinco columnas
├── rechazos.csv              # registros descartados y su motivo
├── lote.xml                  # copia del XML enviado a BaseX
└── lote.anubin               # binario versionado y firmado
```

Todos se escriben de forma **atómica** (`temporal` + `os.replace`), así que un
corte a mitad de escritura no deja un fichero truncado.

## 10. Pruebas

```bash
cd api
.venv/Scripts/python.exe -m pytest tests/unit/test_potterdb.py
.venv/Scripts/python.exe -m pytest tests/unit/test_normalizacion.py
.venv/Scripts/python.exe -m pytest tests/unit/test_csv_lote.py
.venv/Scripts/python.exe -m pytest tests/unit/test_binario_lote.py
.venv/Scripts/python.exe -m pytest tests/unit/test_servicio_importacion.py
.venv/Scripts/python.exe -m pytest tests/integracion/test_importacion_postgresql.py
.venv/Scripts/python.exe -m pytest tests/integracion/test_importacion_basex.py
```

Las unitarias usan `httpx.MockTransport` y dobles en memoria: paginación,
reintentos con 429/5xx, ciclos, huellas, normalización y rechazos, ida y vuelta
del CSV con tildes, comillas, comas y saltos, cabecera inválida, firma HMAC y
flujo completo con un fallo en cada paso. Las de integración usan PostgreSQL y
BaseX reales: upsert, UUID estable, cambios locales conservados, lote fallido sin
fichas, XSD y persistencia del documento XML.

## 11. Verificación ejecutada

Ejecución real contra `https://api.potterdb.com/v1/characters` el **3 de
diciembre de 2026**, con PostgreSQL 16 en `127.0.0.1:5433` y BaseX 13 en
`127.0.0.1:8081`, sobre una base aislada (`anuario_importacion`) que se borró al
terminar:

| Comprobación | Resultado |
| --- | --- |
| Primera importación (`--maximo-paginas 2`) | Lote `completado`: 2 páginas, 200 registros, 200 aceptados, 0 rechazos |
| Fichas y sincronizaciones | 200 fichas y 200 sincronizaciones; 44 con casa resuelta |
| Artefactos | JSON de 2 páginas, CSV técnico, CSV público, `rechazos.csv`, `lote.xml` y `lote.anubin` |
| BaseX | Base creada sola y documento `importaciones/<lote>.xml` de 2 341 bytes validado contra el XSD |
| `lotes` y `lote_paginas` | Huellas de páginas, CSV, XML y binario guardadas; dos páginas de 100 registros |
| Reimportación del mismo lote | Mismos 200 `fuente_id`, **mismos UUID**, 200 fichas (sin duplicados) y versión 2 en todas |
| CSV frente a base de datos | Los UUID del CSV técnico coinciden con los de PostgreSQL |

### Ejecución completa en la base de desarrollo

El **3 de diciembre de 2026** se importó el catálogo entero contra `anuario`,
después de acotar la normalización a alumnos y docentes de Hogwarts:

| Comprobación | Resultado |
| --- | --- |
| Descarga | 55 páginas, 5 410 registros |
| Filtro | 855 aceptados y 4 555 rechazos con su motivo |
| Fichas | 856 en total: 788 `Estudiante` y 68 `Profesor`, más la ficha local `Alves` |
| Casas | Gryffindor 256, Slytherin 224, Hufflepuff 179, Ravenclaw 172 y 27 docentes sin casa |
| Nombres | Ninguno con cifras ni con palabras de relleno (`Unidentified`, `Tournament`, `Champion`, `Quidditch`, `Baby`) |
| Reimportación | El mismo lote vuelve a calcular los mismos UUID y no duplica fichas |

La primera pasada falló con `UniqueViolation`: los slugs de las fichas locales
(`fuente_id` nulo) se tomaban por libres y chocaban con los de PotterDB. Ahora un
slug ocupado por una ficha local también recibe sufijo, y se añadió una prueba
que lo cubre.

## 12. Fuera de alcance

- Endpoint HTTP de importación: el lote se lanza por línea de órdenes, igual que
  las migraciones y la recuperación. Los endpoints XML son de R3-20.
- Reconciliación automática al arrancar: la recuperación es una orden explícita
  (`app.importacion.recuperar`); BaseX y PostgreSQL se cotejan bajo demanda.
- `CONTROL_CAMPOS` se sustituye por la política de `COALESCE` descrita en el
  apartado 7: no hace falta registrar campo a campo qué tocó el usuario.
