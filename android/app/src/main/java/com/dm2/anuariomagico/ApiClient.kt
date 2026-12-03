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

    /** La API admite hasta 100 fichas por página; con 50 se pagina más fino. */
    const val TAMANO_PAGINA = 50

    /** Tope de seguridad de la búsqueda: 10 páginas por cada filtro. */
    private const val MAXIMO_PAGINAS = 10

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

    fun salud(contexto: Context): Salud =
        Salud.interpretar(get(urlSalud(contexto), codigosAceptados = ACEPTA_PARCIAL))

    /**
     * Página del listado. Si [consulta] no está vacía, la API no combina nombre
     * y alias en una sola petición: se piden las dos búsquedas paginadas y se
     * unen las coincidencias sin repetir. Si no, devuelve solo la página pedida.
     */
    fun paginaListado(
        contexto: Context,
        consulta: String,
        casa: String?,
        pagina: Int
    ): PaginaPersonajes {
        if (consulta.isBlank()) return paginaCon(contexto, pagina, casa, null)

        val unidos = LinkedHashMap<String, Personaje>()
        CAMPOS_BUSQUEDA.forEach { campo ->
            var actual = 1
            while (actual <= MAXIMO_PAGINAS) {
                val datos = paginaCon(contexto, actual, casa, campo to consulta.trim())
                datos.items.forEach { unidos[it.id] = it }
                if (actual >= datos.totalPaginas) break
                actual++
            }
        }

        val ordenados = unidos.values.sortedBy { Texto.normalizar(it.nombre) }
        return PaginaPersonajes(ordenados, 1, ordenados.size, 1)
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
