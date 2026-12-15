# BaseX en R3-05 — complementos XML, XSD y adaptador

BaseX guarda exclusivamente los complementos mágicos de cada personaje:
patronus, varitas e historia ampliada. El resto de la ficha vive en PostgreSQL.
Ambos almacenes se enlazan por el UUID interno del personaje, que es también el
nombre del documento XML (`<uuid>.xml`).

Este documento cubre las tareas del issue R3-05: arranque y conexión a BaseX,
esquema XSD con ejemplos válidos e inválidos, adaptador Python para consultas
XPath/XQuery parametrizadas y actualización mediante XQuery Update con
validación previa.

## 1. Arranque y conexión

El servicio `basex` de `api/docker-compose.yml` usa la imagen
`ghcr.io/basexdb/basex:13.0` y publica su API REST en `127.0.0.1:8080`:

```bash
cd api
docker compose up -d basex

# BaseX responde y lista las bases existentes
curl -u admin:admin http://localhost:8080/rest
```

Respuesta esperada (sin bases creadas):

```xml
<databases xmlns="http://basex.org/rest"/>
```

Datos de conexión:

| Variable | Valor por defecto | Uso |
| --- | --- | --- |
| `BASEX_URL` | `http://localhost:8080/rest` | Raíz de la API REST |
| `BASEX_USUARIO` | `admin` | Autenticación básica |
| `BASEX_CONTRASENA` | `admin` en desarrollo | Autenticación básica |
| `BASEX_BD` | `anuario` | Base XML de los complementos |
| `BASEX_TIMEOUT` | `3` s | Tiempo máximo por petición |
| `BASEX_REINTENTOS` | `3` | Reintentos ante fallos de transporte |

Dentro de la red de Compose la URL es `http://basex:8080/rest`. Los datos se
guardan en el volumen `basex_datos`, así que sobreviven a `docker restart` y a
la recreación del contenedor (el volumen sólo se borra con `down -v`, que es una
operación destructiva y no forma parte del flujo normal).

`GET /api/v1/health` comprueba BaseX con una petición real autenticada y lo
informa en el campo `servicios`.

## 2. Base y documentos

- La base se llama `anuario` (configurable con `BASEX_BD`).
- Cada personaje tiene como máximo un documento, llamado `<uuid>.xml`.
- El adaptador crea la base si no existe (`asegurar_base`); también se puede
  crear a mano:

```bash
curl -u admin:admin -X PUT http://localhost:8080/rest/anuario
```

Estructura funcional del documento:

```xml
<personaje id="6b1f0d2a-0005-4a1e-9c3d-000000000005"
           revision="1"
           operacion="6b1f0d2a-9005-4a1e-9c3d-000000000005">
    <patronus>Ciervo</patronus>
    <varitas>
        <varita>Acebo y pluma de fénix</varita>
    </varitas>
    <historia>Historia ampliada del personaje.</historia>
</personaje>
```

Los atributos `revision` y `operacion` son los metadatos de coordinación que
exige el contrato: la revisión aumenta en cada escritura y la operación
identifica la escritura que produjo el documento. La coordinación persistente
con PostgreSQL (`OPERACIONES_PENDIENTES`) corresponde a R3-25; R3-05 sólo fija
el formato y deja constancia de ambos valores.

## 3. Esquema XSD

El esquema está en `api/xsd/complemento_personaje.xsd` y viaja a BaseX como
variable externa en cada validación, de modo que el servidor no necesita una
copia del archivo.

| Elemento o atributo | Obligatorio | Regla |
| --- | --- | --- |
| `@id` | Sí | UUID de 36 caracteres, mismo que PostgreSQL |
| `@revision` | Sí | Entero positivo |
| `@operacion` | Sí | UUID de la operación |
| `patronus` | Sí | Texto no vacío, máximo 100 caracteres |
| `varitas` | Sí | Contenedor obligatorio, puede quedar vacío |
| `varita` | — | Texto no vacío, máximo 300 caracteres |
| `historia` | Sí | Texto no vacío, máximo 10000 caracteres |

Reglas derivadas del XSD:

- El orden de los elementos es fijo: `patronus`, `varitas`, `historia`.
- No se admiten elementos ni atributos ajenos al esquema.
- `whiteSpace collapse` y `minLength` hacen que un texto con sólo espacios
  incumpla el esquema.
- La lista de varitas puede estar vacía, pero el contenedor `<varitas/>` debe
  existir: así se distingue «sin varitas» de «documento incompleto».

### Ejemplos

| Archivo | Resultado |
| --- | --- |
| `xsd/ejemplos/validos/complemento_completo.xml` | Válido: dos varitas e historia de varias líneas |
| `xsd/ejemplos/validos/complemento_sin_varitas.xml` | Válido: lista de varitas vacía |
| `xsd/ejemplos/invalidos/sin_varitas.xml` | Falta el contenedor `varitas` |
| `xsd/ejemplos/invalidos/patronus_vacio.xml` | `patronus` con sólo espacios |
| `xsd/ejemplos/invalidos/id_no_uuid.xml` | El atributo `id` no es un UUID |
| `xsd/ejemplos/invalidos/revision_cero.xml` | `revision` no es positiva |
| `xsd/ejemplos/invalidos/orden_incorrecto.xml` | `historia` antes de `varitas` |
| `xsd/ejemplos/invalidos/elemento_desconocido.xml` | Elemento `alias` no permitido |

BaseX valida con la función `validate:xsd` del módulo de validación. Ante un
documento inválido devuelve un diagnóstico `cvc-…` que el adaptador traduce a
`DocumentoXMLInvalidoException` (HTTP 422).

## 4. Consultas XPath y XQuery parametrizadas

La API REST admite consultas con variables externas. El adaptador envía un sobre
`<query>` con `<text>` y un `<variable>` por valor, de forma que ningún dato se
concatena dentro del XQuery. La validación del formulario no es la única
defensa: aunque la entrada contenga comillas o código XQuery, viaja como valor.

Consulta del complemento por UUID (XPath sobre `db:get`):

```bash
curl -u admin:admin -G http://localhost:8080/rest/anuario \
  --data-urlencode 'query=declare variable $id external; db:get("anuario", $id || ".xml")/personaje' \
  --data-urlencode 'id=6b1f0d2a-0005-4a1e-9c3d-000000000005'
```

Validación de un documento sin guardarlo:

```bash
curl -u admin:admin -X POST http://localhost:8080/rest \
  -H "Content-Type: application/xml" \
  --data-binary '<?xml version="1.0" encoding="UTF-8"?>
<query xmlns="basex.org/rest">
  <text><![CDATA[
    import module namespace validate = "http://basex.org/modules/validate";
    declare variable $doc external;
    declare variable $esquema external;
    validate:xsd(parse-xml($doc), parse-xml($esquema))
  ]]></text>
  <variable name="doc" value="&lt;personaje id=&quot;6b1f0d2a-0005-4a1e-9c3d-000000000005&quot; revision=&quot;1&quot; operacion=&quot;6b1f0d2a-9005-4a1e-9c3d-000000000005&quot;&gt;&lt;patronus&gt;Ciervo&lt;/patronus&gt;&lt;varitas/&gt;&lt;historia&gt;Historia&lt;/historia&gt;&lt;/personaje&gt;"/>
  <variable name="esquema" value="...contenido del XSD..."/>
</query>'
```

En las escrituras del adaptador el XSD real se envía siempre, así que este
ejemplo sólo ilustra el sobre de la API; el contenido completo del esquema lo
carga `app/xml/esquema.py`.

## 5. Actualización con XQuery Update y validación previa

Una actualización combina tres pasos en una sola consulta:

1. Lee el documento con `db:get`.
2. Construye la nueva versión con `copy $c := $documento modify (...)`.
3. Valida `$nuevo` con `validate:xsd` y sólo entonces lo escribe con `db:put`.

Las cláusulas `replace value of node` / `replace node` son fragmentos fijos del
código, elegidos según los campos solicitados; los valores van como variables
externas. Si la validación falla, BaseX aborta antes de `db:put` y el documento
anterior queda intacto. La revisión se incrementa y el atributo `operacion`
recibe el identificador de la escritura actual.

## 6. Adaptador Python

`app/db/basex.py` expone `AdaptadorBaseX`, que se construye con la configuración
de la API y carga el XSD una vez. Es asíncrono porque usa `httpx.AsyncClient`,
igual que el comprobador de salud.

| Método | Efecto |
| --- | --- |
| `asegurar_base()` | Crea la base si no existe |
| `eliminar_base()` | Borra la base completa (mantenimiento y pruebas) |
| `existe(id)` | Indica si hay documento para ese UUID |
| `obtener(id)` | Devuelve `ComplementoXML`; 404 si no existe |
| `crear(id, patronus=…, historia=…, varitas=…, operacion=…)` | Crea el documento con revisión 1; 409 si ya existe |
| `actualizar(id, cambios, operacion=…, revision_esperada=…)` | XQuery Update; 409 si la revisión no coincide |
| `eliminar(id)` | Da de baja el complemento; 404 si no existe |
| `validar_documento(xml)` | Valida contra el XSD sin guardar |

`app/xml/complemento.py` define `ComplementoXML` (documento completo),
`CambiosComplemento` (campos a modificar, `None` deja el valor actual) y la
serialización con `xml.etree.ElementTree`.

Errores traducidos:

| Situación | Excepción | HTTP |
| --- | --- | --- |
| Complemento inexistente | `ComplementoXMLNoEncontradoException` | 404 |
| Documento que incumple el XSD | `DocumentoXMLInvalidoException` | 422 |
| Revisión esperada distinta | `ConflictoDatosException` | 409 |
| BaseX caído o credenciales rechazadas | `ServicioNoDisponibleException` | 503 |
| Respuesta inesperada de BaseX | `PersistenciaException` | 500 |

## 7. Persistencia tras reiniciar

Los documentos se guardan en el volumen `basex_datos`. Para comprobarlo:

```bash
curl -u admin:admin -X PUT http://localhost:8080/rest/anuario/6b1f0d2a-0005-4a1e-9c3d-000000000005.xml \
  -H "Content-Type: application/xml" \
  --data-binary @xsd/ejemplos/validos/complemento_completo.xml

docker compose restart basex

curl -u admin:admin http://localhost:8080/rest/anuario/6b1f0d2a-0005-4a1e-9c3d-000000000005.xml
```

El `PUT` directo de este ejemplo sirve sólo para depurar: no valida el XSD ni
gestiona la revisión. Las escrituras de la aplicación pasan siempre por el
adaptador.

## 8. Pruebas

Las pruebas unitarias no necesitan BaseX. Las de integración usan la base real
`anuario_pruebas`, que se borra al empezar y al terminar la sesión; si BaseX no
responde, se marcan como omitidas.

```bash
cd api
.venv/Scripts/python.exe -m pytest tests/unit/test_complemento_xml.py
BASEX_URL=http://127.0.0.1:18080/rest .venv/Scripts/python.exe -m pytest tests/integracion/test_basex.py
```

Con el stack de `docker compose` la URL es `http://127.0.0.1:8080/rest`. Las
pruebas cubren escritura y consulta por UUID, rechazo con diagnóstico, revisión
y actualización parcial, baja, ejemplos válidos e inválidos, y que un valor con
comillas no se interpreta como XQuery.

## 9. Alcance y siguientes pasos

R3-05 no crea todavía endpoints: el adaptador queda listo para que R3-06 lo
envuelva en un repositorio y R3-20 lo integre en la ficha combinada. Tampoco se
implementa aquí la tabla `OPERACIONES_PENDIENTES` ni los reintentos coordinados
de R3-25: la escritura valida y guarda en una sola consulta, pero la atomicidad
distribuida entre PostgreSQL y BaseX no existe por diseño.

R3-20 publica el CRUD en `/api/v1/personajes/{id}/magia` (GET, PUT, PATCH y
DELETE). Las dos escrituras comprueban el estado dentro de la propia consulta:
`db:exists` antes de crear y la comparación de `@revision` antes de modificar,
en el mismo XQuery que valida y guarda. Un choque devuelve `409` y no deja el
documento a medias. Si el documento no existe al modificar, se responde
`COMPLEMENTO_XML_NO_ENCONTRADO`.
