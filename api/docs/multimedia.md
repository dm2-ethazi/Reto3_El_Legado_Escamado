# Multimedia en R3-17 — retrato, galería y descarga

Documentación de los medios de la ficha: subida multipart, separación entre el
retrato vigente y la galería, metadatos y descarga por UUID. Cubre el issue
R3-17 y el criterio A-08 (una imagen se sube y se recupera con un MIME
coherente). R3-25 añade los vídeos con su duración real, la huella SHA-256 de
cada archivo y la limpieza de referencias huérfanas.

## 1. Alcance y decisiones

| Decisión | Motivo |
| --- | --- |
| El retrato y la galería son operaciones distintas | Sustituir la foto de perfil no debe mezclarse con añadir una imagen adicional |
| Un solo retrato vigente por ficha | Lo garantiza el índice parcial `medios_un_perfil_por_personaje` |
| El MIME se detecta leyendo el archivo | El `Content-Type` del multipart lo controla el cliente y no es fiable (A-08) |
| El nombre lo genera la API | Evita colisiones y que un nombre del cliente escape del directorio |
| Metadatos en PostgreSQL y bytes en disco | La base no se llena de binarios y el listado no lee archivos |
| Sin Pillow ni libmagic | La inspección es la misma en local, Docker y CI, sin dependencias nativas |

R3-25 (*Validar medios y GPS en servidor*) añade la subida de vídeo con MIME y
duración reales, la huella SHA-256 en cada fila y el informe de archivos y filas
huérfanas. Los vídeos comparten tabla con las imágenes y se distinguen por
`tipo = 'video'`.

## 2. Flujo de una subida

1. `ServicioMultimedia` comprueba que la ficha existe. Si no, lanza
   `PersonajeNoEncontradoException` (404) **antes** de tocar disco o base: así
   una ficha inexistente no deja archivos ni filas.
2. Rechaza un archivo vacío (415) o mayor que su límite: `MAXIMO_SUBIDA_BYTES`
   (25 MiB) en imágenes y `MAXIMO_SUBIDA_VIDEO_BYTES` (50 MiB) en vídeos (413).
3. `inspeccionar_imagen` lee la firma del archivo y devuelve el MIME real, las
   dimensiones y la extensión canónica.
4. Escribe el contenido en `medios/<personaje>/<uuid>.<ext>` con `AlmacenLocal`.
5. `RepositorioMultimediaPostgreSQL.guardar` inserta la fila; si es un perfil,
   borra el retrato anterior en la misma transacción y devuelve su ruta.
6. Ya confirmada la transacción, borra el archivo del retrato sustituido.
7. Si la escritura en PostgreSQL falla, el archivo recién creado se retira antes
   de propagar el error.

El resultado es que nunca hay dos retratos vigentes ni archivos huérfanos por un
fallo de la base.

## 3. Endpoints

| Método | Ruta | Cuerpo | Respuesta |
| --- | --- | --- | --- |
| POST | `/api/v1/personajes/{id}/multimedia/perfil` | `multipart/form-data`, campo `archivo` | `201` con `ImagenEsquema` y `Location` |
| POST | `/api/v1/personajes/{id}/multimedia/imagenes` | `multipart/form-data`, campo `archivo` | `201` con `ImagenEsquema` y `Location` |
| POST | `/api/v1/personajes/{id}/multimedia/videos` | `multipart/form-data`, campo `archivo` | `201` con `VideoEsquema` y `Location` |
| GET | `/api/v1/personajes/{id}/multimedia` | — | `MultimediaEsquema` (`imagenes`, `videos`) |
| GET | `/api/v1/multimedia/{id}` | — | `ImagenEsquema` o `VideoEsquema`, sin ruta interna |
| GET | `/api/v1/multimedia/{id}/contenido` | — | Bytes con `Content-Type` real, listos para pintar |
| DELETE | `/api/v1/multimedia/{id}` | — | `204` sin cuerpo; vale para imágenes y vídeos |

Ejemplo con `curl`:

```bash
curl -F "archivo=@retrato.png" \
  http://127.0.0.1:8000/api/v1/personajes/<uuid>/multimedia/perfil

curl -OJ http://127.0.0.1:8000/api/v1/multimedia/<uuid>/contenido

curl -X DELETE http://127.0.0.1:8000/api/v1/multimedia/<uuid>
```

`ImagenEsquema` publica `id`, `mime`, `bytes`, `fecha`, `tipo` (`perfil` o
`galeria`), `ancho`, `alto` y `url`. La descarga añade
`Content-Disposition: inline; filename="<uuid>.<ext>"` y
`Cache-Control: private, max-age=300`.

`url` es la dirección de descarga que Android y JavaFX usan tal cual para
mostrar la imagen: `GET` sobre esa URL devuelve los bytes con su `Content-Type`.
Sale absoluta con el host que ve el cliente, o con `URL_PUBLICA` si está
configurada (por ejemplo, detrás de un túnel de ngrok).

El retrato subido también aparece en `imagen_url` del listado y del detalle de
la ficha, así que la miniatura del listado cambia al sustituir el retrato. Si la
ficha no tiene retrato, `imagen_url` conserva la imagen del catálogo; el valor
guardado en PostgreSQL no cambia.

```json
{
  "id": "0c6a9a1e-5d1a-4fa2-9625-b4b31ea0f882",
  "mime": "image/png",
  "bytes": 333059,
  "fecha": "2026-12-09T08:23:18.515371Z",
  "tipo": "galeria",
  "ancho": 1024,
  "alto": 1024,
  "url": "https://uncivil-kindred-clock.ngrok-free.dev/api/v1/multimedia/0c6a9a1e-5d1a-4fa2-9625-b4b31ea0f882/contenido"
}
```

## 4. Detección real del MIME

`app/medios/imagen.py` no confía en el cliente:

- **PNG**: firma `\x89PNG\r\n\x1a\n` y bloque `IHDR` obligatorio; el ancho y el
  alto son los enteros big-endian de sus dos primeros campos.
- **JPEG**: firma `\xff\xd8\xff`; se recorren los segmentos hasta un marcador SOF
  (`0xC0`–`0xCF`, salvo `0xC4`, `0xC8` y `0xCC`) y se leen alto y ancho. Un JPEG
  válido sin SOF legible se acepta con dimensiones nulas, que el dominio admite.
- Cualquier otro contenido (GIF, WebP, texto) lanza `ArchivoInvalidoException`
  (415).

El MIME detectado decide la extensión del archivo, el valor de `medios.mime` y
el `Content-Type` de la descarga: un JPEG enviado como `foto.png` se guarda con
extensión `.jpg` y se descarga como `image/jpeg`.

### Vídeo

`app/medios/video.py` lee la duración real de la cabecera del archivo, sin
ffmpeg:

- **MP4**: recorre las cajas de nivel superior hasta `moov` y, dentro, `mvhd`;
  la duración es `duration / timescale`.
- **WebM**: recorre los elementos EBML hasta el bloque `Info` y lee
  `TimecodeScale` y `Duration`.
- Un archivo que no es MP4 ni WebM, o cuya duración no se puede leer, devuelve
  `415`: sin duración no se puede comprobar el límite ni guardar el metadato.
- Más de 60 s devuelve `422 VIDEO_DURACION_EXCEDIDA`. La comprobación ocurre
  antes de escribir en el almacén, así que un vídeo rechazado no deja archivo ni
  fila publicada.

## 5. Metadatos y almacenamiento

La tabla `medios` (migración 005) guarda `personaje_id`, `tipo`, `mime`, `bytes`,
`ruta`, `ancho`, `alto` y `creado_en`. La migración 007 fija el tope de `bytes`
según el tipo: 25 MiB en imágenes y 50 MiB en vídeos. Las restricciones están
descritas en
[postgresql.md](postgresql.md#8-tabla-de-medios-migración-005).

Los archivos viven en `DIRECTORIO_ALMACENAMIENTO/medios/<personaje>/<uuid>.<ext>`.
`AlmacenLocal` rechaza rutas absolutas o con `..` y escribe en un hilo aparte
para no bloquear el bucle de eventos. Cada escritura pasa por un temporal en el
mismo directorio y `os.replace`, de modo que un corte no deja un archivo
truncado. El servicio depende del protocolo `AlmacenArchivos`, así que las
pruebas usan un directorio temporal y un futuro almacén de objetos solo cambia
la construcción.

Cada fila guarda el SHA-256 del contenido en `medios.huella`, y el vídeo añade
`duracion_segundos`. `python -m app.medios.limpieza` coteja el almacén con la
tabla: informa de los archivos sin fila y de las filas sin archivo, y con
`--eliminar` borra los archivos sin fila (nunca las filas).

## 6. Errores

| Estado | Código | Cuándo |
| --- | --- | --- |
| `400` | `DATOS_INVALIDOS` / `ARCHIVO_INVALIDO` | Archivo vacío |
| `404` | `PERSONAJE_NO_ENCONTRADO` | La ficha de la subida o del listado no existe |
| `404` | `MEDIO_NO_ENCONTRADO` | El UUID del medio no existe (incluido un retrato sustituido o ya borrado) |
| `413` | `ARCHIVO_DEMASIADO_GRANDE` | Supera el límite: 25 MiB en imágenes o 50 MiB en vídeos |
| `415` | `ARCHIVO_INVALIDO` | El contenido real no es JPG ni PNG |
| `422` | `VIDEO_DURACION_EXCEDIDA` | El vídeo dura más de 60 segundos |
| `422` | `ERROR_VALIDACION` | Falta el campo `archivo` o el UUID de la ruta no es válido |
| `500` | `ERROR_PERSISTENCIA` | El archivo no está en el almacén |
| `503` | `SERVICIO_NO_DISPONIBLE` | PostgreSQL no responde |

Todos los errores usan el cuerpo homogéneo con `status`, `error`, `message` y
`request_id`, y la documentación de cada estado se publica en OpenAPI
(`responses` de cada operación, etiqueta `Multimedia`).

## 7. Configuración

| Variable | Uso |
| --- | --- |
| `DIRECTORIO_ALMACENAMIENTO` | Raíz de los archivos; los medios van a `medios/` |
| `MAXIMO_SUBIDA_BYTES` | Tamaño máximo de una imagen (25 MiB por defecto) |
| `MAXIMO_SUBIDA_VIDEO_BYTES` | Tamaño máximo de un vídeo (50 MiB por defecto) |
| `URL_PUBLICA` | Host público con el que se construyen las `url` de las imágenes; vacío usa el de la petición |

`python-multipart==0.0.20` es la dependencia que permite a FastAPI leer
`multipart/form-data`; está en `requirements.txt`.

## 8. Pruebas

| Grupo | Qué cubre |
| --- | --- |
| `tests/unit/test_medios.py` | Firma y dimensiones de PNG/JPEG, rechazo de otros formatos, almacén local y rutas inseguras, sustitución del retrato con borrado del archivo anterior, compensación si falla PostgreSQL, ficha inexistente sin archivos |
| `tests/contract/test_multimedia.py` | Subida de perfil, galería y vídeo, MIME coherente frente al declarado, descarga por UUID, `404` de ficha y de medio, `413`, `415`, `422` de duración y OpenAPI |
| `tests/unit/test_videos.py` | MIME y duración reales de MP4 y WebM, vídeo de 61 s rechazado sin publicar nada, huella del medio, archivos sin fila y filas sin archivo |
| `tests/integracion/test_repositorios_multimedia.py` | PostgreSQL real: inserción, orden del listado, reemplazo del retrato y borrado en cascada |

## 9. Verificación manual

Ejecutada el 3 de diciembre de 2026 contra una API temporal en
`127.0.0.1:8010`, PostgreSQL 16 en `127.0.0.1:5433` y una base aislada
(`anuario_medios`) que se borró al terminar:

| Comprobación | Resultado |
| --- | --- |
| Migraciones 001–005 en base vacía | aplicadas sin errores |
| PNG real de 6 × 4 por `multipart` | `201`, `image/png`, `6 × 4`, `Location` correcto |
| `GET /api/v1/personajes/{id}` | retrato con `tipo: perfil` en `multimedia.imagenes` |
| Descarga del medio | `200`, `image/png`, 74 bytes y SHA-256 idéntico al subido |
| JPEG declarado como PNG | guardado y descargado como `image/jpeg` |
| Segundo retrato | el anterior responde `404 MEDIO_NO_ENCONTRADO` |
| Ficha inexistente | `404 PERSONAJE_NO_ENCONTRADO` sin escribir nada |
| Baja de la ficha | `204`; sus medios responden `404` (filas en cascada) |

### Vídeo, huella y huérfanos (10 de diciembre de 2026)

Contra la API de `127.0.0.1:8000` y la base `anuario` con la migración 006:

| Comprobación | Resultado |
| --- | --- |
| MP4 de 61 s por `multipart` | `422 VIDEO_DURACION_EXCEDIDA`; la ficha sigue con 0 vídeos |
| Archivo vacío en `/multimedia/videos` | `415 ARCHIVO_INVALIDO` |
| MP4 de 3 s | `201`, `tipo: video`, `duracion_segundos: 3.0` y `url` |
| Descarga del vídeo | `200 video/mp4`, 140 bytes |
| `GET /api/v1/multimedia/{id}` | `200` con `tipo: video` y su duración |
| Baja de la ficha de prueba | `204`; la fila desaparece y el archivo queda para la limpieza |
| `python -m app.medios.limpieza` | informa del archivo sin fila; con `--eliminar` lo borra |

## 10. Borrado de un medio

`DELETE /api/v1/multimedia/{id}` elimina una imagen (retrato o galería) o un
vídeo por su UUID de multimedia. Primero borra la fila en PostgreSQL y después
retira el archivo del almacén. El medio deja de aparecer en la ficha y sus
metadatos y su descarga devuelven `404 MEDIO_NO_ENCONTRADO`. Repetir la baja
devuelve `404`. Si el retrato era el vigente, `imagen_url` vuelve a la imagen
del catálogo.

Cada medio expone su `revision` (empieza en 1) en los metadatos y en la cabecera
`ETag`. `DELETE /api/v1/multimedia/{id}` acepta `If-Match`: con una revisión
antigua devuelve `409 CONFLICTO_DATOS` sin borrar nada y con una cabecera mal
formada devuelve `400 DATOS_INVALIDOS`. Sin `If-Match`, o con `If-Match: *`, el
borrado no comprueba la revisión.

## 11. Fuera de alcance

- Endpoints de complementos XML: R3-20.
