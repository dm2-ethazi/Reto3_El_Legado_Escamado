# Anuario Digital — app Android

App nativa de Android (`com.dm2.anuariomagico`) para consultar el anuario de personajes de Hogwarts y gestionar su multimedia. Habla con la API común (FastAPI) que está en `../api/`.

## Requisitos

- JDK 21.
- Android SDK con la plataforma 37 (`compileSdk 37`, `minSdk 30`).
- `local.properties` con la ruta del SDK (`sdk.dir=...`).

## Compilar e instalar

```bash
cd android
./gradlew assembleDebug
```

El APK de depuración queda en `app/build/outputs/apk/debug/app-debug.apk`. Para instalarlo en un emulador o móvil conectado:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Lanza el emulador y ejecuta:

```bash
adb shell monkey -p com.dm2.anuariomagico 1
```

## Dirección de la API

La app lee la dirección base de `SharedPreferences` (`Ajustes.kt`), así que se puede cambiar sin recompilar.

- **Por defecto en emulador:** `http://10.0.2.2:8000` (el equipo anfitrión).
- **Por defecto en móvil:** `https://uncivil-kindred-clock.ngrok-free.dev` (sin barra final).
- Se cambia en la pantalla **Conexión**; solo acepta `http://` o `https://` con host.
- El tráfico HTTP sin cifrar está permitido (`usesCleartextTraffic="true"`) para la red local.

## Pantallas y funciones

- **Orientación**: la app gira con el dispositivo. En horizontal usa las variantes de `res/layout-land/`: Inicio en dos columnas, Alumnado con búsqueda y filtros a la izquierda y la lista a la derecha, Ficha con retrato a la izquierda y datos a la derecha, Multimedia en dos columnas como la ficha (alumno y pestañas a la izquierda, rejilla a la derecha), los formularios con zona de vista previa o mapa a la izquierda y acciones a la derecha, y Conexión con las dos tarjetas en paralelo. `values-land/dimens.xml` reduce la barra superior y la barra inferior.
- **Pantallas anchas en horizontal** (`sw600dp-land`, como el Xiaomi 23073RPBFG: 1920×1200 px a 280 ppp = 1097×686 dp): `layout-sw600dp-land/activity_multimedia.xml` repite las dos columnas con avatar y pestañas más grandes, y `values-sw600dp-land/dimens.xml` márgenes de 32 dp. La rejilla de `MultimediaActivity` elige el tamaño de tarjeta según el ancho real de la rejilla y de la pantalla: 132 dp en móvil vertical, 112 dp en móvil horizontal (cabecera lateral), 170 dp desde 600 dp y 190 dp desde 900 dp; el pie de tarjeta pasa a 12,5sp en pantallas anchas.
- **Alumnado en pantalla ancha en horizontal** (`layout-sw600dp-land/activity_alumnado.xml`): búsqueda de 56 dp de alto con letra de 16sp, filtros de casa en vertical (48 dp de alto cada uno, 15sp y a todo el ancho de la columna) y botones Anterior/Siguiente de 48 dp de alto con 14sp. En móvil vertical miden 44 dp y en horizontal 40 dp.
- **Barra del sistema**: se oculta la barra de navegación del sistema (`hide(navigationBars())`), que vuelve a asomar al deslizar desde el borde; la barra de estado sigue visible. El helper `ocultarBarraNavegacion(activity)` está en `BaseScreen.kt` y se aplica al montar cada pantalla y en `onWindowFocusChanged`.
- **Estado al girar**: cada pantalla guarda su estado con `onSaveInstanceState` y lo recupera al girar (no se usa `configChanges`, para no perder los layouts `-land`): pestaña y scroll en Multimedia; URIs de imagen, foto, vídeo y grabado y latitud/longitud en Agregar; búsqueda, casa, página y scroll en Alumnado; posición y estado de reproducción en el reproductor.

### Inicio (`MainActivity`)
- Portada del anuario con indicador del estado de la API: **Conectado** (verde), **Parcial** (naranja) o **Sin conexión** (rojo).
- Al entrar o volver a la pantalla se consulta `GET /api/v1/health`; mientras se espera se ven tres puntos en movimiento.
- Desplegable **Idioma** (Español, Euskara, English) en una píldora crema con borde marrón que cambia el idioma de toda la app y se guarda entre sesiones. El título y el selector van sobre una lámina de pergamino para leerse sobre el castillo.
- Accesos a **Alumnado** y **Conexión**.

## Idiomas

- Textos en `res/values/strings.xml` (español, por defecto), `res/values-eu/strings.xml` (euskera) y `res/values-en/strings.xml` (inglés). Las tres versiones tienen las mismas claves.
- El idioma se elige en la píldora crema de Inicio o en la de la barra superior (ES, EU, EN), que aparece en todas las pantallas interiores; `Idioma.kt` aplica el cambio con `AppCompatDelegate.setApplicationLocales` y la app se recrea con los textos nuevos.
- Android 13 o superior guarda el idioma en el sistema; en Android 11 y 12 lo guarda AppCompat mediante el servicio `AppLocalesMetadataHolderService` del manifiesto (`autoStoreLocales=true`).
- Sin elección guardada, sigue el idioma del dispositivo si es euskera o inglés; si no, usa el español.

### Conexión (`ConexionActivity`)
- Edita y valida la dirección de la API y la guarda.
- Muestra el endpoint de salud, la versión, el entorno, los servicios disponibles y la latencia de la última comprobación.
- Estados: **Sin comprobar**, **Comprobando…**, **Conectado**, **Parcial** y **Error** con el detalle del fallo.
- Un 503 de health se considera **Parcial** si queda algún servicio en pie; si todos los servicios que informa están caídos, pasa a **Error**. Botón **Guardar y comprobar** para reintentar sin cerrar la app.

### Alumnado (`AlumnadoActivity`)
- Listado paginado de personajes con páginas de 20 (`page` y `size` en `GET /api/v1/personajes`).
- Botones **Anterior** y **Siguiente**; cada página sustituye a la anterior. No hay carga al bajar.
- Búsqueda por nombre o alias (con espera de 350 ms desde la última tecla). Como la API no combina los dos campos, la app pide `nombre` y `alias` por separado y une las páginas sin repetir fichas (`ApiClient.Busqueda`).
- Chips de casa: Todas, Gryffindor, Hufflepuff, Ravenclaw y Slytherin. La casa se envía a la API como `casa`.
- Estados: cargando, listado, vacío, «Ningún alumno coincide» y error con **Reintentar**.
- Botón de recarga en la barra superior; refresca desde la página 1.
- Al tocar una ficha se abre **Ficha**.

### Ficha (`FichaActivity`)
- Pinta primero el resumen que llega del listado y después consulta `GET /api/v1/personajes/{id}`.
- Campos: nombre, casa, rol, especie, género, nacimiento, nacionalidad, alias y descripción.
- Dato verificado antes que aproximado: si falta el real, se muestra el provisional con la etiqueta «Nacimiento provisional» o «Nacionalidad provisional».
- Fecha en formato `dd/MM/yyyy`.
- Un 404 muestra «Ese identificador no existe en la API» sin botón; un fallo de red muestra el error con **Reintentar**.
- Al pulsar la **foto de perfil** se abre a pantalla completa; un toque la cierra.
- **Botón de cámara**: abre un menú con **Hacer foto** y **Elegir de galería**. **Hacer foto** pide permiso de cámara y abre la cámara del sistema; la foto se sube como retrato con `POST /api/v1/personajes/{id}/multimedia/perfil`. **Elegir de galería** abre el selector de imágenes y sube el archivo como retrato. Si se deniega el permiso, se avisa y la app sigue funcionando.
- Mientras sube una imagen se ve un diálogo con rueda y «Subiendo la imagen…».
- Botón **Multimedia** para abrir la galería del alumno.

### Multimedia (`MultimediaActivity`)
- Galería con pestañas y contador: **Imágenes (n)**, **Vídeos (n)** y **Lugares (n)**.
- Botón de recarga en la barra superior, como en Alumnado; vuelve a pedir el detalle del alumno.
- Rejilla de dos columnas con tarjetas cuadradas; cada tarjeta tiene su pie con tipo, tamaño y, en vídeo, duración. En horizontal, la galería tiene dos columnas como la ficha: alumno y pestañas a la izquierda y rejilla a la derecha.
- Pestaña **Imágenes**: trae las imágenes de la API (`detalle.imagenes`) y muestra el archivo desde `/api/v1/multimedia/{id}/contenido`. Al pulsar una tarjeta se abre la imagen a pantalla completa. El menú «…» de cada imagen permite **Eliminar** (`DELETE /api/v1/multimedia/{id}`, 204). La tarjeta **Añadir imagen** abre la pantalla de subida.
- Pestaña **Vídeos**: muestra los vídeos que devuelve la API. Al pulsar una tarjeta se abre `ReproductorActivity` a pantalla completa con controles, botón de volver arriba a la izquierda y la pantalla encendida (`FLAG_KEEP_SCREEN_ON`). El vídeo remoto se descarga antes al caché de la app («Cargando vídeo…») y se reproduce desde el archivo local, porque el servidor no atiende peticiones `Range` y entrega siempre el archivo completo con un 200. El menú «…» permite **Eliminar** (`DELETE /api/v1/multimedia/{id}`). **Añadir vídeo** abre el formulario de vídeo.
- Pestaña **Lugares**: cada alumno tiene como mucho un lugar, el de la API (`ubicacion_muggle`), con nombre y coordenadas. Al pulsar la tarjeta se abre un mapa con la marca del lugar. El menú «…» permite **Modificar** (abre el formulario relleno) y **Eliminar** (`PUT /api/v1/personajes/{id}/ubicacion` con cuerpo `null`). La tarjeta **Añadir lugar** solo aparece si el alumno no tiene lugar; si ya lo tiene, se modifica desde el menú «…».

### Añadir imagen (`AgregarActivity`, modo imagen)
- Selecciona una imagen JPG o PNG de hasta 25 MiB.
- **Hacer foto** pide permiso de cámara y abre la cámara del sistema; la imagen se previsualiza igual que la de galería. **Elegir de galería** abre el selector.
- **Guardar** la sube con `POST /api/v1/personajes/{id}/multimedia/imagenes` (`multipart/form-data`, campo `archivo`) y vuelve a la galería. Mientras sube se ve el mismo diálogo de carga y el botón queda deshabilitado.
- El tipo real se comprueba por los primeros bytes del archivo, no por su extensión.

### Añadir vídeo (`AgregarActivity`, modo vídeo)
- **Elegir de galería** selecciona un vídeo; **Grabar vídeo** pide permisos de cámara y micrófono y abre la grabadora del sistema con un límite de 60 segundos. Si se deniegan, se avisa y la app sigue funcionando.
- Muestra reproductor, nombre, duración y tamaño, y marca si es válido: duración de 0,5 a 60 s, MIME real MP4 o WebM (por los primeros bytes) y hasta 50 MiB. Si pasa de 60 s, no deja guardarlo ni lo transmite.
- **Guardar** lo sube con `POST /api/v1/personajes/{id}/multimedia/videos` (`multipart/form-data`, campo `archivo`), con el botón deshabilitado y el diálogo de carga; al ir bien se vuelve a la galería. Un error HTTP o de red se muestra sin cerrar la pantalla.

### Añadir ubicación (`AgregarActivity`, modo ubicación)
- Mapa real de OpenStreetMap con Leaflet dentro de un `WebView`; se mueve y se toca.
- Al tocar el mapa se coloca una marca y se rellenan latitud y longitud.
- **Guardar ubicación** pide un nombre libre y las coordenadas. Se pueden tocar en el mapa o escribir la latitud y la longitud en sus campos (aceptan coma decimal; rango latitud -90..90 y longitud -180..180); al escribir, la marca y el mapa se mueven. Se guarda con `PUT /api/v1/personajes/{id}/ubicacion` (`nombre_lugar`, `latitud`, `longitud`), que crea el lugar o sustituye el que ya hay.
- En modo **Modificar** el formulario llega con el nombre, las coordenadas y la marca del lugar actual.
- Al abrir el formulario se pide permiso de ubicación. Si se concede, en un lugar nuevo se rellenan las coordenadas reales del dispositivo (con `LocationManager`) y la marca; en modo modificar no se pisan las que ya hay.
- **Centrar mapa** pide el permiso si falta y centra el mapa y la marca en la posición real. Si se deniega el permiso o no hay GPS/última posición, se avisa y el mapa y las coordenadas manuales siguen funcionando.

## Endpoints que usa la app

| Uso | Petición |
| --- | --- |
| Salud de la API | `GET /api/v1/health` (acepta 503 para mostrar «Parcial») |
| Listado paginado, búsqueda y filtro | `GET /api/v1/personajes?page=&size=20&casa=&nombre=&alias=` |
| Ficha completa | `GET /api/v1/personajes/{id}` |
| Subir retrato | `POST /api/v1/personajes/{id}/multimedia/perfil` (multipart, campo `archivo`) |
| Subir imagen de galería | `POST /api/v1/personajes/{id}/multimedia/imagenes` (multipart, campo `archivo`) |
| Subir vídeo | `POST /api/v1/personajes/{id}/multimedia/videos` (multipart, campo `archivo`) |
| Borrar un medio | `DELETE /api/v1/multimedia/{id}` (204) |
| Crear o modificar la ubicación | `PUT /api/v1/personajes/{id}/ubicacion` con `nombre_lugar`, `latitud` y `longitud` |
| Borrar la ubicación | `PUT /api/v1/personajes/{id}/ubicacion` con cuerpo `null` |
| Ver el archivo de un medio | `GET /api/v1/multimedia/{id}/contenido` |

Todas las peticiones se hacen fuera del hilo principal con `HttpURLConnection`; el tiempo límite es de 8 s (30 s al subir un archivo).

## Estructura del código

```
app/src/main/java/com/dm2/anuariomagico/
  ApiClient.kt          Cliente HTTP y llamadas a la API
  Ajustes.kt            Dirección de la API en SharedPreferences
  Idioma.kt             Idiomas admitidos y cambio de idioma con AppCompat
  Salud.kt              Interpretación de /api/v1/health
  Personaje.kt          Modelo del listado
  Detalle.kt            Modelo de la ficha y de los medios
  AlumnoAdapter.kt      Adaptador del listado
  BaseScreen.kt         Barra superior, navegación inferior y diálogo de subida
  MainActivity.kt       Portada
  AlumnadoActivity.kt   Listado paginado
  FichaActivity.kt      Ficha del personaje
  MultimediaActivity.kt Galería con pestañas
  ReproductorActivity.kt Reproductor a pantalla completa
  AgregarActivity.kt    Añadir imagen, vídeo o ubicación
  Archivos.kt           Archivos temporales para la cámara (FileProvider)
  ConexionActivity.kt   Ajustes de conexión y estado de la API
  MediosLocales.kt      Vídeos en memoria (sin uso)
  ImageCache.kt         Carga de imágenes del dispositivo y de la API
  CargandoPuntos.kt     Animación de tres puntos
  Casas.kt              Píldora de la casa
  Texto.kt              Normalización de texto para ordenar
app/src/main/res/layout/   Pantallas y tarjetas
app/src/main/res/values/   Textos, colores, temas y tamaños
```

## Dependencias

AndroidX Activity, AppCompat, Core, ConstraintLayout, RecyclerView y Material. El cliente HTTP usa `HttpURLConnection` de la biblioteca estándar; el mapa se carga con Leaflet desde CDN dentro de un `WebView`.

## Permisos

- `INTERNET`: consultas y subidas a la API.
- `CAMERA`: hacer fotos y grabar vídeo.
- `RECORD_AUDIO`: grabar vídeo con sonido.
- `ACCESS_FINE_LOCATION` y `ACCESS_COARSE_LOCATION`: leer la ubicación real para el lugar.
- Se piden en el momento de usarlos; si se deniegan, la app avisa y sigue funcionando con la galería o las coordenadas manuales.
