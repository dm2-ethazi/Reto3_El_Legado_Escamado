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
- **Por defecto en móvil:** `https://uncivil-kindred-clock.ngrok-free.dev/`.
- Se cambia en la pantalla **Conexión**; solo acepta `http://` o `https://` con host.
- El tráfico HTTP sin cifrar está permitido (`usesCleartextTraffic="true"`) para la red local.

## Pantallas y funciones

### Inicio (`MainActivity`)
- Portada del anuario con indicador del estado de la API: **Conectado** (verde), **Parcial** (naranja) o **Sin conexión** (rojo).
- Al entrar o volver a la pantalla se consulta `GET /api/v1/health`; mientras se espera se ven tres puntos en movimiento.
- Accesos a **Alumnado** y **Conexión**.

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
- **Botón de cámara**: abre un menú con **Hacer foto** (avisa de que aún no está) y **Elegir de galería** (abre el selector de imágenes y sube el archivo como retrato con `POST /api/v1/personajes/{id}/multimedia/perfil`).
- Mientras sube una imagen se ve un diálogo con rueda y «Subiendo la imagen…».
- Botón **Multimedia** para abrir la galería del alumno.

### Multimedia (`MultimediaActivity`)
- Galería con pestañas y contador: **Imágenes (n)**, **Vídeos (n)** y **Lugares (n)**.
- Rejilla de dos columnas; cada tarjeta tiene su pie con tipo, tamaño y, en vídeo, duración.
- Pestaña **Imágenes**: trae las imágenes de la API (`detalle.imagenes`) y muestra el archivo desde `/api/v1/multimedia/{id}/contenido`. El menú «…» de cada imagen permite **Eliminar** (`DELETE /api/v1/multimedia/{id}`, 204). La tarjeta **Añadir imagen** abre la pantalla de subida.
- Pestaña **Vídeos**: muestra los vídeos que devuelve la API (sin borrado desde la app) y los guardados en el dispositivo durante la sesión (`MediosLocales`), que sí se pueden quitar. **Añadir vídeo** abre el formulario de vídeo.
- Pestaña **Lugares**: muestra los lugares guardados en la sesión con nombre y coordenadas; el menú «…» permite eliminarlos. **Añadir lugar** abre el mapa.
- Los vídeos y lugares locales viven solo en memoria: se pierden al cerrar la app.

### Añadir imagen (`AgregarActivity`, modo imagen)
- Selecciona una imagen JPG o PNG de hasta 25 MiB.
- **Hacer foto** avisa de que no está disponible; **Elegir de galería** abre el selector.
- **Guardar** la sube con `POST /api/v1/personajes/{id}/multimedia/imagenes` (`multipart/form-data`, campo `archivo`) y vuelve a la galería. Mientras sube se ve el mismo diálogo de carga y el botón queda deshabilitado.
- El tipo real se comprueba por los primeros bytes del archivo, no por su extensión.

### Añadir vídeo (`AgregarActivity`, modo vídeo)
- Selecciona un vídeo y muestra reproductor, nombre, duración y tamaño.
- Marca si es válido: duración de 0,5 a 60 segundos. Si pasa de 60 s, no deja guardarlo.
- **Guardar** lo añade a la lista local de la galería; no se envía a la API.

### Añadir ubicación (`AgregarActivity`, modo ubicación)
- Mapa real de OpenStreetMap con Leaflet dentro de un `WebView`; se mueve y se toca.
- Al tocar el mapa se coloca una marca y se rellenan latitud y longitud.
- **Guardar ubicación** pide nombre y punto marcado, y guarda el lugar en la lista local.
- **Centrar mapa** avisa de que aún no se lee la posición del dispositivo.

## Endpoints que usa la app

| Uso | Petición |
| --- | --- |
| Salud de la API | `GET /api/v1/health` (acepta 503 para mostrar «Parcial») |
| Listado paginado, búsqueda y filtro | `GET /api/v1/personajes?page=&size=20&casa=&nombre=&alias=` |
| Ficha completa | `GET /api/v1/personajes/{id}` |
| Subir retrato | `POST /api/v1/personajes/{id}/multimedia/perfil` (multipart, campo `archivo`) |
| Subir imagen de galería | `POST /api/v1/personajes/{id}/multimedia/imagenes` (multipart, campo `archivo`) |
| Borrar un medio | `DELETE /api/v1/multimedia/{id}` (204) |
| Ver el archivo de un medio | `GET /api/v1/multimedia/{id}/contenido` |

Todas las peticiones se hacen fuera del hilo principal con `HttpURLConnection`; el tiempo límite es de 8 s (30 s al subir un archivo).

## Estructura del código

```
app/src/main/java/com/dm2/anuariomagico/
  ApiClient.kt          Cliente HTTP y llamadas a la API
  Ajustes.kt            Dirección de la API en SharedPreferences
  Salud.kt              Interpretación de /api/v1/health
  Personaje.kt          Modelo del listado
  Detalle.kt            Modelo de la ficha y de los medios
  AlumnoAdapter.kt      Adaptador del listado
  BaseScreen.kt         Barra superior, navegación inferior y diálogo de subida
  MainActivity.kt       Portada
  AlumnadoActivity.kt   Listado paginado
  FichaActivity.kt      Ficha del personaje
  MultimediaActivity.kt Galería con pestañas
  AgregarActivity.kt    Añadir imagen, vídeo o ubicación
  ConexionActivity.kt   Ajustes de conexión y estado de la API
  MediosLocales.kt      Vídeos y lugares en memoria
  ImageCache.kt         Carga de imágenes del dispositivo y de la API
  CargandoPuntos.kt     Animación de tres puntos
  Casas.kt              Píldora de la casa
  Texto.kt              Normalización de texto para ordenar
app/src/main/res/layout/   Pantallas y tarjetas
app/src/main/res/values/   Textos, colores, temas y tamaños
```

## Dependencias

AndroidX Activity, AppCompat, Core, ConstraintLayout, RecyclerView y Material. El cliente HTTP usa `HttpURLConnection` de la biblioteca estándar; el mapa se carga con Leaflet desde CDN dentro de un `WebView`.

## Pendiente

- Captura real con la cámara (hoy solo se avisa).
- Subir vídeos y lugares a la API; ahora se guardan en memoria.
- Leer la ubicación del dispositivo para el botón **Centrar mapa**.
