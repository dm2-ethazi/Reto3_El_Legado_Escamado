package com.dm2.anuariomagico

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.result.contract.ActivityResultContracts
import kotlin.math.roundToInt

/**
 * Añadir contenido al alumno con tres modos: imagen, vídeo o ubicación.
 * Imagen y vídeo vuelven a la ficha; la ubicación todavía no se envía a la API.
 */
class AgregarActivity : BaseScreen() {

    companion object {
        private const val EXTRA_MODO = "agregar_modo"
        private const val EXTRA_ID = "agregar_id"
        private const val MODO_IMAGEN = "imagen"
        private const val MODO_VIDEO = "video"
        private const val MODO_UBICACION = "ubicacion"

        /** El enunciado pide vídeos de un minuto como mucho. */
        private const val MAX_VIDEO = 60.0

        /** Punto de partida del mapa mientras no se toque. */
        private const val LAT_INICIAL = 40.4168
        private const val LNG_INICIAL = -3.7038

        fun paraImagen(contexto: Context, id: String): Intent = base(contexto, MODO_IMAGEN, id)
        fun paraVideo(contexto: Context, id: String): Intent = base(contexto, MODO_VIDEO, id)
        fun paraUbicacion(contexto: Context): Intent = base(contexto, MODO_UBICACION, null)

        private fun base(contexto: Context, modo: String, id: String?): Intent =
            Intent(contexto, AgregarActivity::class.java)
                .putExtra(EXTRA_MODO, modo)
                .putExtra(EXTRA_ID, id)
    }

    private var uriImagen: Uri? = null
    private var uriVideo: Uri? = null
    private var duracionVideo = 0.0
    private var latitud: Double? = null
    private var longitud: Double? = null
    private var mapaWeb: WebView? = null

    /** Imagen elegida: se ve en la zona de selección. */
    private val elegirImagen =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) return@registerForActivityResult
            uriImagen = uri
            val vista = findViewById<ImageView>(R.id.vistaImagen)
            vista.visibility = View.VISIBLE
            ImageCache.cargarLocal(this, uri, vista)
            findViewById<View>(R.id.iconoImagen).visibility = View.GONE
            findViewById<View>(R.id.textoImagen).visibility = View.GONE
            findViewById<View>(R.id.textoImagenPista).visibility = View.GONE
        }

    /** Vídeo elegido: se muestra con su duración y su tamaño. */
    private val elegirVideo =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) mostrarVideo(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.getStringExtra(EXTRA_MODO)) {
            MODO_VIDEO -> montarVideo()
            MODO_UBICACION -> montarUbicacion()
            else -> montarImagen()
        }
    }

    // ---------------------------------------------------------------- imagen

    private fun montarImagen() {
        setContentView(R.layout.activity_agregar_imagen)
        setupScreen()
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.agregar_imagen_title)

        findViewById<View>(R.id.elegirGaleria).setOnClickListener {
            elegirImagen.launch("image/*")
        }
        // La captura con la cámara sigue sin hacerse.
        findViewById<View>(R.id.hacerFoto).setOnClickListener {
            Toast.makeText(this, R.string.ficha_photo_soon, Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.guardarImagen).setOnClickListener {
            val uri = uriImagen
            if (uri == null) {
                Toast.makeText(this, R.string.agregar_no_image, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            subirImagen(uri)
        }
    }

    /** POST a la galería de la ficha; al ir bien se vuelve a la galería. */
    private fun subirImagen(uri: Uri) {
        val id = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        if (id.isBlank()) {
            Toast.makeText(this, R.string.subida_error, Toast.LENGTH_LONG).show()
            return
        }

        val boton = findViewById<TextView>(R.id.guardarImagen)
        boton.isEnabled = false
        boton.setText(R.string.subida_en_curso)
        mostrarSubiendo()

        Thread {
            val resultado = runCatching { ApiClient.subirImagen(this, id, uri, perfil = false) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                ocultarSubiendo()
                boton.isEnabled = true
                boton.setText(R.string.agregar_save_image)
                resultado.onSuccess {
                    Toast.makeText(this, R.string.agregar_imagen_guardada, Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }.onFailure { fallo ->
                    Toast.makeText(
                        this,
                        fallo.message ?: getString(R.string.subida_error),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    // ----------------------------------------------------------------- vídeo

    private fun montarVideo() {
        setContentView(R.layout.activity_agregar_video)
        setupScreen()
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.agregar_video_title)

        findViewById<View>(R.id.elegirVideo).setOnClickListener {
            elegirVideo.launch("video/*")
        }
        findViewById<View>(R.id.guardarVideo).setOnClickListener {
            val uri = uriVideo
            if (uri == null) {
                Toast.makeText(this, R.string.agregar_no_video, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (duracionVideo > MAX_VIDEO) {
                Toast.makeText(this, R.string.agregar_video_largo, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            MediosLocales.videos += uri
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun mostrarVideo(uri: Uri) {
        uriVideo = uri
        duracionVideo = duracion(uri)

        findViewById<View>(R.id.videoVacio).visibility = View.GONE

        val reproductor = findViewById<VideoView>(R.id.videoElegido)
        val play = findViewById<ImageView>(R.id.playVideo)
        reproductor.visibility = View.VISIBLE
        reproductor.setVideoURI(uri)
        reproductor.setOnPreparedListener {
            it.isLooping = false
            reproductor.seekTo(1)
        }
        reproductor.setOnCompletionListener { play.visibility = View.VISIBLE }
        play.visibility = View.VISIBLE
        play.setOnClickListener {
            play.visibility = View.GONE
            reproductor.start()
        }

        findViewById<View>(R.id.datosVideo).visibility = View.VISIBLE
        findViewById<TextView>(R.id.nombreVideo).apply {
            visibility = View.VISIBLE
            text = getString(R.string.agregar_video_selected, nombre(uri))
        }
        findViewById<TextView>(R.id.videoDuracion).text = duracionTexto(duracionVideo)
        findViewById<TextView>(R.id.videoTamano).text = tamano(bytes(uri))

        val valido = duracionVideo in 0.5..MAX_VIDEO
        findViewById<TextView>(R.id.videoValidez).apply {
            text = getString(if (valido) R.string.agregar_valid else R.string.agregar_too_long)
            setBackgroundResource(if (valido) R.drawable.bg_pill_ok else R.drawable.bg_pill_bad)
            setTextColor(getColor(if (valido) R.color.magic_success else R.color.magic_error))
        }
    }

    /** Segundos que dura el vídeo elegido. */
    private fun duracion(uri: Uri): Double {
        val lector = MediaMetadataRetriever()
        return try {
            lector.setDataSource(this, uri)
            val ms = lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            (ms?.toDoubleOrNull() ?: 0.0) / 1000.0
        } catch (fallo: Exception) {
            0.0
        } finally {
            lector.release()
        }
    }

    /** Nombre del archivo que muestra el selector. */
    private fun nombre(uri: Uri): String {
        val columnas = arrayOf(OpenableColumns.DISPLAY_NAME)
        contentResolver.query(uri, columnas, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val indice = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (indice >= 0) return cursor.getString(indice)
            }
        }
        return uri.lastPathSegment ?: getString(R.string.agregar_select_video)
    }

    /** Tamaño del archivo en bytes, si el proveedor lo dice. */
    private fun bytes(uri: Uri): Long {
        val columnas = arrayOf(OpenableColumns.SIZE)
        contentResolver.query(uri, columnas, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val indice = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (indice >= 0 && !cursor.isNull(indice)) return cursor.getLong(indice)
            }
        }
        return 0L
    }

    private fun tamano(cantidad: Long): String = when {
        cantidad >= 1_000_000 -> "%.1f MB".format(cantidad / 1_000_000.0)
        cantidad >= 1_000 -> "%.0f KB".format(cantidad / 1_000.0)
        cantidad > 0 -> "$cantidad B"
        else -> getString(R.string.conexion_no_value)
    }

    private fun duracionTexto(segundos: Double): String {
        if (segundos <= 0.0) return getString(R.string.conexion_no_value)
        val total = segundos.roundToInt()
        return "%d:%02d".format(total / 60, total % 60)
    }

    // -------------------------------------------------------------- ubicación

    private fun montarUbicacion() {
        setContentView(R.layout.activity_agregar_ubicacion)
        setupScreen()
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.agregar_ubicacion_title)

        val mapa = findViewById<WebView>(R.id.mapaLugar)
        mapaWeb = mapa
        mapa.setBackgroundColor(getColor(R.color.magic_parchment))
        mapa.settings.javaScriptEnabled = true
        mapa.settings.domStorageEnabled = true
        mapa.addJavascriptInterface(Puente(), "Android")
        mapa.loadDataWithBaseURL("https://tile.openstreetmap.org", htmlMapa(), "text/html", "UTF-8", null)

        findViewById<View>(R.id.centrarMapa).setOnClickListener {
            Toast.makeText(this, R.string.agregar_place_here, Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.guardarUbicacion).setOnClickListener {
            val nombreLugar = findViewById<EditText>(R.id.nombreLugar).text.toString().trim()
            if (nombreLugar.isEmpty()) {
                Toast.makeText(this, R.string.agregar_place_no_name, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (latitud == null || longitud == null) {
                Toast.makeText(this, R.string.agregar_place_no_point, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            MediosLocales.lugares += Lugar(nombreLugar, latitud!!, longitud!!)
            Toast.makeText(
                this,
                getString(R.string.agregar_place_saved, nombreLugar),
                Toast.LENGTH_SHORT
            ).show()
            setResult(RESULT_OK)
            finish()
        }
    }

    /** Recibe el punto que el usuario toca en el mapa. */
    private inner class Puente {
        @JavascriptInterface
        fun punto(lat: String, lng: String) {
            runOnUiThread {
                val la = lat.toDoubleOrNull() ?: return@runOnUiThread
                val lo = lng.toDoubleOrNull() ?: return@runOnUiThread
                latitud = la
                longitud = lo
                findViewById<TextView>(R.id.latitudLugar).text = "%.6f".format(la)
                findViewById<TextView>(R.id.longitudLugar).text = "%.6f".format(lo)
            }
        }
    }

    /** Mapa de OpenStreetMap con Leaflet: sin clave de API, se mueve y se toca. */
    private fun htmlMapa(): String = """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
          <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
          <style>html,body,#mapa{height:100%;margin:0;background:#F7EFE4}
          .leaflet-control-attribution{display:none}</style>
          <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
        </head>
        <body>
          <div id="mapa"></div>
          <script>
            var centro = [$LAT_INICIAL, $LNG_INICIAL];
            var mapa = L.map('mapa', {zoomControl: false, attributionControl: false})
                        .setView(centro, 13);
            L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 19}).addTo(mapa);
            var marca = null;
            mapa.on('click', function (evento) {
              if (marca) { marca.setLatLng(evento.latlng); }
              else { marca = L.marker(evento.latlng).addTo(mapa); }
              Android.punto(evento.latlng.lat.toFixed(6), evento.latlng.lng.toFixed(6));
            });
          </script>
        </body>
        </html>
    """.trimIndent()

    override fun onDestroy() {
        mapaWeb?.let {
            it.removeJavascriptInterface("Android")
            it.destroy()
        }
        mapaWeb = null
        super.onDestroy()
    }
}
