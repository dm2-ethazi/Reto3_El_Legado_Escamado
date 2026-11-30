package com.dm2.anuariomagico

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cliente HTTP del listado. No conoce nada de la UI: devuelve la lista tal cual
 * la entrega la API, para que la pantalla pinte exactamente los que lleguen.
 */
object PersonajesApi {

    /** FastAPI del equipo; en el emulador 10.0.2.2 es el equipo anfitrión. */
    const val BASE_URL = "http://10.0.2.2:8000"

    private const val RUTA = "/api/v1/personajes"

    /** URL completa del listado, para mostrarla en la pantalla de conexión. */
    val URL_LISTADO: String get() = "$BASE_URL$RUTA"

    /** Llamada bloqueante: se ejecuta fuera del hilo principal. */
    fun listado(pagina: Int = 1, tamano: Int = 100): List<Personaje> {
        val url = URL("$BASE_URL$RUTA?page=$pagina&page_size=$tamano")
        val conexion = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            connectTimeout = 8_000
            readTimeout = 8_000
        }

        try {
            val codigo = conexion.responseCode
            if (codigo !in 200..299) {
                throw IOException("HTTP $codigo en $RUTA")
            }
            val cuerpo = conexion.inputStream.bufferedReader().use { it.readText() }
            return interpretar(cuerpo)
        } finally {
            conexion.disconnect()
        }
    }

    /**
     * Acepta array directo o un sobre con items/resultados/data (también anidado),
     * para no romper si el backend pagina con otra clave.
     */
    fun interpretar(cuerpo: String): List<Personaje> {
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
