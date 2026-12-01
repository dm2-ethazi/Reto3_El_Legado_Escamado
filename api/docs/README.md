# API del Anuario Digital de Hogwarts

API REST del Reto 03, equipo **El Legado Escamado** (Iván Alonso, Kenneth Álvarez y
Henri Tejada). Es el núcleo común que consumen la aplicación de escritorio
(JavaFX), la móvil (Android) y el escenario 3D (Unity).

- **Estado:** versión 0.1.0, CRUD de personajes completo; importación PotterDB,
  multimedia y complementos XML pendientes (ver [estado](#8-estado-del-proyecto)).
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
.venv/Scripts/python.exe -m app.servidor      # usa API_HOST y API_PUERTO del .env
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

### Filtros del listado

| Parámetro | Efecto |
| --- | --- |
| `q` | Coincidencia parcial en **nombre y alias**, sin distinguir tildes ni mayúsculas (`q=nino` encuentra `El niño que vivió`) |
| `casa` | `Gryffindor`, `Hufflepuff`, `Ravenclaw` o `Slytherin` |
| `rol` | Rol del personaje (profesor, estudiante…) |
| `especie` | Especie del personaje |
| `alias` | Alias concreto, con la misma tolerancia a tildes y mayúsculas |
| `page` / `size` | Paginación; la respuesta añade `total` y `total_pages` |

El listado devuelve `PersonajeResumen` (sin descripción ni alias); la ficha
completa solo se entrega en el detalle.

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
| `404` | La ficha no existe |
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

Tres migraciones idempotentes, aplicadas por `python -m app.db.migrador` (o por
el servicio `migraciones` de Compose) y registradas en `migraciones_aplicadas`:

| Versión | Fichero | Contenido |
| --- | --- | --- |
| 001 | `001_esquema_inicial.sql` | `casas`, `personajes`, `nacionalidades_confirmadas`, tipo compuesto `tipo_ubicacion` y triggers de valores provisionales |
| 002 | `002_casas_iniciales.sql` | Las cuatro casas |
| 003 | `003_alias_busqueda_sin_tildes.sql` | Extensión `unaccent` y tabla `alias_personajes` |

Detalles de tablas, restricciones y consultas en [postgresql.md](postgresql.md).

### BaseX

Los complementos mágicos (patronus, varitas, historia y revisión) se guardan como
XML en la base `anuario`, validados contra `xsd/` antes de escribirlos. La ficha
los consulta con el mismo UUID y devuelve `magia: null` si no existe el
documento. La API no cae si BaseX está vacía; el detalle simplemente no trae
complemento. Ver [basex.md](basex.md).

### PotterDB

La importación externa **todavía no está implementada** (R3-15). Ya existen los
ajustes `POTTERDB_URL`, `POTTERDB_TIMEOUT` y `POTTERDB_REINTENTOS`, y el esquema
tiene preparadas las columnas `fuente_id`, `fechanac_provisional` y
`nacionalidad_provisional`. Hasta entonces las fichas se crean por la API.

## 6. Configuración

Se lee de variables de entorno o de `api/.env` (ver `.env.example`). Las
contraseñas se declaran como `SecretStr`, así que no aparecen en logs ni en
OpenAPI.

| Variable | Por defecto | Uso |
| --- | --- | --- |
| `ENTORNO` | `desarrollo` | Etiqueta del despliegue |
| `NIVEL_LOG` | `INFO` | `DEBUG`, `INFO`, `WARNING`, `ERROR`, `CRITICAL` |
| `API_HOST` | `127.0.0.1` | `0.0.0.0` abre la API al resto de la red local |
| `API_PUERTO` | `8000` | Puerto del servidor |
| `POSTGRES_HOST` / `POSTGRES_PUERTO` | `localhost` / `5432` | Servidor de base de datos |
| `POSTGRES_BD` / `POSTGRES_USUARIO` / `POSTGRES_CONTRASENA` | `anuario` | Credenciales |
| `POSTGRES_TIMEOUT` | `3` | Segundos de espera por conexión |
| `BASEX_URL` | `http://localhost:8080/rest` | Endpoint REST de BaseX |
| `BASEX_BD` | `anuario` | Base de los complementos XML |
| `BASEX_USUARIO` / `BASEX_CONTRASENA` / `BASEX_TIMEOUT` / `BASEX_REINTENTOS` | `admin` / `admin` / `3` / `3` | Acceso y reintentos |
| `POTTERDB_URL` / `POTTERDB_TIMEOUT` / `POTTERDB_REINTENTOS` | API pública / `10` / `3` | Importación (R3-15) |
| `DIRECTORIO_ALMACENAMIENTO` | `storage` | Ficheros subidos |
| `MAXIMO_SUBIDA_BYTES` | `26214400` | 25 MiB por archivo |
| `CLAVE_HMAC` | vacía | Firma de los lotes binarios (obligatoria al importar) |

## 7. Pruebas y calidad

```bash
cd api

.venv/Scripts/python.exe -m pytest        # 145 pruebas
.venv/Scripts/ruff.exe check .
.venv/Scripts/ruff.exe format --check .
```

| Grupo | Qué cubre |
| --- | --- |
| `tests/unit/` | Reglas de dominio: casa, slug, GPS, fechas, nacionalidades, alias, multimedia (60 s aceptados, 61 rechazados) y la diferencia PUT/PATCH con repositorios en memoria |
| `tests/contract/` | Listado, filtros, ficha combinada, `ETag`/`If-Match`, 404, 409, 422 y OpenAPI, sin conexiones reales |
| `tests/integracion/` | PostgreSQL y BaseX reales: migraciones, SQL, `unaccent`, XSD y persistencia |

Las de integración necesitan los contenedores levantados y se omiten si no lo
están; se ejecutan con `pytest -m integracion` o con la suite completa cuando
los servicios están disponibles. En Windows, `app/servidor.py` arranca Uvicorn
sobre un `SelectorEventLoop` porque psycopg no admite el `ProactorEventLoop`.

## 8. Estado del proyecto

| Issue | Contenido | Estado |
| --- | --- | --- |
| R3-01 | Estructura base de la API, health y contrato de errores | Fusionado en `api` |
| R3-04 | PostgreSQL, casas, UUID y GPS | Fusionado en `api` |
| R3-05 | BaseX, XSD y adaptador XML | Fusionado en `api` |
| R3-06 | Repositorios, modelos y respuestas API | Fusionado en `api` |
| R3-03 | GitHub Actions con Ruff, pytest y validación de PR | Pendiente |
| R3-12 | CRUD, filtros, alias y paginación | Implementado en `feature/crud-personajes-api` |
| R3-14 | Contrato HTTP completo y ampliación de CI/CD | Pendiente |
| R3-15 | Importación PotterDB, CSV, BaseX, binario y PostgreSQL | Pendiente |
| R3-17 | Subida y lectura de medios | Pendiente |
| R3-20 / R3-21 | Endpoints XML y coordinación PostgreSQL–BaseX | Pendiente |

## 9. Documentación relacionada

| Documento | Contenido |
| --- | --- |
| [dominio.md](dominio.md) | Capas, entidades, esquemas, repositorios y contrato de los endpoints |
| [postgresql.md](postgresql.md) | Migraciones, tablas, restricciones, tipo GPS y consultas de prueba |
| [basex.md](basex.md) | Base, XSD, XQuery, adaptador y persistencia de los complementos |

## 10. Convenciones de trabajo

- Ramas `feature/<nombre>-api`, una por issue, e integración por Pull Request
  contra `api`.
- Commits en formato Conventional Commits (`feat:`, `fix:`, `docs:`, `chore:`).
- Ruff con líneas de 100 caracteres, comillas dobles e `isort`; antes de cada
  PR se ejecutan `ruff check`, `ruff format --check` y `pytest`, y esas mismas
  comprobaciones se integrarán en GitHub Actions con R3-03.
- Nada de ORM ni SQL dinámico: psycopg con parámetros `%s` y consultas
  preparadas.
