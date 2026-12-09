# Multimedia en R3-17 — retrato, galería y descarga

Documentación del intercambio inicial de medios entre los clientes y la API:
subida multipart, separación entre el retrato vigente y la galería, metadatos y
descarga por UUID. Cubre las tareas del issue R3-17 y el criterio A-08 (una
imagen se sube y se recupera con un MIME coherente).

## 1. Alcance y decisiones

| Decisión | Motivo |
| --- | --- |
| El retrato y la galería son operaciones distintas | Sustituir la foto de perfil no debe mezclarse con añadir una imagen adicional |
| Un solo retrato vigente por ficha | Lo garantiza el índice parcial `medios_un_perfil_por_personaje` |
| El MIME se detecta leyendo el archivo | El `Content-Type` del multipart lo controla el cliente y no es fiable (A-08) |
| El nombre lo genera la API | Evita colisiones y que un nombre del cliente escape del directorio |
| Metadatos en PostgreSQL y bytes en disco | La base no se llena de binarios y el listado no lee archivos |
| Sin Pillow ni libmagic | La inspección es la misma en local, Docker y CI, sin dependencias nativas |

La subida de vídeo queda para R3-25 (*Validar medios y GPS en servidor*):
`Video`, `VideoEsquema` y la duración máxima de 60 s ya existen en el dominio,
pero ningún endpoint los acepta aún.

## 2. Flujo de una subida

1. `ServicioMultimedia` comprueba que la ficha existe. Si no, lanza
   `PersonajeNoEncontradoException` (404) **antes** de tocar disco o base: así
   una ficha inexistente no deja archivos ni filas.
2. Rechaza un archivo vacío (415) o mayor que `MAXIMO_SUBIDA_BYTES` (413).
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
| GET | `/api/v1/personajes/{id}/multimedia` | — | `MultimediaEsquema` (`imagenes`, `videos`) |
| GET | `/api/v1/multimedia/{id}` | — | `ImagenEsquema` sin ruta interna |
| GET | `/api/v1/multimedia/{id}/contenido` | — | Bytes con `Content-Type` real, listos para pintar |

Ejemplo con `curl`:

```bash
curl -F "archivo=@retrato.png" \
  http://127.0.0.1:8000/api/v1/personajes/<uuid>/multimedia/perfil

curl -OJ http://127.0.0.1:8000/api/v1/multimedia/<uuid>/contenido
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

## 5. Metadatos y almacenamiento

La tabla `medios` (migración 005) guarda `personaje_id`, `tipo`, `mime`, `bytes`,
`ruta`, `ancho`, `alto` y `creado_en`. Las restricciones están descritas en
[postgresql.md](postgresql.md#8-tabla-de-medios-migración-005).

Los archivos viven en `DIRECTORIO_ALMACENAMIENTO/medios/<personaje>/<uuid>.<ext>`.
`AlmacenLocal` rechaza rutas absolutas o con `..` y escribe en un hilo aparte
para no bloquear el bucle de eventos. El servicio depende del protocolo
`AlmacenArchivos`, así que las pruebas usan un directorio temporal y un futuro
almacén de objetos solo cambia la construcción.

## 6. Errores

| Estado | Código | Cuándo |
| --- | --- | --- |
| `400` | `DATOS_INVALIDOS` / `ARCHIVO_INVALIDO` | Archivo vacío |
| `404` | `PERSONAJE_NO_ENCONTRADO` | La ficha de la subida o del listado no existe |
| `404` | `MEDIO_NO_ENCONTRADO` | El UUID del medio no existe (incluido un retrato sustituido) |
| `413` | `ARCHIVO_DEMASIADO_GRANDE` | Supera `MAXIMO_SUBIDA_BYTES` (25 MiB) |
| `415` | `ARCHIVO_INVALIDO` | El contenido real no es JPG ni PNG |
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
| `MAXIMO_SUBIDA_BYTES` | Tamaño máximo por archivo (25 MiB por defecto) |
| `URL_PUBLICA` | Host público con el que se construyen las `url` de las imágenes; vacío usa el de la petición |

`python-multipart==0.0.20` es la dependencia que permite a FastAPI leer
`multipart/form-data`; está en `requirements.txt`.

## 8. Pruebas

| Grupo | Qué cubre |
| --- | --- |
| `tests/unit/test_medios.py` | Firma y dimensiones de PNG/JPEG, rechazo de otros formatos, almacén local y rutas inseguras, sustitución del retrato con borrado del archivo anterior, compensación si falla PostgreSQL, ficha inexistente sin archivos |
| `tests/contract/test_multimedia.py` | Subida de perfil y galería, MIME coherente frente al declarado, descarga por UUID, `404` de ficha y de medio, `413`, `415`, `422` y OpenAPI |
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

## 10. Fuera de alcance

- Subida de vídeo, comprobación de su duración y limpieza de huérfanos: R3-25,
  que depende de R3-17. Hoy la fila desaparece en cascada y el archivo queda en
  el almacén.
- Borrado individual de un medio: R3-25.
- Endpoints de complementos XML: R3-20.
