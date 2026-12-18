package com.dm2.anuariomagico

/**
 * Resumen de personaje que devuelve GET /api/v1/personajes.
 * Solo se guardan los campos que usa el listado; el resto de la ficha llegará
 * con GET /api/v1/personajes/{id}.
 */
data class Personaje(
    val id: String,
    val nombre: String,
    val casa: String?,
    val rol: String?,
    val imagen: String?,
    val nacimiento: String?
)
