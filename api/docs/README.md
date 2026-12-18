# API del Anuario Digital de Hogwarts

API REST del Reto 03, equipo **El Legado Escamado** (Iván Alonso, Kenneth Álvarez y
Henri Tejada). Es el núcleo común que consumen la aplicación de escritorio
(JavaFX), la móvil (Android) y el escenario 3D (Unity).

- **Estado:** versión 0.1.0; CRUD de personajes, importación de PotterDB,
  medios de imagen y vídeo, magia en XML, importación HTTP y exportación CSV
  implementados (ver [estado](#8-estado-del-proyecto)).
- **Integración continua:** `.github/workflows/ci-backend.yml` (Ruff, pytest con
  cobertura mínima del 80 % y arranque de la API).
- **Prefijo de las rutas funcionales:** `/api/v1`
- **Documentación interactiva:** `/docs` (Swagger UI), `/redoc` (ReDoc) y
  `/openapi.json` (contrato OpenAPI 3).

## 1. Tecnologías

| Pieza | Versión | Uso |
| --- | --- | --- |
| Python | 3.12 o superior | Lenguaje del servicio |
| FastAPI | 0.165.0 | Rutas, validación y OpenAPI |
| Pydantic / pydantic-settings | 2.14.4 / 2.16.3 | Esquemas y configuración |
| Uvicorn | 0.55.0 | Servidor ASGI |
| HTTPX | 0.29.0 | Cliente de BaseX y, en R3-15, de PotterDB |
| python-multipart | 0.0.20 | Lectura de las subidas `multipart/form-data` (R3-17) |
| psycopg | 3.3.9 | Acceso a PostgreSQL (asíncrono, sin ORM) |
| PostgreSQL | 16 | Fichas, casas, nacionalidades, alias y GPS |
| BaseX | 13 | Complementos mágicos en XML, validados con XSD |
| pytest / Ruff | — | Pruebas y estilo |

Las dependencias exactas están en `requirements.txt` y `requirements-dev.txt`.

## 2. Arranque rápido

### En local

```bash
cd api

python -m venv .venv
.venv/Scripts/pip install -r requirements.txt -r requirements-dev.txt   # Windows
# source .venv/bin/activate && pip install -r requirements.txt -r requirements-dev.txt   # Linux/macOS

cp .env.example .env          # ajusta host, puertos y credenciales
.venv/Scripts/python.exe -m app.db.migrador   # aplica 001, 002 y 003 (idempotente)
.venv/Scripts/python.exe -m app.servidor      # escucha en 0.0.0.0: visible en la red local
```

Comprobación:

```bash
curl http://127.0.0.1:8000/api/v1/health
curl http://127.0.0.1:8000/docs        # Swagger UI
```

`/api/v1/health` **comprueba de verdad** PostgreSQL y BaseX: devuelve `200` si
ambos responden y `503` detallando cuál falla.

### Con Docker Compose

```bash
cd api
docker compose up -d
```

Levanta cuatro servicios en la red interna `interna`: `postgres` (16-alpine,
publicado solo en `127.0.0.1`), `basex` (13.0, también solo en `127.0.0.1`),
`migraciones` (aplica el esquema y termina) y `api` (espera a que los otros tres
estén sanos antes de arrancar). Los datos viven en los volúmenes
`postgres_datos`, `basex_datos` y `almacenamiento`.

| Servicio | Puerto por defecto |
| --- | --- |
| API | `8000` (`API_PUERTO`) |
| PostgreSQL | `127.0.0.1:5432` (`POSTGRES_PUERTO_PUBLICADO`) |
| BaseX | `127.0.0.1:8080` (`BASEX_PUERTO_PUBLICADO`) |

## 3. Endpoints

| Método | Ruta | Descripción |
| --- | --- | --- |
| GET | `/api/v1/health` | Estado agregado de la API, PostgreSQL y BaseX |
| GET | `/api/v1/personajes` | Listado paginado con filtros |
| GET | `/api/v1/personajes/{id}` | Ficha completa combinada con BaseX (`magia`, `multimedia`) |
| POST | `/api/v1/personajes` | Alta; `201` con `Location` y `ETag` |
| PUT | `/api/v1/personajes/{id}` | Reemplazo completo de la ficha |
| PATCH | `/api/v1/personajes/{id}` | Cambio solo de los campos enviados |
| PUT | `/api/v1/personajes/{id}/ubicacion` | Reemplaza el GPS; un cuerpo `null` lo elimina |
| DELETE | `/api/v1/personajes/{id}` | Baja; `204` sin cuerpo |
| GET | `/api/v1/personajes/{id}/magia` | Complemento XML: patronus, varitas, historia y revisión |
| PUT | `/api/v1/personajes/{id}/magia` | Crea (`201`) o reemplaza (`200`) el complemento |
| PATCH | `/api/v1/personajes/{id}/magia` | Cambia solo los campos enviados |
| DELETE | `/api/v1/personajes/{id}/magia` | Borra el complemento; `204` e idempotente |
| GET | `/api/v1/personajes/{id}/multimedia` | Retrato vigente y galería de la ficha |
| POST | `/api/v1/personajes/{id}/multimedia/perfil` | Sube o reemplaza el retrato (`multipart`) |
| POST | `/api/v1/personajes/{id}/multimedia/imagenes` | Añade una imagen a la galería (`multipart`) |
| DELETE | `/api/v1/personajes/{id}/multimedia/perfil` | Elimina el retrato vigente; admite `If-Match` |
| POST | `/api/v1/personajes/{id}/multimedia/videos` | Añade un vídeo de 60 s como máximo (`multipart`) |
| GET | `/api/v1/multimedia/{id}` | Metadatos del medio |
| GET | `/api/v1/multimedia/{id}/contenido` | Descarga el archivo con su MIME real |
| DELETE | `/api/v1/multimedia/{id}` | Elimina una imagen o un vídeo; `204` sin cuerpo; admite `If-Match` |
| POST | `/api/v1/importaciones` | Lanza un lote de PotterDB; `201` con el resumen del lote |
| GET | `/api/v1/exportaciones/csv` | Descarga el CSV simplificado de cinco columnas |

### Filtros del listado

| Parámetro | Efecto |
| --- | --- |
| `nombre` | Coincidencia parcial en el **nombre**, sin distinguir tildes ni mayúsculas (`nombre=drac` encuentra `Draco Lucius Malfoy`) |
| `casa` | `Gryffindor`, `Hufflepuff`, `Ravenclaw` o `Slytherin` |
| `rol` | Rol del personaje (profesor, estudiante…) |
| `especie` | Especie del personaje |
| `alias` | Coincidencia parcial en los **alias**, con la misma tolerancia (`alias=nino` encuentra `El niño que vivió`) |
| `page` / `size` | Paginación; la respuesta añade `total` y `total_pages` |

El listado devuelve `PersonajeResumen` (sin descripción ni alias); la ficha
completa solo se entrega en el detalle. `imagen_url` es la imagen que se muestra
del personaje: el retrato subido (`perfil`) si existe y, si no, la del catálogo.

### Ubicación GPS

El cuerpo usa exactamente `latitud`, `longitud` y `nombre_lugar`; cualquier otro
campo se rechaza con `422`, igual que una latitud fuera de [-90, 90] o una
longitud fuera de [-180, 180]:

```json
{ "latitud": 40.4168, "longitud": -3.7038, "nombre_lugar": "Madrid" }
```

Un cuerpo JSON `null` —no un cuerpo ausente— elimina las coordenadas y deja
`ubicacion_muggle` en `null`.

### Multimedia

La ficha distingue dos usos: `perfil` es el **retrato vigente** (como mucho uno
por personaje) y `galeria` son las imágenes adicionales. Se suben con
`multipart/form-data` en el campo `archivo`:

```bash
curl -F "archivo=@retrato.png" \
  http://127.0.0.1:8000/api/v1/personajes/<uuid>/multimedia/perfil
```

- El **MIME se detecta leyendo el archivo** (firma PNG o cabecera JPEG), no el
  `Content-Type` del multipart: un JPEG enviado como `foto.png` se guarda como
  `image/jpeg` y se descarga con ese tipo (A-08).
- Solo se admiten `image/jpeg` e `image/png` en imágenes, y `video/mp4` y
  `video/webm` en vídeos. Otro contenido devuelve `415`.
- El tope se mide por tipo: `MAXIMO_SUBIDA_BYTES` (25 MiB) en imágenes y
  `MAXIMO_SUBIDA_VIDEO_BYTES` (50 MiB) en vídeos. Un archivo mayor devuelve
  `413`, y un vídeo de más de 60 s, `422 VIDEO_DURACION_EXCEDIDA`.
- El nombre lo genera la API (`medios/<personaje>/<uuid>.<ext>`); el nombre
  original del cliente nunca toca el disco.
- Subir un perfil nuevo sustituye al anterior en la misma transacción y después
  borra su archivo: el UUID antiguo pasa a responder `404`.
- `GET /api/v1/multimedia/{id}` devuelve la `revision` del medio y su `ETag`.
- `DELETE /api/v1/multimedia/{id}` borra una imagen (retrato o galería) o un
  vídeo: quita la fila en PostgreSQL y después el archivo. Si el UUID no existe,
  incluido un medio ya borrado, devuelve `404 MEDIO_NO_ENCONTRADO`. Con
  `If-Match`, una revisión antigua devuelve `409` sin borrar nada y una
  cabecera mal formada devuelve `400`.
- Una ficha inexistente devuelve `404 PERSONAJE_NO_ENCONTRADO` antes de escribir
  nada, así que no quedan filas ni archivos.
- Cada imagen trae `url`, la dirección completa de descarga: un `GET` a esa
  URL devuelve los bytes con su `Content-Type` real. Android y JavaFX la usan
  tal cual para pintar el retrato o la galería, sin construir rutas. Detrás de
  un túnel o proxy, `URL_PUBLICA` fija el host de esas URL.
- `multimedia` en `GET /api/v1/personajes/{id}` trae el retrato primero y luego
  la galería por fecha; los metadatos no exponen la ruta interna.

Detalle del flujo en [multimedia.md](multimedia.md).

### PUT frente a PATCH

- **PUT** reemplaza la ficha: lo que no se envía queda a `null` o vacío y el
  slug se regenera a partir del nombre.
- **PATCH** toca únicamente los campos presentes. Un `null` explícito borra el
  valor; un campo omitido se conserva.

### Bloqueo optimista

El detalle responde con `ETag: "3"` (la versión de la ficha) y las escrituras
aceptan `If-Match` con ese valor, con o sin comillas y con el prefijo débil
`W/`. Si la ficha cambió entretanto, la respuesta es `409`; una cabecera que no
sea un entero positivo devuelve `400`. `If-Match: *` o la ausencia de la
cabecera desactivan la comprobación.

### Errores

Todas las respuestas de error comparten el mismo cuerpo, y cada petición lleva
su `X-Request-ID` en la cabecera:

```json
{
  "status": 404,
  "error": "PERSONAJE_NO_ENCONTRADO",
  "message": "No existe la ficha del personaje …",
  "request_id": "8f0c…"
}
```

| Código | Cuándo |
| --- | --- |
| `400` | Cuerpo o cabecera mal formados (`DATOS_INVALIDOS`, `PETICION_INVALIDA`) |
| `404` | La ficha o el medio no existen |
| `409` | Conflicto de versión o de unicidad (`CONFLICTO_DATOS`) |
| `422` | Validación de Pydantic o del dominio |
| `502` | Fallo de un servicio externo (reservado para PotterDB) |
| `503` | Almacén de datos no disponible |

## 4. Arquitectura

```text
Router  →  Service  →  Repository  →  PostgreSQL / BaseX
   ↑          ↑
Schemas    Models (entidades y reglas)
```

| Capa | Módulo | Responsabilidad |
| --- | --- | --- |
| Modelos | `app/models/` | Entidades inmutables y reglas del dominio (`Personaje`, `Casa`, `Ubicacion`, `Multimedia`) |
| Esquemas | `app/schemas/` | Validación y serialización HTTP con Pydantic |
| Repositorios | `app/repositories/` | SQL parametrizado y acceso a BaseX |
| Servicios | `app/services/` | Coordinación, 404/409 y combinación de almacenes |
| Routers | `app/routers/` | Parámetros, códigos HTTP y respuestas |

Ningún router ejecuta SQL ni XQuery: reciben el servicio por inyección de
dependencias desde `app.state`. Los repositorios traducen los errores de
psycopg (`UniqueViolation` → 409, `ForeignKeyViolation`/`CheckViolation` → 400,
`OperationalError` → 503) y la conexión se abre por operación, sin ORM.

```text
api/
├── app/
│   ├── core/         # configuración, logging, errores y request_id
│   ├── db/           # conexión, migrador, tipos GPS y adaptador BaseX
│   ├── middleware/   # X-Request-ID
│   ├── models/       # entidades del dominio
│   ├── repositories/ # PostgreSQL y BaseX
│   ├── routers/      # health y personajes
│   ├── schemas/      # contrato HTTP
│   ├── importacion/  # PotterDB, CSV del lote, XML y binario firmado
│   ├── services/     # lógica de aplicación
│   ├── xml/          # validación XSD y XQuery de complementos
│   ├── main.py       # creación de la aplicación FastAPI
│   └── servidor.py   # arranque con API_HOST/API_PUERTO
├── migraciones/      # 001 esquema, 002 casas, 003 alias y unaccent
├── tests/            # unit, contract e integración
├── xsd/              # esquema de los complementos XML
├── docs/             # esta guía y los tres documentos técnicos
├── Dockerfile
└── docker-compose.yml
```

## 5. Almacenes de datos

### PostgreSQL

Siete migraciones idempotentes, aplicadas por `python -m app.db.migrador` (o por
el servicio `migraciones` de Compose) y registradas en `migraciones_aplicadas`:

| Versión | Fichero | Contenido |
| --- | --- | --- |
| 001 | `001_esquema_inicial.sql` | `casas`, `personajes`, `nacionalidades_confirmadas`, tipo compuesto `tipo_ubicacion` y triggers de valores provisionales |
| 002 | `002_casas_iniciales.sql` | Las cuatro casas |
| 003 | `003_alias_busqueda_sin_tildes.sql` | Extensión `unaccent` y tabla `alias_personajes` |
| 004 | `004_importacion_lotes.sql` | `lotes`, `lote_paginas` y `sincronizaciones` de la importación (R3-15) |
| 005 | `005_multimedia.sql` | `medios` con un único retrato vigente por ficha (R3-17) |
| 006 | `006_medios_gps_recuperacion.sql` | GPS con fecha y origen, vídeos con duración y huella en `medios` (R3-25) |
| 007 | `007_medios_limite_video.sql` | Tope de tamaño por tipo: 25 MiB en imágenes y 50 MiB en vídeos |
| 008 | `008_contrato_importacion_multimedia.sql` | Secuencia y lote único activo, `sincronizaciones` del contrato, `control_campos`, `operaciones_pendientes`, `identidades` y revisión de `medios` |

La suma de control se calcula sobre el contenido con saltos de línea LF, de modo
que el mismo fichero produce la misma huella en un clon Windows (CRLF) y en
Linux (CI y Docker); una migración ya aplicada no se edita nunca y cualquier
corrección va en un fichero nuevo.

Detalles de tablas, restricciones y consultas en [postgresql.md](postgresql.md).

### BaseX

Los complementos mágicos (patronus, varitas, historia y revisión) se guardan como
XML en la base `anuario`, validados contra `xsd/` antes de escribirlos. La ficha
los consulta con el mismo UUID y devuelve `magia: null` si no existe el
documento. La API no cae si BaseX está vacía; el detalle simplemente no trae
complemento. Ver [basex.md](basex.md).

### Magia por HTTP (R3-20)

El complemento tiene su propio CRUD bajo `/personajes/{id}/magia`: `GET` para
leerlo, `PUT` para crearlo o reemplazarlo, `PATCH` para cambiar solo los campos
enviados y `DELETE` para borrarlo. Antes de escribir se comprueba que la ficha
existe en PostgreSQL, así que una ficha inexistente devuelve
`PERSONAJE_NO_ENCONTRADO` y una ficha sin documento devuelve
`COMPLEMENTO_XML_NO_ENCONTRADO`.

```bash
# Crear el complemento de una ficha (201, revisión 1)
curl -X PUT http://127.0.0.1:8000/api/v1/personajes/<uuid>/magia \
  -H 'Content-Type: application/json' \
  -d '{"patronus":"Ciervo","varitas":["Acebo y pluma de fénix"],"historia":"Hijo de Lily y James Potter."}'

# Cambiar solo las varitas, con la revisión leída (ETag del GET)
curl -X PATCH http://127.0.0.1:8000/api/v1/personajes/<uuid>/magia \
  -H 'Content-Type: application/json' -H 'If-Match: "1"' \
  -d '{"varitas":["Espino y fibra de unicornio"]}'
```

Reglas del bloque:

- `patronus` (1–100 caracteres) e `historia` (1–10000) son obligatorios; el
  XSD no admite dejarlos vacíos, así que un `null` explícito devuelve `400`.
- `varitas` es una lista de 0 a n elementos, cada uno de 1 a 300 caracteres.
  `"varitas": []` borra la lista pero conserva el contenedor `<varitas/>`.
- Un campo omitido en `PATCH` conserva su valor: editar el `patronus` no toca
  las varitas ni la historia.
- El `ETag` de estas rutas es la **revisión XML**, no la versión de la ficha.
  `If-Match` con una revisión antigua devuelve `409` y no escribe nada.
- `DELETE` es idempotente: repetirlo devuelve `204` y nunca borra la ficha, sus
  medios ni su ubicación.

### PotterDB

La importación está implementada y se lanza por línea de órdenes, como las
migraciones:

```bash
cd api
.venv/Scripts/python.exe -m app.importacion.cli --maximo-paginas 2   # prueba
.venv/Scripts/python.exe -m app.importacion.cli                      # completa
```

El flujo es reproducible y auditable: descarga paginada con el JSON original y
su huella, normalización con rechazos que se queda sólo con los alumnos y
docentes de Hogwarts (`Estudiante` o `Profesor`, descartando los registros que no
son personas), CSV técnico que se relee y se valida, CSV
público de cinco columnas, XML validado contra su XSD y guardado en BaseX,
binario versionado firmado con HMAC y, sólo al final, `upsert` por `fuente_id` en
una única transacción que confirma el lote. Un fallo de página o de escritura
deja el lote en `fallido` y no escribe ninguna ficha. `CLAVE_HMAC` es obligatoria.

Los artefactos quedan en `storage/importaciones/<lote>/` y el estado y las
huellas en las tablas `lotes`, `lote_paginas` y `sincronizaciones`. Detalles en
[importacion.md](importacion.md).

## 6. Configuración

Se lee de variables de entorno o de `api/.env` (ver `.env.example`). Las
contraseñas se declaran como `SecretStr`, así que no aparecen en logs ni en
OpenAPI.

Los logs salen por la terminal y, además, se guardan en `api/logs/api.log`
(ruta relativa a `api/`). Cada línea lleva fecha UTC, nivel, `request_id`,
operación y lote cuando existen. El archivo rota al llegar a 5 MiB y conserva
hasta 5 copias (`api.log.1` … `api.log.5`), en UTF-8. El directorio `logs/` se
crea solo y los `.log` están en `.gitignore`. Los comandos de consola
(`cli.py`, `recuperar.py`, `limpieza.py`) siguen escribiendo solo por terminal.

| Variable | Por defecto | Uso |
| --- | --- | --- |
| `ENTORNO` | `desarrollo` | Etiqueta del despliegue |
| `NIVEL_LOG` | `INFO` | `DEBUG`, `INFO`, `WARNING`, `ERROR`, `CRITICAL` |
| `LOG_ARCHIVO` | `logs/api.log` | Archivo de log con rotación; una ruta relativa se resuelve desde `api/` |
| `LOG_TAMANO_MAXIMO_BYTES` | `5242880` | Tamaño (5 MiB) al que rota el archivo de log |
| `LOG_COPIAS` | `5` | Copias rotadas que se conservan (`api.log.1` … `api.log.5`) |
| `API_HOST` | `0.0.0.0` | Escucha en todas las interfaces; `127.0.0.1` la deja solo en este equipo |
| `API_PUERTO` | `8000` | Puerto del servidor |
| `POSTGRES_HOST` / `POSTGRES_PUERTO` | `localhost` / `5432` | Servidor de base de datos |
| `POSTGRES_BD` / `POSTGRES_USUARIO` / `POSTGRES_CONTRASENA` | `anuario` | Credenciales |
| `POSTGRES_TIMEOUT` | `3` | Segundos de espera por conexión |
| `BASEX_URL` | `http://localhost:8080/rest` | Endpoint REST de BaseX |
| `BASEX_BD` | `anuario` | Base de los complementos XML |
| `BASEX_USUARIO` / `BASEX_CONTRASENA` / `BASEX_TIMEOUT` / `BASEX_REINTENTOS` | `admin` / `admin` / `3` / `3` | Acceso y reintentos |
| `POTTERDB_URL` / `POTTERDB_TIMEOUT` / `POTTERDB_REINTENTOS` | API pública / `10` / `3` | Importación (R3-15) |
| `DIRECTORIO_ALMACENAMIENTO` | `storage` | Ficheros subidos (`medios/<personaje>/…`) |
| `MAXIMO_SUBIDA_BYTES` | `26214400` | 25 MiB por imagen |
| `MAXIMO_SUBIDA_VIDEO_BYTES` | `52428800` | 50 MiB por vídeo |
| `CLAVE_HMAC` | vacía | Firma de los lotes binarios (obligatoria al importar) |

## 7. Pruebas y calidad

```bash
cd api

.venv/Scripts/python.exe -m pytest                        # 330 pruebas con PostgreSQL y BaseX levantados
.venv/Scripts/python.exe -m pytest -m "not integracion"    # lo que valida el hook de pre-push
.venv/Scripts/python.exe -m pytest --cov=app --cov-fail-under=80
.venv/Scripts/ruff.exe check .
.venv/Scripts/ruff.exe format --check .
```

| Grupo | Qué cubre |
| --- | --- |
| `tests/unit/` | Reglas de dominio: casa, slug, GPS, fechas, nacionalidades, alias, multimedia (60 s aceptados, 61 rechazados), inspección real de JPG/PNG, almacén local, la diferencia PUT/PATCH con repositorios en memoria e importación (paginación, reintentos, ciclos, CSV, HMAC y lotes fallidos) |
| `tests/contract/` | Listado, filtros, ficha combinada, `ETag`/`If-Match`, subida multipart, descarga por UUID, 404, 409, 413, 415, 422 y OpenAPI, sin conexiones reales |
| `tests/integracion/` | PostgreSQL y BaseX reales: migraciones, SQL, `unaccent`, XSD, persistencia, medios y el `upsert` de la importación |

Las de integración necesitan los contenedores levantados y se omiten si no lo
están; se ejecutan con `pytest -m integracion` o con la suite completa cuando
los servicios están disponibles. El workflow `ci-backend.yml` exige cobertura
mínima del 80 % y ninguna prueba fallida ni omitida, y los hooks locales de
pre-commit y pre-push se instalan con `bash scripts/instalar-hooks.sh`. En
Windows, `app/servidor.py` arranca Uvicorn sobre un `SelectorEventLoop` porque
psycopg no admite el `ProactorEventLoop`.

## 8. Estado del proyecto

| Issue | Contenido | Estado |
| --- | --- | --- |
| R3-01 | Estructura base de la API, health y contrato de errores | Fusionado en `api` |
| R3-04 | PostgreSQL, casas, UUID y GPS | Fusionado en `api` |
| R3-05 | BaseX, XSD y adaptador XML | Fusionado en `api` |
| R3-06 | Repositorios, modelos y respuestas API | Fusionado en `api` |
| R3-03 | GitHub Actions con Ruff, pytest y validación de PR | Fusionado en `api` (PR #35) |
| R3-12 | CRUD, filtros, alias y paginación | Fusionado en `api` (PR #36) |
| R3-14 | Contrato HTTP completo y ampliación de CI/CD | Fusionado en `api` |
| R3-15 | Importación PotterDB, CSV, BaseX, binario y PostgreSQL | Fusionado en `api` |
| R3-17 | Subida y lectura inicial de medios | Implementado y mergeado en `api` (PR #44) |
| R3-25 | Validar medios y GPS, recuperar un lote | Fusionado en `api` (PR #49) |
| R3-20 | Endpoints XML y verificación de la ficha combinada | Fusionado en `api` (PR #48) |

## 9. Verificación ejecutada

Última comprobación: **2 de diciembre de 2026**, sobre la rama `api` (`be636f9`),
con PostgreSQL 16 en `127.0.0.1:5433`, BaseX 13 en `127.0.0.1:8081` y la API
escuchando en `0.0.0.0:8000` mediante `python -m app.servidor`.

| Comprobación | Resultado |
| --- | --- |
| `python -m app.db.migrador` | 001, 002 y 003 registradas; después, «La base de datos ya estaba al día» |
| `GET /api/v1/health` | `200`, con `postgresql` y `basex` en `disponible` |
| `/docs`, `/redoc`, `/openapi.json` | `200` |
| `GET /api/v1/personajes` | `200`; 3 fichas, `page=1`, `size=5`, `total_pages=1` |
| `GET /api/v1/personajes/{id}` | `200` con `ETag: "1"`, `magia: null`, `multimedia` vacía y `X-Request-ID` |
| `nombre=drac` y `nombre=DRAC` | `200` y 1 coincidencia en ambos casos |
| `alias=SQUIB` | `200` y 1 coincidencia (el alias se busca de forma parcial) |
| `POST /api/v1/personajes` | `201` con `Location` y `ETag: "1"` |
| `PATCH` con `If-Match` obsoleto / no numérico | `409 CONFLICTO_DATOS` / `400 DATOS_INVALIDOS` |
| `PATCH` con `If-Match` correcto | `200` y `ETag` incrementado a `"2"` |
| `PUT …/ubicacion` | `200` con el GPS; coordenadas fuera de rango `422`; cuerpo `null` deja `ubicacion_muggle` en `null`; sin cuerpo `422` |
| `DELETE` y `GET` posterior | `204` y después `404 PERSONAJE_NO_ENCONTRADO` |
| `pytest` | `146 passed`, incluidas las de integración |
| `ruff check` / `ruff format --check` | sin errores / formato correcto |

Las fichas de prueba creadas durante la comprobación se borraron al terminar, así
que la base vuelve a tener sus 3 personajes de ejemplo.

### Importación de PotterDB (R3-15)

Comprobada el **3 de diciembre de 2026** contra PotterDB real, con PostgreSQL 16
en `127.0.0.1:5433` y BaseX 13 en `127.0.0.1:8081`, sobre una base aislada
(`anuario_importacion`) que se borró al terminar:

| Comprobación | Resultado |
| --- | --- |
| `python -m app.importacion.cli --maximo-paginas 2` | Lote `completado`: 2 páginas, 200 registros, 200 aceptados, 0 rechazos |
| Artefactos del lote | JSON de las dos páginas, CSV técnico, CSV público, `rechazos.csv`, `lote.xml` y `lote.anubin` |
| BaseX | Base creada por la propia importación y documento `importaciones/<lote>.xml` validado contra el XSD |
| Reimportación | Mismos 200 UUID, 200 fichas sin duplicados y versión 2 en todas |
| Catálogo completo en `anuario` | 55 páginas, 5 410 registros: 855 aceptados y 4 555 rechazos; 856 fichas (788 `Estudiante` y 68 `Profesor`) |
| `pytest` | `238 passed`, incluidas las de integración |

Detalle del flujo, del binario y del `upsert` en [importacion.md](importacion.md).

### Multimedia (R3-17)

Comprobada el **3 de diciembre de 2026** con PostgreSQL 16 en
`127.0.0.1:5433`, BaseX 13 en `127.0.0.1:8081` y una API temporal en
`127.0.0.1:8010` sobre una base aislada (`anuario_medios`) que se borró al
terminar:

| Comprobación | Resultado |
| --- | --- |
| `python -m app.db.migrador` | 001 a 005 aplicadas en una base vacía |
| `POST …/multimedia/perfil` con un PNG real | `201`, `mime: image/png`, `6 × 4` y `Location` con el UUID del medio |
| `GET …/personajes/{id}` | `multimedia.imagenes` con el retrato (`tipo: perfil`) |
| `GET …/multimedia/{id}/contenido` | `200`, `image/png` y los mismos 74 bytes (SHA-256 idéntico) |
| JPEG enviado como `image/png` | Guardado y descargado como `image/jpeg` (A-08) |
| Segundo retrato | Sustituye al primero; el UUID anterior responde `404 MEDIO_NO_ENCONTRADO` |
| Ficha inexistente | `404 PERSONAJE_NO_ENCONTRADO`, sin filas ni archivos nuevos |
| `DELETE` de la ficha y lectura de sus medios | `204` y `404`: las filas se borran en cascada |
| `pytest` | `272 passed`, incluidas las de integración |
| `ruff check` / `ruff format --check` | sin errores / formato correcto |

El archivo en disco no se borra al dar de baja la ficha: la limpieza del
almacén acompaña a la validación de medios de R3-25. El detalle del flujo está en
[multimedia.md](multimedia.md).

## 10. Documentación relacionada

| Documento | Contenido |
| --- | --- |
| [dominio.md](dominio.md) | Capas, entidades, esquemas, repositorios y contrato de los endpoints |
| [postgresql.md](postgresql.md) | Migraciones, tablas, restricciones, tipo GPS y consultas de prueba |
| [basex.md](basex.md) | Base, XSD, XQuery, adaptador y persistencia de los complementos |
| [importacion.md](importacion.md) | Flujo de la importación: PotterDB, CSV, XML, binario firmado y upsert |
| [multimedia.md](multimedia.md) | Subida multipart, retrato y galería, MIME real y descarga por UUID |
| [ci-backend.md](../../docs/ci-backend.md) | Workflow `ci-backend.yml`, hooks de pre-commit y pre-push, y validaciones del backend |

## 11. Convenciones de trabajo

- Ramas `feature/<nombre>-api`, una por issue, e integración por Pull Request
  contra `api`.
- Commits en formato Conventional Commits (`feat:`, `fix:`, `docs:`, `chore:`).
- Ruff con líneas de 100 caracteres, comillas dobles e `isort`; GitHub Actions
  (`.github/workflows/ci-backend.yml`) ejecuta `ruff check`,
  `ruff format --check`, `pytest` con cobertura mínima del 80 % y un arranque
  de la API con migraciones, `/health` y OpenAPI.
- Nada de ORM ni SQL dinámico: psycopg con parámetros `%s` y consultas
  preparadas.

## 12. Acceso desde la red local

La API escucha por defecto en `0.0.0.0`, así que nada más arrancarla ya atiende
en todas las interfaces y la alcanzan los clientes JavaFX, Android y Unity de la
red local. Lo único que hay que abrir una vez por equipo es el puerto en el
firewall. Para dejarla otra vez solo en este equipo: `API_HOST=127.0.0.1`.

### 1. Comprobar que escucha en todas las interfaces

```bash
cd api
.venv/Scripts/python.exe -m app.servidor
```

El log debe decir `Uvicorn running on http://0.0.0.0:8000` y `netstat -ano |
grep :8000` debe mostrar `0.0.0.0:8000` (no `127.0.0.1:8000`). Con Docker Compose
el puerto ya se publica con `"${API_PUERTO}:8000"`; ahí solo hace falta el paso 2.
Si `API_HOST` está fijado a `127.0.0.1` en el `.env`, cámbialo o bórralo para
volver al valor por defecto.

### 2. Abrir el puerto en el firewall de Windows

En una consola **como administrador** (o con `request_elevation`), limitando el
acceso a la subred local:

```powershell
netsh advfirewall firewall add rule name="Anuario API 8000" dir=in action=allow protocol=TCP localport=8000 remoteip=LocalSubnet
```

Comprobar, y retirar cuando ya no se necesite:

```powershell
netsh advfirewall firewall show rule name="Anuario API 8000"
netsh advfirewall firewall delete rule name="Anuario API 8000"
```

La regla debe aparecer habilitada, en dirección «Dentro», perfiles Dominio,
Privada y Pública, y acción Permitir.

### 3. Comprobar la dirección

```bash
# IP de la LAN del equipo (ignorar las vEthernet de WSL/Hyper-V)
powershell.exe -NoProfile -Command "Get-NetIPAddress -AddressFamily IPv4 | Where-Object {\$_.IPAddress -notlike '127.*'}"

# desde el propio equipo, por la IP de la LAN
curl -m 3 http://172.20.106.108:8000/api/v1/health
```

Desde otro equipo: `http://172.20.106.108:8000/docs`. Si por la IP de la LAN
responde en este equipo pero no en el otro, el problema está en la red (wifi con
aislamiento de clientes, VLAN distinta) y no en la API. La IP es dinámica: puede
cambiar al reconectar.

## 13. Problemas encontrados

| Síntoma | Causa | Solución |
| --- | --- | --- |
| `404 RECURSO_NO_ENCONTRADO` al abrir `/health` | Todas las rutas funcionales llevan el prefijo `/api/v1`; `/health` en la raíz nunca ha existido | Usar `/api/v1/health` (Swagger en `/docs`) |
| `La migración 00X cambió después de aplicarse` | El registro guarda la huella del fichero y la cambió el salto de línea CRLF/LF, o alguien editó un `.sql` ya aplicado | No editar migraciones aplicadas; un cambio de SQL va en un fichero nuevo. Si solo cambió el salto de línea, recalcular la huella (abajo) |
| `422 ERROR_VALIDACION` en `PUT …/ubicacion` | Se envió `nombre` en vez de `nombre_lugar`, o no se envió cuerpo | Cuerpo exacto en la sección 3; `null` literal borra el GPS, un cuerpo ausente da `422` |
| `503` en `/api/v1/health` | PostgreSQL o BaseX parados | `docker compose up -d postgres basex` y `python -m app.db.migrador` |
| `psycopg` falla al arrancar en Windows | El `ProactorEventLoop` de Uvicorn no sirve para psycopg asíncrono | Arrancar con `python -m app.servidor`, que usa `SelectorEventLoop` |
| Anda en `localhost` pero no desde otro equipo | Falta la regla de firewall, la red es Pública o alguien fijó `API_HOST=127.0.0.1` en el `.env` | Sección 12: comprobar `0.0.0.0:8000` en `netstat` y crear la regla de entrada |
| `docker ps` no muestra nada | Los contenedores están parados | `docker compose up -d` o los contenedores aislados de pruebas |
| La API deja de responder al cerrar la terminal | El proceso vive en esa sesión | Dejarla como servicio o levantar el servicio `api` de Compose |
| `curl` pide una ruta de Windows | Git Bash convierte los argumentos que empiezan por `/` en rutas | Comillas en la URL y `MSYS2_ARG_CONV_EXCL='*'` delante |

Recalcular la huella de una migración ya aplicada cuando solo cambió el salto de
línea (nunca para ocultar un cambio de SQL):

```bash
cd api
export POSTGRES_HOST=127.0.0.1 POSTGRES_PUERTO=5433 POSTGRES_BD=anuario POSTGRES_USUARIO=anuario POSTGRES_CONTRASENA=anuario
.venv/Scripts/python.exe - <<'PY'
from pathlib import Path

import psycopg

from app.core.config import obtener_configuracion
from app.db.migrador import _suma_control

with psycopg.connect(**obtener_configuracion().parametros_postgres) as conexion, conexion.cursor() as cursor:
    for ruta in sorted(Path("migraciones").glob("*.sql")):
        version = ruta.name.split("_", 1)[0]
        cursor.execute(
            "UPDATE migraciones_aplicadas SET suma_control = %s WHERE version = %s",
            (_suma_control(ruta.read_bytes()), version),
        )
PY
.venv/Scripts/python.exe -m app.db.migrador
```
