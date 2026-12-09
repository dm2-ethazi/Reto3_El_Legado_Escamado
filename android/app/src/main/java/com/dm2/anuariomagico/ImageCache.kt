package com.dm2.anuariomagico

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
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

    /** Imagen elegida del dispositivo: se lee de su Uri con la misma caché. */
    fun cargarLocal(contexto: Context, uri: Uri, destino: ImageView) {
        val clave = uri.toString()
        cache.get(clave)?.let {
            destino.tag = clave
            destino.setImageBitmap(it)
            return
        }

        destino.tag = clave
        destino.setImageDrawable(null)

        hilo.execute {
            val mapa = runCatching {
                contexto.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@execute

            cache.put(clave, mapa)
            principal.post {
                if (destino.tag == clave) destino.setImageBitmap(mapa)
            }
        }
    }

    /** Vídeo elegido del dispositivo: se pinta su primer fotograma. */
    fun cargarVideo(contexto: Context, uri: Uri, destino: ImageView) {
        val clave = "video:$uri"
        cache.get(clave)?.let {
            destino.tag = clave
            destino.setImageBitmap(it)
            return
        }

        destino.tag = clave
        destino.setImageDrawable(null)

        hilo.execute {
            val mapa = runCatching {
                val lector = MediaMetadataRetriever()
                try {
                    lector.setDataSource(contexto, uri)
                    lector.getFrameAtTime(0)
                } finally {
                    lector.release()
                }
            }.getOrNull() ?: return@execute

            cache.put(clave, mapa)
            principal.post {
                if (destino.tag == clave) destino.setImageBitmap(mapa)
            }
        }
    }
}
