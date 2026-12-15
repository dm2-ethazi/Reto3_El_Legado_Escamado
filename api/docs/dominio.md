# Dominio, esquemas y repositorios en R3-06

Este documento cubre el issue **R3-06: repositorios Python, modelos de dominio y
respuestas API**. Fija la frontera entre el dominio, FastAPI y la persistencia:
las entidades no conocen HTTP ni SQL, los esquemas Pydantic validan la entrada y
los repositorios traducen entre ambos mundos. Los routers solo delegan.

## 1. Capas

```text
Router  →  Service  →  Repository  →  PostgreSQL / BaseX
   ↑          ↑
Schemas    Models (entidades y reglas)
```

| Capa | Módulo | Responsabilidad |
| --- | --- | --- |
| Modelos | `app/models/` | Entidades inmutables y reglas del dominio |
| Esquemas | `app/schemas/` | Validación y serialización HTTP con Pydantic |
| Repositorios | `app/repositories/` | SQL parametrizado y acceso a BaseX |
| Servicios | `app/services/` | Coordinación, 404/409 y combinación de almacenes |
| Routers | `app/routers/` | Parámetros, códigos HTTP y respuestas |

El router de personajes no ejecuta SQL ni XQuery y no conoce psycopg ni httpx:
recibe `ServicioPersonajes` por inyección de dependencias desde
`app.state.servicio_personajes`.

## 2. Entidades del dominio

### `Personaje` (`app/models/personaje.py`)

Ficha inmutable con identidad interna (`id`, UUID compartido con BaseX),
`fuente_id` de PotterDB, `slug`, `nombre`, `casa`, `rol`, `descripcion`,
`nacimiento` confirmado y provisional, nacionalidades confirmadas y
provisional, `especie`, `genero`, `imagen_url`, `ubicacion_muggle`, `version` y
marcas de tiempo.

Métodos previstos por el UML:

- `validar()`: nombre y slug, versión positiva, casa, GPS, exclusividad de la
  fecha confirmada/provisional, nacionalidades sin duplicados y longitudes.
- `actualizar(**cambios)`: devuelve una copia validada; rechaza campos
  desconocidos. La entidad original nunca se modifica.
- `asignar_ubicacion(ubicacion | None)`: reemplaza o elimina el GPS.

`generar_slug(nombre)` quita tildes, pasa a minúsculas y une con guiones; el
servicio lo usa cuando el alta no envía slug.

### `Casa` (`app/models/casa.py`)

Solo admite `Gryffindor`, `Hufflepuff`, `Ravenclaw` y `Slytherin`. La
pertenencia es opcional (`Personaje.casa is None`).

### `Ubicacion` (`app/models/ubicacion.py`)

Latitud, longitud, nombre del lugar, `actualizada_en` y `origen`. `validar()`
exige los tres primeros componentes, latitud en [-90, 90], longitud en
[-180, 180], nombre no vacío de hasta 100 caracteres y un origen admitido
(`local` o `importacion`). `a_secuencia()` mantiene el orden de los cinco campos
del compuesto `tipo_ubicacion` y `app/db/tipos.py` registra la clase en psycopg;
la entidad es la misma que usa el dominio, no hay dos copias. La API fija la
fecha y el origen al escribir, así que el cliente no los puede falsear.

### `Multimedia`, `Imagen` y `Video` (`app/models/multimedia.py`)

`Multimedia` valida lo común: UUID del personaje, ruta relativa sin `..` ni
rutas absolutas, MIME real admitido, tamaño positivo y máximo de 25 MiB en
imágenes y 50 MiB en vídeos, y fecha. `Imagen` añade `tipo` (`perfil` o
`galeria`) y dimensiones opcionales;
solo admite `image/jpeg` e `image/png`. `Video` añade `duracion_segundos` y
`comprobar_duracion()`: rechaza duraciones no positivas y cualquier valor
superior a 60 segundos con `VideoDuracionException` (HTTP 422). Solo admite
`video/mp4` y `video/webm`; su subida llega con R3-25.

En R3-17 la entidad `Imagen` se construye con el MIME y las dimensiones que
devuelve `inspeccionar_imagen` (`app/medios/imagen.py`), que lee la firma PNG y
la cabecera JPEG del archivo real. El dominio sigue validando después la ruta,
el tamaño y el tipo, de modo que la regla no depende del router.

## 3. Esquemas Pydantic

| Esquema | Uso |
| --- | --- |
| `PersonajeAlta` | `POST`: nombre obligatorio y resto opcional |
| `PersonajeActualizacion` | `PUT`: reemplazo completo |
| `PersonajeParche` | `PATCH`: todos los campos opcionales |
| `PersonajeResumen` | Elemento del listado |
| `PersonajeDetalle` | Ficha combinada con `magia` y `multimedia` |
| `UbicacionEsquema` | GPS con las mismas reglas que el dominio y PostgreSQL |
| `ComplementoEsquema` | Patronus, varitas, historia y revisión |
| `MedioEsquema` / `ImagenEsquema` / `VideoEsquema` | Metadatos de un medio; la imagen añade `tipo`, dimensiones y la `url` de descarga |
| `MultimediaEsquema` | Listas de imágenes y vídeos de la ficha |
| `PaginaPersonajes` | `items`, `page`, `size`, `total`, `total_pages` |
| `RespuestaError` | `status`, `error`, `message`, `request_id` |

### PUT frente a PATCH

- **PUT** reemplaza la ficha: los campos ausentes quedan a `null` (o vacíos) y
  el slug se regenera si no se envía.
- **PATCH** cambia solo los campos presentes en el cuerpo. Un `null` explícito
  borra el valor; un campo omitido se conserva. La diferencia se implementa con
  `model_fields_set`, no con `exclude_none`, porque `null` y ausencia no son lo
  mismo.
- `nombre` y `slug` no admiten `null`; el slug omitido se genera del nombre.
- La versión esperada se pasa al servicio (`version_esperada`) y un valor
  distinto del actual produce `ConflictoDatosException` (HTTP 409). Los
  endpoints de escritura y la cabecera `If-Match` se publican en R3-12.

La ficha completa conserva los nombres acordados (`nacimiento`, `nacionalidad`,
`magia`, `multimedia`, `ubicacion_muggle`). `nacionalidad` es una lista porque
PostgreSQL admite varias nacionalidades confirmadas; la provisional viaja en
`nacionalidad_provisional`.

## 4. Repositorios

### `RepositorioPersonajesPostgreSQL`

Implementa el protocolo `RepositorioPersonajes`:

```python
async def listar(filtros) -> tuple[list[Personaje], int]
async def obtener(id) -> Personaje | None
async def insertar(personaje) -> Personaje
async def actualizar(personaje, version_esperada) -> Personaje
async def eliminar(id) -> bool
```

- SQL siempre parametrizado con `%s`; el nombre de la casa se resuelve con una
  consulta y las nacionalidades se guardan en `nacionalidades_confirmadas`
  dentro de la misma transacción.
- El listado combina filtros con `AND`, ordena por `lower(nombre), id` y pagina
  con `LIMIT/OFFSET`; el total sale de un `count(*)` con los mismos filtros.
- `actualizar` usa `WHERE id = %s AND version = %s`: si no hay fila distingue
  entre ficha inexistente (404) y versión desactualizada (409).
- Los errores de psycopg se traducen en `app/repositories/base.py`:
  `UniqueViolation` → 409, `ForeignKeyViolation`/`CheckViolation` → 400,
  `OperationalError` → 503 y el resto → 500.

La conexión es asíncrona y se abre por operación; el compuesto GPS se escribe
con `ROW(%s, %s, %s, %s, %s)::tipo_ubicacion` y se lee por subcampos, sin
registrar adaptadores globales en el bucle asíncrono.

### `RepositorioComplementosBaseX`

Encapsula `AdaptadorBaseX` detrás de un protocolo con `existe`, `obtener`,
`crear`, `actualizar` y `eliminar`. El servicio de personajes no conoce httpx ni
el sobre REST; las pruebas lo sustituyen por un diccionario en memoria. R3-25
añade la conciliación bajo demanda por UUID (`app.importacion.recuperacion`),
sin una transacción distribuida entre los dos almacenes.

### `RepositorioMultimediaPostgreSQL` y el almacén de archivos

`RepositorioMultimedia` expone `listar`, `obtener` y `guardar`. `guardar`
devuelve `(medio, ruta_anterior)`: cuando el tipo es `perfil` borra el retrato
vigente en la misma transacción, de modo que el índice parcial
`medios_un_perfil_por_personaje` siempre se cumple, y entrega la ruta antigua
para que el servicio retire su archivo tras confirmar.

El contenido no viaja a PostgreSQL: `AlmacenArchivos` (`app/repositories/almacen.py`)
escribe, lee y borra en disco con `AlmacenLocal`, que rechaza rutas absolutas o
con `..`. `ServicioMultimedia` comprueba la ficha, valida el archivo, escribe el
contenido con un UUID generado y solo entonces registra la fila; si PostgreSQL
falla, retira el archivo recién escrito.

### Inyección y dobles

`construir_servicio_personajes(configuracion)` compone las implementaciones
reales en el arranque, incluido el repositorio multimedia que alimenta
`multimedia` en el detalle. Las pruebas usan `RepositorioPersonajesMemoria`,
`RepositorioComplementosMemoria` y `RepositorioMultimediaMemoria`
(`tests/fixtures/repositorios.py`) con un almacén en un directorio temporal, por
lo que los routers se prueban sin arrancar PostgreSQL ni BaseX.

## 5. Endpoints publicados en este issue

| Método | Ruta | Descripción |
| --- | --- | --- |
| GET | `/api/v1/personajes` | Listado con `nombre`, `casa`, `rol`, `especie`, `alias`, `page` y `size` |
| GET | `/api/v1/personajes/{id}` | Ficha completa combinada con BaseX |
| POST | `/api/v1/personajes` | Alta; 201 con `Location` y `ETag` |
| PUT | `/api/v1/personajes/{id}` | Reemplazo completo de la ficha |
| PATCH | `/api/v1/personajes/{id}` | Cambio de los campos enviados |
| PUT | `/api/v1/personajes/{id}/ubicacion` | Reemplaza el GPS; cuerpo `null` lo elimina |
| DELETE | `/api/v1/personajes/{id}` | Baja con 204 y sin cuerpo |
| GET | `/api/v1/personajes/{id}/magia` | Complemento XML con su revisión |
| PUT | `/api/v1/personajes/{id}/magia` | Crea (`201`) o reemplaza (`200`) la magia |
| PATCH | `/api/v1/personajes/{id}/magia` | Cambia solo los campos enviados |
| DELETE | `/api/v1/personajes/{id}/magia` | Borra la magia; `204` e idempotente |
| GET | `/api/v1/personajes/{id}/multimedia` | Retrato vigente y galería |
| POST | `/api/v1/personajes/{id}/multimedia/perfil` | Sube o reemplaza el retrato |
| POST | `/api/v1/personajes/{id}/multimedia/imagenes` | Añade una imagen a la galería |
| GET | `/api/v1/multimedia/{id}` | Metadatos del medio |
| GET | `/api/v1/multimedia/{id}/contenido` | Descarga con el MIME real |

`GET /api/v1/personajes/{id}` consulta el complemento con el mismo UUID de la
ficha; si no existe, `magia` es `null`. `multimedia` trae desde R3-17 el retrato
vigente (`tipo: perfil`, como mucho uno) y la galería (`tipo: galeria`), con los
metadatos de cada archivo pero sin su ruta interna. La magia tiene su propio CRUD
desde R3-20 (`/personajes/{id}/magia`) y la subida de vídeo es de R3-25.

### Magia: dos revisiones separadas

La ficha y su complemento XML llevan versiones distintas y no se mezclan. El
`ETag` de `/personajes/{id}` es la `version` de PostgreSQL; el de
`/personajes/{id}/magia` es la `revision` del documento XML. `PATCH` cambia solo
los campos enviados, `varitas: []` vacía la lista y un `null` explícito se
rechaza porque el XSD exige `patronus` e `historia`. La comprobación de
`If-Match` viaja dentro del mismo XQuery que escribe: se compara y se guarda en
una sola consulta, sin ventana entre la lectura y la escritura. `DELETE` de la
magia es idempotente y no elimina la ficha, los medios ni la ubicación.

### Bloqueo optimista con `ETag` e `If-Match`

La ficha devuelve la cabecera `ETag` con su versión entre comillas (`"3"`), y
las escrituras aceptan `If-Match` con ese mismo valor, con o sin comillas y con
el prefijo débil `W/`. Si la ficha ha cambiado desde entonces, el servicio lanza
`ConflictoDatosException` (409); una cabecera que no es un entero positivo se
rechaza con 400. `If-Match: *` y la ausencia de la cabecera desactivan la
comprobación.

### Alias y búsqueda sin tildes

`alias` es la lista de apodos confirmados del personaje (`El niño que vivió`) y
se escribe como una lista más, igual que `nacionalidad`: se recortan los
espacios, se rechazan vacíos y duplicados que solo cambian mayúsculas o tildes.

`nombre` busca coincidencia parcial en el nombre y `alias` la busca en los
alias, ambos sin distinguir tildes ni mayúsculas (`nombre=drac` encuentra
`Draco Lucius Malfoy` y `alias=nino` encuentra `El niño que vivió`). Son
filtros independientes que se combinan con AND: uno no busca en el campo del
otro. En PostgreSQL se resuelven con `unaccent(lower(...))` y `LIKE`; el doble en
memoria usa `normalizar_texto`, que aplica la misma regla, para que las pruebas
de contrato y las de integración coincidan. Un personaje puede quedar
localizable por cualquiera de sus alias.

## 6. Verificación

```bash
cd api
.venv/Scripts/ruff.exe check .
.venv/Scripts/ruff.exe format --check .
.venv/Scripts/python.exe -m pytest
```

Las pruebas unitarias cubren reglas de casa, slug, GPS, fechas,
nacionalidades, la jerarquía multimedia (60 s aceptados, 61 rechazados), la
inspección real de JPG/PNG, el almacén local y la diferencia PUT/PATCH con
repositorios en memoria. Las de contrato recorren listado, filtros, ficha
combinada, subida multipart, descarga por UUID, 404, 413, 415, 422 y OpenAPI sin
conexiones. Las de integración (`tests/integracion/`) usan PostgreSQL y BaseX
reales, incluidos los medios y su borrado en cascada, y se omiten si los
servicios no están levantados.

## 7. Importación (R3-15)

Las entidades `Lote`, `RecuentoLote`, `PaginaDescargada`, `PersonajeImportado`,
`Rechazo` y `Sincronizacion` viven en `app/models/sincronizacion.py`, y
`RepositorioImportacionPostgreSQL` en `app/repositories/importacion.py` con el
`upsert` por `fuente_id` que conserva los cambios locales. El servicio está en
`app/services/importacion.py` y el flujo completo —PotterDB, CSV, XML, binario
con HMAC y PostgreSQL— se documenta en [importacion.md](importacion.md).

## 8. Fuera de alcance

- Subida de vídeo, duración real y limpieza de huérfanos: R3-25.
- Endpoints de complementos XML: R3-20. Coordinación entre almacenes: R3-25.
