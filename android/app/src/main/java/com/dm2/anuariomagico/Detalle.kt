package com.dm2.anuariomagico

import org.json.JSONArray
import org.json.JSONObject

/** Imagen de perfil o de galería de la ficha. */
data class ImagenMedia(
    val id: String?,
    val mime: String,
    val bytes: Long,
    val tipo: String?,
    val url: String?
) {
    companion object {
        /** Respuesta de subir el retrato o una imagen de galería. */
        fun interpretar(cuerpo: String): ImagenMedia {
            val raiz = JSONObject(cuerpo.trim())
            return ImagenMedia(
                id = raiz.optString("id", "").ifBlank { null },
                mime = raiz.optString("mime", "imagen"),
                bytes = raiz.optLong("bytes", 0L),
                tipo = raiz.optString("tipo", "").ifBlank { null },
                url = raiz.optString("url", "").ifBlank { null }
            )
        }
    }
}

/** Vídeo de la galería, con su duración real. */
data class VideoMedia(
    val id: String?,
    val mime: String,
    val bytes: Long,
    val duracionSegundos: Double,
    val url: String?
) {
    companion object {
        /** Respuesta de subir un vídeo a la ficha. */
        fun interpretar(cuerpo: String): VideoMedia {
            val raiz = JSONObject(cuerpo.trim())
            return VideoMedia(
                id = raiz.optString("id", "").ifBlank { null },
                mime = raiz.optString("mime", "vídeo"),
                bytes = raiz.optLong("bytes", 0L),
                duracionSegundos = raiz.optDouble("duracion_segundos", 0.0),
                url = raiz.optString("url", "").ifBlank { null }
            )
        }
    }
}

/** Lugar guardado en la API (`ubicacion_muggle`). */
data class UbicacionMedia(
    val nombre: String,
    val latitud: Double,
    val longitud: Double
)

/**
 * Ficha completa que devuelve GET /api/v1/personajes/{identificador}. Los campos
 * se leen de forma tolerante: si faltan o llegan nulos quedan a null o vacíos, y
 * las fechas y nacionalidades provisionales se usan si falta el dato real.
 */
data class DetallePersonaje(
    val id: String?,
    val nombre: String?,
    val casa: String?,
    val rol: String?,
    val especie: String?,
    val genero: String?,
    val nacimiento: String?,
    val nacimientoProvisional: String?,
    val nacionalidad: List<String>,
    val nacionalidadProvisional: String?,
    val alias: List<String>,
    val descripcion: String?,
    val imagen: String?,
    val imagenes: List<ImagenMedia>,
    val videos: List<VideoMedia>,
    val ubicacion: UbicacionMedia?
) {
    companion object {

        fun interpretar(cuerpo: String): DetallePersonaje {
            val raiz = JSONObject(cuerpo.trim())
            val multimedia = raiz.optJSONObject("multimedia")
            val imagenes = imagenes(multimedia?.optJSONArray("imagenes"))
            // El retrato subido a la API manda sobre la imagen externa del listado.
            val retrato = imagenes.firstOrNull { it.tipo == "perfil" && it.url != null }?.url
            return DetallePersonaje(
                id = texto(raiz, "id", "uuid", "personaje_id"),
                nombre = texto(raiz, "nombre", "name"),
                casa = texto(raiz, "casa", "house"),
                rol = texto(raiz, "rol", "role", "ocupacion"),
                especie = texto(raiz, "especie", "species", "raza"),
                genero = texto(raiz, "genero", "gender", "sexo"),
                nacimiento = texto(raiz, "nacimiento", "fecha_nacimiento", "birth"),
                nacimientoProvisional = texto(raiz, "nacimiento_provisional"),
                nacionalidad = lista(raiz.opt("nacionalidad")),
                nacionalidadProvisional = texto(raiz, "nacionalidad_provisional"),
                alias = lista(raiz.opt("alias")),
                descripcion = texto(raiz, "descripcion", "description", "biografia"),
                imagen = retrato ?: texto(raiz, "imagen_url", "imagen", "foto", "image"),
                imagenes = imagenes,
                videos = videos(multimedia?.optJSONArray("videos")),
                ubicacion = ubicacion(raiz.optJSONObject("ubicacion_muggle"))
            )
        }

        private fun imagenes(array: JSONArray?): List<ImagenMedia> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { indice ->
                val objeto = array.optJSONObject(indice) ?: return@mapNotNull null
                ImagenMedia(
                    id = texto(objeto, "id"),
                    mime = texto(objeto, "mime") ?: "imagen",
                    bytes = objeto.optLong("bytes", 0L),
                    tipo = texto(objeto, "tipo"),
                    url = texto(objeto, "url")
                )
            }
        }

        private fun videos(array: JSONArray?): List<VideoMedia> {
            if (array == null) return emptyList()
            return (0 until array.length()).mapNotNull { indice ->
                val objeto = array.optJSONObject(indice) ?: return@mapNotNull null
                VideoMedia(
                    id = texto(objeto, "id"),
                    mime = texto(objeto, "mime") ?: "vídeo",
                    bytes = objeto.optLong("bytes", 0L),
                    duracionSegundos = objeto.optDouble("duracion_segundos", 0.0),
                    url = texto(objeto, "url")
                )
            }
        }

        private fun ubicacion(objeto: JSONObject?): UbicacionMedia? {
            if (objeto == null) return null
            val latitud = texto(objeto, "latitud")?.toDoubleOrNull() ?: return null
            val longitud = texto(objeto, "longitud")?.toDoubleOrNull() ?: return null
            return UbicacionMedia(
                nombre = texto(objeto, "nombre_lugar", "nombre") ?: "",
                latitud = latitud,
                longitud = longitud
            )
        }

        private fun texto(objeto: JSONObject, vararg claves: String): String? {
            for (clave in claves) {
                if (objeto.isNull(clave)) continue
                when (val valor = objeto.opt(clave)) {
                    is String -> if (valor.isNotBlank()) return valor.trim()
                    is Number -> return valor.toString()
                    is Boolean -> return if (valor) "Sí" else "No"
                    is JSONObject -> texto(valor, "nombre", "name", "valor", "url")?.let { return it }
                }
            }
            return null
        }

        private fun lista(valor: Any?): List<String> = when (valor) {
            is JSONArray -> (0 until valor.length()).mapNotNull { indice ->
                when (val elemento = valor.opt(indice)) {
                    is String -> elemento.takeIf { it.isNotBlank() }?.trim()
                    is JSONObject -> texto(elemento, "nombre", "name", "valor")
                    else -> null
                }
            }
            is String -> if (valor.isBlank()) emptyList() else listOf(valor.trim())
            else -> emptyList()
        }
    }
}