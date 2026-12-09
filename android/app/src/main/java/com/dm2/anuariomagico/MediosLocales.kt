package com.dm2.anuariomagico

import android.net.Uri

/** Lugar guardado con su nombre y su punto en el mapa. */
data class Lugar(val nombre: String, val latitud: Double, val longitud: Double)

/**
 * Medios que todavía no van a la API: los vídeos (R3-25) y los lugares. Viven
 * en memoria mientras la app está abierta, así que no sobreviven al cierre.
 * Las imágenes sí se suben al servidor y se leen del detalle del personaje.
 */
object MediosLocales {
    val videos = ArrayList<Uri>()
    val lugares = ArrayList<Lugar>()
}
