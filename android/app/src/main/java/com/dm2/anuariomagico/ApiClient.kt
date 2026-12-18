package com.dm2.anuariomagico

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Fallo HTTP con su código, para separar un 404 de un fallo de red. */
class ErrorHttp(val codigo: Int, mensaje: String) : IOException(mensaje)

/** Una página del listado, con el total real de coincidencias. */
data class PaginaPersonajes(
    val items: List<Personaje>,
    val pagina: Int,
    val total: Int,
    val totalPaginas: Int
)

/**
 * Cliente HTTP común de la app. La dirección base se lee de [Ajustes], así que
 * apuntar a otro servidor no requiere recompilar.
 *
 * Todas las llamadas son bloqueantes: se ejecutan fuera del hilo principal.
 */
object ApiClient {

    const val RUTA_SALUD = "/api/v1/health"
    const val RUTA_PERSONAJES = "/api/v1/personajes"

    private const val TIEMPO_LIMITE_MS = 8_000

    /** La API admite hasta 100 fichas por página; con 20 se pagina más fino. */
    const val TAMANO_PAGINA = 20

    /** La API no acepta nombre y alias a la vez: se piden por separado. */
    private val CAMPOS_BUSQUEDA = listOf("nombre", "alias")

    /**
     * health responde 503 cuando uno de sus servicios dependientes está caído,
     * pero el cuerpo sigue describiendo el estado: se acepta para mostrarlo.
     */
    private val ACEPTA_PARCIAL = setOf(503)

    /** URL completa de health, para mostrarla en pantalla. */
    fun urlSalud(contexto: Context): String = Ajustes.apiUrl(contexto) + RUTA_SALUD

    /** URL completa del listado. */
    fun urlPersonajes(contexto: Context): String =
        Ajustes.apiUrl(contexto) + RUTA_PERSONAJES

    /** URL completa de la ficha de un personaje. */
    fun urlFicha(contexto: Context, id: String): String =
        urlPersonajes(contexto) + "/" + id

    /** URL del archivo de un medio (retrato o imagen de galería). */
    fun urlMedio(contexto: Context, id: String): String =
        Ajustes.apiUrl(contexto) + "/api/v1/multimedia/" + id + "/contenido"

    /** Retrato de la ficha: POST multipart con el campo `archivo`. */
    fun urlPerfil(contexto: Context, id: String): String =
        urlFicha(contexto, id) + "/multimedia/perfil"

    /** Galería de la ficha: POST multipart con el campo `archivo`. */
    fun urlGaleria(contexto: Context, id: String): String =
        urlFicha(contexto, id) + "/multimedia/imagenes"

    /** Vídeos de la ficha: POST multipart con el campo `archivo`. */
    fun urlVideos(contexto: Context, id: String): String =
        urlFicha(contexto, id) + "/multimedia/videos"

    /** Borrado de un medio por su id: DELETE /api/v1/multimedia/{id}. */
    fun urlMedioBorrar(contexto: Context, id: String): String =
        Ajustes.apiUrl(contexto) + "/api/v1/multimedia/" + id

    /**
     * Borra un medio de la API (retrato o imagen de galería). El servidor
     * responde 204 sin cuerpo; un 404 avisa de que el medio ya no existe.
     */
    fun borrarMedio(contexto: Context, id: String) {
        borrar(urlMedioBorrar(contexto, id))
    }

    /** Ubicación GPS de la ficha: PUT con `null` borra las coordenadas. */
    fun urlUbicacion(contexto: Context, id: String): String =
        urlFicha(contexto, id) + "/ubicacion"

    /** Borra la ubicación del personaje mandando un cuerpo `null`. */
    fun borrarUbicacion(contexto: Context, id: String) {
        enviar(urlUbicacion(contexto, id), "PUT", "null")
    }

    /** Crea o sustituye la única ubicación del personaje. */
    fun guardarUbicacion(
        contexto: Context,
        id: String,
        nombre: String,
        latitud: Double,
        longitud: Double
    ) {
        val cuerpo = JSONObject()
            .put("nombre_lugar", nombre)
            .put("latitud", latitud)
            .put("longitud", longitud)
            .toString()
        enviar(urlUbicacion(contexto, id), "PUT", cuerpo)
    }

    private fun enviar(url: String, metodo: String, cuerpoJson: String) {
        val datos = cuerpoJson.toByteArray(Charsets.UTF_8)
        val conexion = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = metodo
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
            setFixedLengthStreamingMode(datos.size)
            connectTimeout = TIEMPO_LIMITE_MS
            readTimeout = TIEMPO_LIMITE_MS
            useCaches = false
        }

        try {
            conexion.outputStream.use { it.write(datos) }
            val codigo = conexion.responseCode
            if (codigo !in 200..299) {
                val cuerpo = conexion.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw ErrorHttp(codigo, mensajeError(codigo, cuerpo))
            }
        } finally {
            conexion.disconnect()
        }
    }

    /** Límite de la API por archivo: 25 MiB. */
    private const val MAXIMO_IMAGEN = 25 * 1024 * 1024

    /**
     * Sube una imagen JPG o PNG: el retrato ([perfil] a true) o una imagen más de
     * la galería. El servidor detecta el tipo real leyendo el archivo y responde
     * con sus metadatos, incluida la URL para mostrarla.
     */
    fun subirImagen(contexto: Context, id: String, uri: Uri, perfil: Boolean): ImagenMedia {
        val datos = contexto.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("No se pudo leer la imagen elegida")
        if (datos.isEmpty()) throw IOException("El archivo está vacío")
        if (datos.size > MAXIMO_IMAGEN) throw IOException("La imagen pasa de 25 MB")

        val origen = tipoImagen(datos)
            ?: throw IOException("Solo se admiten imágenes JPG o PNG")
        val nombre = "imagen." + if (origen == "image/png") "png" else "jpg"
        val url = if (perfil) urlPerfil(contexto, id) else urlGaleria(contexto, id)

        return ImagenMedia.interpretar(postArchivo(url, "archivo", nombre, origen, datos))
    }

    /** Límite de la API por vídeo: 50 MiB. */
    private const val MAXIMO_VIDEO = 50 * 1024 * 1024

    /**
     * Sube un vídeo MP4 o WebM a la ficha. El servidor comprueba el tipo real y
     * la duración (más de 60 s devuelve 422) y responde con sus metadatos.
     */
    fun subirVideo(contexto: Context, id: String, uri: Uri): VideoMedia {
        val datos = contexto.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("No se pudo leer el vídeo elegido")
        if (datos.isEmpty()) throw IOException("El archivo está vacío")
        if (datos.size > MAXIMO_VIDEO) throw IOException("El vídeo pasa de 50 MB")

        val origen = tipoVideo(datos)
            ?: throw IOException("Solo se admiten vídeos MP4 o WebM")
        val nombre = if (origen == "video/webm") "video.webm" else "video.mp4"

        return VideoMedia.interpretar(
            postArchivo(
                urlVideos(contexto, id),
                "archivo",
                nombre,
                origen,
                datos,
                tiempoLecturaMs = 120_000
            )
        )
    }

    /** Tipo real del vídeo por sus primeros bytes: MP4, WebM o nada. */
    private fun tipoVideo(datos: ByteArray): String? {
        if (datos.size < 12) return null
        val mp4 = datos[4] == 'f'.code.toByte() && datos[5] == 't'.code.toByte() &&
            datos[6] == 'y'.code.toByte() && datos[7] == 'p'.code.toByte()
        if (mp4) return "video/mp4"
        val webm = datos[0] == 0x1A.toByte() && datos[1] == 0x45.toByte() &&
            datos[2] == 0xDF.toByte() && datos[3] == 0xA3.toByte()
        return if (webm) "video/webm" else null
    }

    /** Tipo real de la imagen por sus primeros bytes: JPG, PNG o nada. */
    private fun tipoImagen(datos: ByteArray): String? {
        if (datos.size < 8) return null
        val png = datos[0] == 0x89.toByte() && datos[1] == 'P'.code.toByte() &&
            datos[2] == 'N'.code.toByte() && datos[3] == 'G'.code.toByte()
        if (png) return "image/png"
        val jpg = datos[0] == 0xFF.toByte() && datos[1] == 0xD8.toByte()
        return if (jpg) "image/jpeg" else null
    }

    fun salud(contexto: Context): Salud =
        Salud.interpretar(get(urlSalud(contexto), codigosAceptados = ACEPTA_PARCIAL))

    /** Una página real del listado, ya filtrada por [casa]. */
    fun paginaListado(contexto: Context, casa: String?, pagina: Int): PaginaPersonajes =
        paginaCon(contexto, pagina, casa, null)

    /**
     * Búsqueda paginada por texto. La API no combina `nombre` y `alias` en una
     * sola petición, así que se piden por separado y se van uniendo sus páginas:
     * cada campo llega ordenado por nombre y se sacan las fichas sin repetir.
     */
    class Busqueda(contexto: Context, private val consulta: String, private val casa: String?) {

        private class Fuente(val campo: String) {
            var pagina = 0
            var totalPaginas = 0
            val restantes = ArrayDeque<Personaje>()
            var agotada = false
        }

        private val contexto = contexto.applicationContext
        private val fuentes = CAMPOS_BUSQUEDA.map { Fuente(it) }
        private val vistos = HashSet<String>()
        private val paginas = ArrayList<List<Personaje>>()
        private var terminada = false

        /** Página [numero] del listado unido; si ya se cargó, no se repite. */
        fun pagina(numero: Int, tamano: Int): List<Personaje> {
            while (!terminada && paginas.size < numero) {
                val items = leer(tamano)
                if (items.size < tamano) terminada = true
                paginas += items
            }
            return paginas.getOrElse(numero - 1) { emptyList() }
        }

        /** Páginas cargadas; cuando [terminada], es el total real. */
        fun totalPaginas(): Int = paginas.size

        /** Fichas únicas recorridas: el total real cuando [terminada]. */
        fun total(): Int = paginas.sumOf { it.size }

        /** Ya se recorrieron todas las coincidencias. */
        fun terminada(): Boolean = terminada

        /** Siguiente tanda del listado unido, con las fichas repetidas fuera. */
        private fun leer(tamano: Int): List<Personaje> {
            val salida = ArrayList<Personaje>(tamano)
            while (salida.size < tamano) {
                fuentes.forEach { rellenar(it) }
                val vivas = fuentes.filter { it.restantes.isNotEmpty() }
                if (vivas.isEmpty()) break
                // Cada fuente va ordenada por nombre: se saca la menor de todas.
                val primera = vivas.minByOrNull { Texto.normalizar(it.restantes.first().nombre) }!!
                val ficha = primera.restantes.removeFirst()
                if (vistos.add(ficha.id)) salida += ficha
            }
            return salida
        }

        private fun rellenar(fuente: Fuente) {
            if (fuente.restantes.isNotEmpty() || fuente.agotada) return
            if (fuente.totalPaginas > 0 && fuente.pagina >= fuente.totalPaginas) {
                fuente.agotada = true
                return
            }

            val datos = paginaCon(contexto, fuente.pagina + 1, casa, fuente.campo to consulta)
            fuente.pagina = datos.pagina
            fuente.totalPaginas = datos.totalPaginas
            datos.items.forEach { fuente.restantes.addLast(it) }
            if (datos.items.isEmpty()) fuente.agotada = true
        }
    }

    /** Ficha completa: GET /api/v1/personajes/{identificador}. */
    fun ficha(contexto: Context, id: String): DetallePersonaje =
        DetallePersonaje.interpretar(get(urlFicha(contexto, id)))

    /** Una página real de la API, con `page`/`size`, `casa` y un filtro de texto. */
    private fun paginaCon(
        contexto: Context,
        pagina: Int,
        casa: String?,
        busqueda: Pair<String, String>?
    ): PaginaPersonajes {
        val partes = ArrayList<String>()
        partes += "page=$pagina"
        partes += "size=$TAMANO_PAGINA"
        casa?.let { partes += "casa=${Uri.encode(it)}" }
        busqueda?.let { partes += "${it.first}=${Uri.encode(it.second)}" }

        val raiz = JSONObject(
            get(urlPersonajes(contexto) + "?" + partes.joinToString("&")).trim()
        )
        val items = leerArray(raiz.optJSONArray("items") ?: JSONArray())

        return PaginaPersonajes(
            items = items,
            pagina = raiz.optInt("page", pagina),
            total = raiz.optInt("total", items.size),
            totalPaginas = raiz.optInt("total_pages", 1).coerceAtLeast(1)
        )
    }

    /** POST `multipart/form-data` con un solo campo de archivo. */
    private fun postArchivo(
        url: String,
        campo: String,
        nombre: String,
        mime: String,
        datos: ByteArray,
        tiempoLecturaMs: Int = 30_000
    ): String {
        val marca = "----anuariomagico" + System.nanoTime()
        val cuerpo = java.io.ByteArrayOutputStream(datos.size + 512)
        val cabecera = (
            "--$marca\r\n" +
                "Content-Disposition: form-data; name=\"$campo\"; filename=\"$nombre\"\r\n" +
                "Content-Type: $mime\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        cuerpo.write(cabecera)
        cuerpo.write(datos)
        cuerpo.write("\r\n--$marca--\r\n".toByteArray(Charsets.UTF_8))
        val enviar = cuerpo.toByteArray()

        val conexion = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$marca")
            setFixedLengthStreamingMode(enviar.size)
            connectTimeout = TIEMPO_LIMITE_MS
            readTimeout = tiempoLecturaMs
            useCaches = false
        }

        try {
            conexion.outputStream.use { it.write(enviar) }
            val codigo = conexion.responseCode
            val flujo = if (codigo in 200..299) conexion.inputStream else conexion.errorStream
            val respuesta = flujo?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (codigo !in 200..299) throw ErrorHttp(codigo, mensajeError(codigo, respuesta))
            return respuesta
        } finally {
            conexion.disconnect()
        }
    }

    private fun borrar(url: String) {
        val conexion = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            setRequestProperty("Accept", "application/json")
            connectTimeout = TIEMPO_LIMITE_MS
            readTimeout = TIEMPO_LIMITE_MS
            useCaches = false
        }

        try {
            val codigo = conexion.responseCode
            if (codigo !in 200..299) {
                val cuerpo = conexion.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw ErrorHttp(codigo, mensajeError(codigo, cuerpo))
            }
        } finally {
            conexion.disconnect()
        }
    }

    private fun get(url: String, codigosAceptados: Set<Int> = emptySet()): String {
        val conexion = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            connectTimeout = TIEMPO_LIMITE_MS
            readTimeout = TIEMPO_LIMITE_MS
            useCaches = false
        }

        try {
            val codigo = conexion.responseCode
            val flujo = if (codigo in 200..299) conexion.inputStream else conexion.errorStream
            val cuerpo = flujo?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (codigo !in 200..299 && codigo !in codigosAceptados) {
                throw ErrorHttp(codigo, mensajeError(codigo, cuerpo))
            }
            return cuerpo
        } finally {
            conexion.disconnect()
        }
    }

    /** La API responde {status, error, message, request_id}; se muestra el mensaje. */
    private fun mensajeError(codigo: Int, cuerpo: String): String {
        val detalle = runCatching { JSONObject(cuerpo).optString("message") }.getOrNull()
        return if (detalle.isNullOrBlank()) "HTTP $codigo" else "HTTP $codigo · $detalle"
    }

    private fun leerArray(array: JSONArray): List<Personaje> {
        val salida = ArrayList<Personaje>(array.length())
        for (i in 0 until array.length()) {
            val objeto = array.optJSONObject(i) ?: continue
            salida += Personaje(
                id = texto(objeto, "id", "uuid", "personaje_id") ?: "",
                nombre = texto(objeto, "nombre", "name", "alias") ?: "Sin nombre",
                casa = texto(objeto, "casa", "house", "categoria"),
                rol = texto(objeto, "rol", "role", "ocupacion"),
                imagen = texto(objeto, "imagen", "foto", "imagen_url", "image", "retrato", "avatar"),
                nacimiento = texto(objeto, "nacimiento", "birth", "fecha_nacimiento")
            )
        }
        return salida
    }

    private fun texto(objeto: JSONObject, vararg claves: String): String? {
        for (clave in claves) {
            if (objeto.isNull(clave)) continue
            when (val valor = objeto.opt(clave)) {
                is String -> if (valor.isNotBlank()) return valor
                is Number -> return valor.toString()
                is Boolean -> return valor.toString()
                is JSONObject -> for (interna in listOf("nombre", "name", "url", "valor")) {
                    val anidado = valor.optString(interna, "")
                    if (anidado.isNotBlank()) return anidado
                }
            }
        }
        return null
    }
}
