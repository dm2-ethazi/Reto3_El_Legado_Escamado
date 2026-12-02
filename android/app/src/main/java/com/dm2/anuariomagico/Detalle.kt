package com.dm2.anuariomagico

import org.json.JSONArray
import org.json.JSONObject

/**
 * Ficha completa que devuelve GET /api/v1/personajes/{identificador}. Los campos
 * se leen de forma tolerante: si faltan o llegan nulos quedan a null o vacíos.
 */
data class DetallePersonaje(
    val id: String?,
    val nombre: String?,
    val casa: String?,
    val rol: String?,
    val especie: String?,
    val genero: String?,
    val nacimiento: String?,
    val nacionalidad: List<String>,
    val alias: List<String>,
    val descripcion: String?,
    val imagen: String?
) {
    companion object {

        fun interpretar(cuerpo: String): DetallePersonaje {
            val raiz = JSONObject(cuerpo.trim())
            return DetallePersonaje(
                id = texto(raiz, "id", "uuid", "personaje_id"),
                nombre = texto(raiz, "nombre", "name"),
                casa = texto(raiz, "casa", "house"),
                rol = texto(raiz, "rol", "role", "ocupacion"),
                especie = texto(raiz, "especie", "species", "raza"),
                genero = texto(raiz, "genero", "gender", "sexo"),
                nacimiento = texto(raiz, "nacimiento", "fecha_nacimiento", "birth"),
                nacionalidad = lista(raiz.opt("nacionalidad")),
                alias = lista(raiz.opt("alias")),
                descripcion = texto(raiz, "descripcion", "description", "biografia"),
                imagen = texto(raiz, "imagen_url", "imagen", "foto", "image")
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