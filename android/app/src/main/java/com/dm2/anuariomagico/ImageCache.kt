package com.dm2.anuariomagico

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Carga de retratos remotos con caché en memoria; sin dependencias extra. */
object ImageCache {

    private val cache = LruCache<String, Bitmap>(24)
    private val hilo = Executors.newFixedThreadPool(3)
    private val principal = Handler(Looper.getMainLooper())

    fun cargar(url: String?, destino: ImageView) {
        if (url.isNullOrBlank()) {
            destino.tag = null
            destino.setImageDrawable(null)
            return
        }

        cache.get(url)?.let {
            destino.tag = url
            destino.setImageBitmap(it)
            return
        }

        destino.tag = url
        destino.setImageDrawable(null)

        hilo.execute {
            val mapa = runCatching {
                val conexion = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                }
                conexion.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@execute

            cache.put(url, mapa)
            principal.post {
                if (destino.tag == url) destino.setImageBitmap(mapa)
            }
        }
    }
}
