package com.dm2.anuariomagico

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reproductor a pantalla completa con controles. El vídeo va en su propia
 * actividad: dentro de un diálogo el `SurfaceView` de [VideoView] queda detrás
 * de la ventana y se ve negro.
 *
 * Los vídeos de la API se descargan antes al caché de la app y se reproducen
 * desde el archivo local. El servidor no atiende peticiones `Range`: entrega
 * siempre el archivo completo con un 200, y el reproductor del sistema falla
 * al pedir solo un tramo.
 */
class ReproductorActivity : Activity() {

    companion object {
        private const val EXTRA_URI = "video_uri"
        private const val TIEMPO_CONEXION_MS = 10_000
        private const val TIEMPO_LECTURA_MS = 60_000
        private const val TROZO = 64 * 1024
        private const val ESTADO_POSICION = "video_posicion"
        private const val ESTADO_REPRODUCIENDO = "video_reproduciendo"

        fun intent(contexto: Context, uri: Uri): Intent =
            Intent(contexto, ReproductorActivity::class.java)
                .putExtra(EXTRA_URI, uri.toString())
    }

    private lateinit var video: VideoView
    private lateinit var cargando: TextView
    private var posicion = 0
    private var reproduciendo = false
    private var preparado = false

    /** Corta la descarga al cerrar la pantalla. */
    @Volatile
    private var cancelado = false
    private var descarga: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Que la pantalla no se atenúe mientras se ve el vídeo.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ocultarBarraNavegacion(this)
        setContentView(R.layout.activity_reproductor)
        // Tras girar la pantalla se retoma el vídeo donde estaba.
        savedInstanceState?.let {
            posicion = it.getInt(ESTADO_POSICION, 0)
            reproduciendo = it.getBoolean(ESTADO_REPRODUCIENDO, false)
        }
        video = findViewById(R.id.reproductor)
        cargando = findViewById(R.id.cargando)
        findViewById<android.view.View>(R.id.btnSalir).setOnClickListener { finish() }

        val uri = intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) }
        if (uri == null) {
            finish()
            return
        }

        if (uri.scheme == "http" || uri.scheme == "https") {
            descargar(uri.toString())
        } else {
            reproducir(uri)
        }
    }

    /** Baja el vídeo al caché (si no está ya) y lo reproduce desde el archivo. */
    private fun descargar(url: String) {
        val carpeta = File(cacheDir, "videos").apply { mkdirs() }
        val archivo = File(carpeta, "video_" + Integer.toHexString(url.hashCode()) + ".mp4")

        if (archivo.isFile && archivo.length() > 0) {
            reproducir(Uri.fromFile(archivo))
            return
        }

        cargando.visibility = View.VISIBLE
        descarga = Thread {
            val parcial = File(carpeta, archivo.name + ".tmp")
            val resultado = runCatching {
                val conexion = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = TIEMPO_CONEXION_MS
                    readTimeout = TIEMPO_LECTURA_MS
                    instanceFollowRedirects = true
                    useCaches = false
                }
                try {
                    val codigo = conexion.responseCode
                    if (codigo !in 200..299) throw ErrorHttp(codigo, "HTTP $codigo")
                    conexion.inputStream.use { entrada ->
                        parcial.outputStream().use { salida ->
                            val buffer = ByteArray(TROZO)
                            while (!cancelado) {
                                val leidos = entrada.read(buffer)
                                if (leidos < 0) break
                                salida.write(buffer, 0, leidos)
                            }
                            if (cancelado) throw IllegalStateException("cancelado")
                        }
                    }
                } finally {
                    conexion.disconnect()
                }
                if (parcial.length() == 0L) throw IllegalStateException("vacío")
                if (archivo.exists()) archivo.delete()
                if (!parcial.renameTo(archivo)) throw IllegalStateException("no se pudo guardar")
            }
            parcial.delete()

            runOnUiThread {
                if (isFinishing || isDestroyed || cancelado) return@runOnUiThread
                resultado.onSuccess {
                    reproducir(Uri.fromFile(archivo))
                }.onFailure {
                    Toast.makeText(this, R.string.multimedia_video_error, Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        }.apply { start() }
    }

    private fun reproducir(uri: Uri) {
        val controles = MediaController(this).apply { setAnchorView(video) }
        video.setMediaController(controles)
        video.setVideoURI(uri)
        video.setOnPreparedListener {
            preparado = true
            cargando.visibility = View.GONE
            if (posicion > 0) it.seekTo(posicion)
            if (reproduciendo) it.start()
        }
        video.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, R.string.multimedia_video_error, Toast.LENGTH_SHORT).show()
            finish()
            true
        }
    }

    override fun onPause() {
        super.onPause()
        if (preparado) {
            posicion = video.currentPosition
            reproduciendo = video.isPlaying
            video.pause()
        }
    }

    override fun onResume() {
        super.onResume()
        if (preparado && posicion > 0) {
            video.seekTo(posicion)
            if (reproduciendo) video.start()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) ocultarBarraNavegacion(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(ESTADO_POSICION, posicion)
        outState.putBoolean(ESTADO_REPRODUCIENDO, reproduciendo)
    }

    override fun onDestroy() {
        cancelado = true
        descarga?.interrupt()
        if (preparado) video.stopPlayback()
        super.onDestroy()
    }
}
