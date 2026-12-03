package com.dm2.anuariomagico

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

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

    /** La API admite hasta 100 fichas por página; con menos hay que pedir muchas más. */
    private const val TAMANO_PAGINA = 100

    /** Tope de seguridad por si la API devolviera un `total_pages` absurdo. */
    private const val MAXIMO_PAGINAS = 200

    /**
     * health responde 503 cuando uno de sus servicios dependientes está caído,
     * pero el cuerpo sigue describiendo el estado: se acepta para mostrarlo.
     */
    private val ACEPTA_PARCIAL = setOf(503)

    /** URL completa de health, para mostrarla en pantalla. */
    fun urlSalud(contexto: Context): String = Ajustes.apiUrl(contexto) + RUTA_SALUD

    /** URL completa del listado. */
    fun urlPersonajes(contexto: Context): String = Ajustes.apiUrl(contexto) + RUTA_PERSONAJES

    /** URL completa de la ficha de un personaje. */
    fun urlFicha(contexto: Context, id: String): String =
        urlPersonajes(contexto) + "/" + id

    fun salud(contexto: Context): Salud =
        Salud.interpretar(get(urlSalud(contexto), codigosAceptados = ACEPTA_PARCIAL))

    /**
     * Listado completo: recorre todas las páginas de la API y las une. La API
     * pagina con `page`/`size` y devuelve `total_pages`; antes se pedía
     * `page_size`, que la API ignora, así que solo llegaba la primera página.
     */
    fun listado(contexto: Context): List<Personaje> {
        val salida = ArrayList<Personaje>()
        var pagina = 1
        var paginas = 1

        while (pagina <= paginas && pagina <= MAXIMO_PAGINAS) {
            val cuerpo = get(urlPagina(contexto, pagina))
            val recibidos = interpretarPersonajes(cuerpo)
            if (recibidos.isEmpty()) break
            salida += recibidos
            paginas = paginasDe(cuerpo) ?: if (recibidos.size >= TAMANO_PAGINA) pagina + 1 else pagina
            pagina++
        }
        return salida
    }

    private fun urlPagina(contexto: Context, pagina: Int): String =
        "${urlPersonajes(contexto)}?page=$pagina&size=$TAMANO_PAGINA"

    /** `total_pages` del sobre de la API, o `null` si no viene. */
    private fun paginasDe(cuerpo: String): Int? {
        val raiz = runCatching { JSONObject(cuerpo.trim()) }.getOrNull() ?: return null
        val total = raiz.optInt("total_pages", -1)
        return if (total > 0) total else null
    }

    /** Ficha completa: GET /api/v1/personajes/{identificador}. */
    fun ficha(contexto: Context, id: String): DetallePersonaje =
        DetallePersonaje.interpretar(get(urlFicha(contexto, id)))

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
                throw IOException(mensajeError(codigo, cuerpo))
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

    /**
     * Acepta array directo o un sobre con items/resultados/data (también anidado),
     * para no romper si el backend pagina con otra clave.
     */
    fun interpretarPersonajes(cuerpo: String): List<Personaje> {
        val limpio = cuerpo.trim()
        if (limpio.isEmpty()) return emptyList()

        if (limpio.startsWith("[")) return leerArray(JSONArray(limpio))

        val raiz = JSONObject(limpio)
        for (clave in CLAVES) {
            when (val valor = raiz.opt(clave)) {
                is JSONArray -> return leerArray(valor)
                is JSONObject -> for (interna in CLAVES) {
                    val anidada = valor.opt(interna)
                    if (anidada is JSONArray) return leerArray(anidada)
                }
            }
        }
        return emptyList()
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

    private val CLAVES = listOf("items", "resultados", "results", "data", "personajes", "records", "content")
}
