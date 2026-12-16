package com.dm2.anuariomagico

import android.net.Uri

/**
 * Medios que todavía no van a la API: los vídeos (R3-25). Viven en memoria
 * mientras la app está abierta, así que no sobreviven al cierre. Las imágenes y
 * la ubicación sí van al servidor y se leen del detalle del personaje.
 */
object MediosLocales {
    val videos = ArrayList<Uri>()
}
