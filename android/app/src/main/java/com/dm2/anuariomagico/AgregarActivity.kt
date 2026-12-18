package com.dm2.anuariomagico

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Añadir contenido al alumno con tres modos: imagen, vídeo o ubicación.
 * Imagen y vídeo vuelven a la ficha; la ubicación todavía no se envía a la API.
 */
class AgregarActivity : BaseScreen() {

    companion object {
        private const val EXTRA_MODO = "agregar_modo"
        private const val EXTRA_ID = "agregar_id"
        private const val EXTRA_NOMBRE = "agregar_nombre"
        private const val EXTRA_LAT = "agregar_lat"
        private const val EXTRA_LNG = "agregar_lng"
        private const val MODO_IMAGEN = "imagen"
        private const val MODO_VIDEO = "video"
        private const val MODO_UBICACION = "ubicacion"

        /** Claves para recuperar lo elegido tras girar la pantalla. */
        private const val ESTADO_URI_IMAGEN = "agregar_uri_imagen"
        private const val ESTADO_URI_FOTO = "agregar_uri_foto"
        private const val ESTADO_URI_VIDEO = "agregar_uri_video"
        private const val ESTADO_URI_GRABADO = "agregar_uri_grabado"
        private const val ESTADO_LAT = "agregar_lat_guardada"
        private const val ESTADO_LNG = "agregar_lng_guardada"

        /** El enunciado pide vídeos de un minuto como mucho. */
        private const val MAX_VIDEO = 60.0
        private const val MAX_VIDEO_BYTES = 50L * 1024 * 1024

        /** Punto de partida del mapa mientras no se toque. */
        private const val LAT_INICIAL = 40.4168
        private const val LNG_INICIAL = -3.7038

        fun paraImagen(contexto: Context, id: String): Intent = base(contexto, MODO_IMAGEN, id)
        fun paraVideo(contexto: Context, id: String): Intent = base(contexto, MODO_VIDEO, id)
        fun paraUbicacion(contexto: Context, id: String): Intent =
            base(contexto, MODO_UBICACION, id)

        /** Abre el formulario de lugar relleno para sustituir el que ya existe. */
        fun paraUbicacion(
            contexto: Context,
            id: String,
            nombre: String,
            latitud: Double,
            longitud: Double
        ): Intent = paraUbicacion(contexto, id)
            .putExtra(EXTRA_NOMBRE, nombre)
            .putExtra(EXTRA_LAT, latitud)
            .putExtra(EXTRA_LNG, longitud)

        private fun base(contexto: Context, modo: String, id: String?): Intent =
            Intent(contexto, AgregarActivity::class.java)
                .putExtra(EXTRA_MODO, modo)
                .putExtra(EXTRA_ID, id)
    }

    private var uriImagen: Uri? = null
    private var uriFoto: Uri? = null
    private var uriVideo: Uri? = null
    private var uriVideoGrabado: Uri? = null
    private var duracionVideo = 0.0
    private var bytesVideo = 0L
    private var mimeVideo: String? = null
    private var latitud: Double? = null
    private var longitud: Double? = null
    private var mapaWeb: WebView? = null
    private var campoLat: EditText? = null
    private var campoLng: EditText? = null
    private var alConcederUbicacion: (() -> Unit)? = null

    /** Imagen elegida: se ve en la zona de selección. */
    private val elegirImagen =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) pintarImagen(uri)
        }

    /** Foto hecha con la cámara del sistema para la galería. */
    private val tomarFoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { hecha ->
            val uri = uriFoto
            if (hecha && uri != null) pintarImagen(uri)
        }

    /** Permiso de cámara para la foto de galería. */
    private val permisoCamara =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
            if (concedido) abrirCamara()
            else Toast.makeText(this, R.string.camara_permiso_denegado, Toast.LENGTH_LONG).show()
        }

    /** Vídeo elegido: se muestra con su duración y su tamaño. */
    private val elegirVideo =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) mostrarVideo(uri)
        }

    /** Vídeo grabado con la cámara del sistema (límite de 60 s). */
    private val grabarVideo =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            if (resultado.resultCode == Activity.RESULT_OK) {
                val uri = uriVideoGrabado ?: resultado.data?.data
                if (uri != null) mostrarVideo(uri)
            }
        }

    /** Permisos de cámara y micrófono para grabar vídeo. */
    private val permisoVideo =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permisos ->
            val camara = permisos[Manifest.permission.CAMERA] == true ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            val micro = permisos[Manifest.permission.RECORD_AUDIO] == true ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (camara && micro) abrirGrabadora()
            else Toast.makeText(this, R.string.agregar_video_permiso, Toast.LENGTH_LONG).show()
        }

    /** Permiso de ubicación para centrar el mapa en la posición real. */
    private val permisoUbicacion =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permisos ->
            val fine = permisos[Manifest.permission.ACCESS_FINE_LOCATION] == true
            val coarse = permisos[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (fine || coarse || tienePermisoUbicacion()) {
                val accion = alConcederUbicacion
                alConcederUbicacion = null
                accion?.invoke()
            } else {
                alConcederUbicacion = null
                Toast.makeText(this, R.string.gps_permiso_denegado, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.getStringExtra(EXTRA_MODO)) {
            MODO_VIDEO -> montarVideo(savedInstanceState)
            MODO_UBICACION -> montarUbicacion(savedInstanceState)
            else -> montarImagen(savedInstanceState)
        }
    }

    // ---------------------------------------------------------------- imagen

    private fun montarImagen(savedInstanceState: Bundle? = null) {
        setContentView(R.layout.activity_agregar_imagen)
        setupScreen()
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.agregar_imagen_title)

        findViewById<View>(R.id.elegirGaleria).setOnClickListener {
            elegirImagen.launch("image/*")
        }
        findViewById<View>(R.id.hacerFoto).setOnClickListener { pedirCamara() }
        findViewById<View>(R.id.guardarImagen).setOnClickListener {
            val uri = uriImagen
            if (uri == null) {
                Toast.makeText(this, R.string.agregar_no_image, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            subirImagen(uri)
        }

        // Tras girar la pantalla vuelve la imagen elegida.
        savedInstanceState?.getString(ESTADO_URI_FOTO)?.let { uriFoto = Uri.parse(it) }
        savedInstanceState?.getString(ESTADO_URI_IMAGEN)?.let { pintarImagen(Uri.parse(it)) }
    }

    /** Pinta en la zona de selección la imagen elegida o hecha con la cámara. */
    private fun pintarImagen(uri: Uri) {
        uriImagen = uri
        val vista = findViewById<ImageView>(R.id.vistaImagen)
        vista.visibility = View.VISIBLE
        ImageCache.cargarLocal(this, uri, vista)
        findViewById<View>(R.id.iconoImagen).visibility = View.GONE
        findViewById<View>(R.id.textoImagen).visibility = View.GONE
        findViewById<View>(R.id.textoImagenPista).visibility = View.GONE
    }

    private fun pedirCamara() {
        val concedido = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (concedido) abrirCamara() else permisoCamara.launch(Manifest.permission.CAMERA)
    }

    private fun abrirCamara() {
        val destino = Archivos.nuevoDestino(this, "imagen", "jpg")
        if (destino == null) {
            Toast.makeText(this, R.string.camara_error, Toast.LENGTH_SHORT).show()
            return
        }
        uriFoto = destino
        runCatching { tomarFoto.launch(destino) }
            .onFailure { Toast.makeText(this, R.string.camara_error, Toast.LENGTH_SHORT).show() }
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

    private fun montarVideo(savedInstanceState: Bundle? = null) {
        setContentView(R.layout.activity_agregar_video)
        setupScreen()
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.agregar_video_title)

        findViewById<View>(R.id.elegirVideo).setOnClickListener {
            elegirVideo.launch("video/*")
        }
        findViewById<View>(R.id.grabarVideo).setOnClickListener {
            val camara = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            val micro = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (camara && micro) abrirGrabadora()
            else permisoVideo.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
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
            if (duracionVideo < 0.5) {
                Toast.makeText(this, R.string.agregar_video_corto, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (mimeVideo == null) {
                Toast.makeText(this, R.string.agregar_video_mime, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (bytesVideo > MAX_VIDEO_BYTES) {
                Toast.makeText(this, R.string.agregar_video_grande, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            subirVideo(uri)
        }

        // Tras girar la pantalla vuelve el vídeo elegido con su duración y tamaño.
        savedInstanceState?.getString(ESTADO_URI_GRABADO)?.let { uriVideoGrabado = Uri.parse(it) }
        savedInstanceState?.getString(ESTADO_URI_VIDEO)?.let { mostrarVideo(Uri.parse(it)) }
    }

    /** Abre la grabadora del sistema con un límite de 60 segundos. */
    private fun abrirGrabadora() {
        val destino = Archivos.nuevoDestino(this, "video", "mp4")
        if (destino == null) {
            Toast.makeText(this, R.string.camara_error, Toast.LENGTH_SHORT).show()
            return
        }
        uriVideoGrabado = destino
        val intento = Intent(MediaStore.ACTION_VIDEO_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, destino)
            putExtra(MediaStore.EXTRA_DURATION_LIMIT, MAX_VIDEO.toInt())
            putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        runCatching { grabarVideo.launch(intento) }
            .onFailure { Toast.makeText(this, R.string.camara_error, Toast.LENGTH_SHORT).show() }
    }

    /** POST del vídeo a la ficha; el botón queda bloqueado mientras sube. */
    private fun subirVideo(uri: Uri) {
        val id = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        if (id.isBlank()) {
            Toast.makeText(this, R.string.agregar_video_api_error, Toast.LENGTH_LONG).show()
            return
        }

        val boton = findViewById<TextView>(R.id.guardarVideo)
        boton.isEnabled = false
        boton.text = getString(R.string.agregar_video_saving)
        mostrarSubiendo()

        Thread {
            val resultado = runCatching { ApiClient.subirVideo(this, id, uri) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                ocultarSubiendo()
                boton.isEnabled = true
                boton.text = getString(R.string.agregar_save_video)
                resultado.onSuccess {
                    Toast.makeText(this, R.string.agregar_video_subido, Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                }.onFailure { fallo ->
                    Toast.makeText(
                        this,
                        fallo.message ?: getString(R.string.agregar_video_api_error),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun mostrarVideo(uri: Uri) {
        uriVideo = uri
        duracionVideo = duracion(uri)
        bytesVideo = bytes(uri)
        mimeVideo = tipoVideo(uri)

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
        findViewById<TextView>(R.id.videoTamano).text = tamano(bytesVideo)

        val valido = duracionVideo in 0.5..MAX_VIDEO &&
            (bytesVideo in 1..MAX_VIDEO_BYTES) && mimeVideo != null
        val motivo = when {
            duracionVideo > MAX_VIDEO -> R.string.agregar_too_long
            duracionVideo < 0.5 -> R.string.agregar_too_short
            mimeVideo == null -> R.string.agregar_bad_type
            bytesVideo > MAX_VIDEO_BYTES -> R.string.agregar_too_big
            !valido -> R.string.agregar_not_valid
            else -> R.string.agregar_valid
        }
        findViewById<TextView>(R.id.videoValidez).apply {
            text = getString(motivo)
            setBackgroundResource(if (valido) R.drawable.bg_pill_ok else R.drawable.bg_pill_bad)
            setTextColor(getColor(if (valido) R.color.magic_success else R.color.magic_error))
        }
    }

    /** Tipo real del vídeo por sus primeros bytes: MP4, WebM o nada. */
    private fun tipoVideo(uri: Uri): String? {
        val cabecera = runCatching {
            contentResolver.openInputStream(uri)?.use { entrada ->
                val datos = ByteArray(12)
                entrada.read(datos)
                datos
            }
        }.getOrNull() ?: return null
        if (cabecera.size < 12) return null
        val mp4 = cabecera[4] == 'f'.code.toByte() && cabecera[5] == 't'.code.toByte() &&
            cabecera[6] == 'y'.code.toByte() && cabecera[7] == 'p'.code.toByte()
        if (mp4) return "video/mp4"
        val webm = cabecera[0] == 0x1A.toByte() && cabecera[1] == 0x45.toByte() &&
            cabecera[2] == 0xDF.toByte() && cabecera[3] == 0xA3.toByte()
        return if (webm) "video/webm" else null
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

    private fun montarUbicacion(savedInstanceState: Bundle? = null) {
        setContentView(R.layout.activity_agregar_ubicacion)
        setupScreen()
        val nombrePrevio = intent.getStringExtra(EXTRA_NOMBRE)
        val editar = nombrePrevio != null
        findViewById<TextView>(R.id.appBarTitle).text = getString(
            if (editar) R.string.agregar_ubicacion_edit_title else R.string.agregar_ubicacion_title
        )

        // Si se modifica, el formulario llega con el lugar que ya existe.
        if (editar) {
            findViewById<EditText>(R.id.nombreLugar).setText(nombrePrevio)
            latitud = intent.getDoubleExtra(EXTRA_LAT, Double.NaN).takeIf { !it.isNaN() }
            longitud = intent.getDoubleExtra(EXTRA_LNG, Double.NaN).takeIf { !it.isNaN() }
        }

        // Al girar manda el punto que ya se había marcado o escrito.
        if (savedInstanceState != null && savedInstanceState.containsKey(ESTADO_LAT)) {
            latitud = savedInstanceState.getDouble(ESTADO_LAT)
            longitud = savedInstanceState.getDouble(ESTADO_LNG)
        }

        val mapa = findViewById<WebView>(R.id.mapaLugar)
        mapaWeb = mapa
        mapa.setBackgroundColor(getColor(R.color.magic_parchment))
        mapa.settings.javaScriptEnabled = true
        mapa.settings.domStorageEnabled = true
        mapa.addJavascriptInterface(Puente(), "Android")
        mapa.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                val la = latitud
                val lo = longitud
                if (la != null && lo != null) {
                    view?.evaluateJavascript(
                        "situar(" + String.format(Locale.US, "%.6f", la) + "," +
                            String.format(Locale.US, "%.6f", lo) + ")",
                        null
                    )
                }
            }
        }
        val centroLat = latitud ?: LAT_INICIAL
        val centroLng = longitud ?: LNG_INICIAL
        mapa.loadDataWithBaseURL(
            "https://tile.openstreetmap.org",
            htmlMapa(centroLat, centroLng, latitud != null && longitud != null),
            "text/html",
            "UTF-8",
            null
        )

        campoLat = findViewById(R.id.latitudLugar)
        campoLng = findViewById(R.id.longitudLugar)
        latitud?.let { campoLat?.setText(String.format(Locale.US, "%.6f", it)) }
        longitud?.let { campoLng?.setText(String.format(Locale.US, "%.6f", it)) }

        // Si se escriben las coordenadas, la marca y el mapa se mueven solos.
        val alCambiar = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val la = leerCoordenada(campoLat) ?: return
                val lo = leerCoordenada(campoLng) ?: return
                if (la !in -90.0..90.0 || lo !in -180.0..180.0) return
                latitud = la
                longitud = lo
                mapaWeb?.evaluateJavascript(
                    "situar(" + String.format(Locale.US, "%.6f", la) + "," +
                        String.format(Locale.US, "%.6f", lo) + ")",
                    null
                )
            }
        }
        campoLat?.addTextChangedListener(alCambiar)
        campoLng?.addTextChangedListener(alCambiar)

        findViewById<View>(R.id.centrarMapa).setOnClickListener {
            centrarEnUbicacionReal()
        }
        // Al abrir la captura se pide la ubicación real: en un lugar nuevo rellena
        // las coordenadas; al modificar, no toca las que ya hay. Al girar no se
        // repite para no pisar el punto elegido.
        if (savedInstanceState == null) solicitarUbicacionAlAbrir(editar)
        findViewById<View>(R.id.guardarUbicacion).setOnClickListener {
            val nombreLugar = findViewById<EditText>(R.id.nombreLugar).text.toString().trim()
            if (nombreLugar.isEmpty()) {
                Toast.makeText(this, R.string.agregar_place_no_name, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val la = leerCoordenada(campoLat)
            val lo = leerCoordenada(campoLng)
            if (la == null || lo == null || la !in -90.0..90.0 || lo !in -180.0..180.0) {
                Toast.makeText(this, R.string.agregar_place_bad_coords, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            latitud = la
            longitud = lo
            guardarUbicacion(nombreLugar, la, lo, editar)
        }
    }

    /** PUT a la API: crea el lugar o sustituye el que ya hay. */
    private fun guardarUbicacion(nombreLugar: String, la: Double, lo: Double, editar: Boolean) {
        val id = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        if (id.isBlank()) {
            Toast.makeText(this, R.string.agregar_place_error, Toast.LENGTH_LONG).show()
            return
        }

        val boton = findViewById<TextView>(R.id.guardarUbicacion)
        boton.isEnabled = false
        boton.text = getString(R.string.agregar_place_saving)

        Thread {
            val resultado = runCatching {
                ApiClient.guardarUbicacion(this, id, nombreLugar, la, lo)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                boton.isEnabled = true
                boton.text = getString(R.string.agregar_save_place)
                resultado.onSuccess {
                    Toast.makeText(
                        this,
                        getString(
                            if (editar) R.string.agregar_place_updated else R.string.agregar_place_saved,
                            nombreLugar
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                    setResult(RESULT_OK)
                    finish()
                }.onFailure { fallo ->
                    Toast.makeText(
                        this,
                        fallo.message ?: getString(R.string.agregar_place_error),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    // ------------------------------------------------------------- GPS real

    private fun tienePermisoUbicacion(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Ejecuta [accion] si hay permiso; si no, lo pide y la deja pendiente. */
    private fun conPermisoUbicacion(accion: () -> Unit) {
        if (tienePermisoUbicacion()) {
            accion()
        } else {
            alConcederUbicacion = accion
            permisoUbicacion.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    /** Pide la ubicación al abrir el formulario. */
    private fun solicitarUbicacionAlAbrir(editar: Boolean) {
        conPermisoUbicacion {
            buscarUbicacion { loc ->
                when {
                    loc == null -> if (!editar) {
                        Toast.makeText(this, R.string.gps_sin_senal, Toast.LENGTH_LONG).show()
                    }
                    // Si se modifica o ya hay coordenadas, no se pisan.
                    !editar && latitud == null && longitud == null -> aplicarUbicacion(loc)
                }
            }
        }
    }

    /** Botón de centrar: lleva el mapa y la marca a la posición real. */
    private fun centrarEnUbicacionReal() {
        conPermisoUbicacion {
            buscarUbicacion { loc ->
                if (loc == null) {
                    Toast.makeText(this, R.string.gps_sin_senal, Toast.LENGTH_LONG).show()
                } else {
                    aplicarUbicacion(loc)
                }
            }
        }
    }

    /** Última posición conocida o, si no hay, una lectura actual del GPS/red. */
    private fun buscarUbicacion(alEncontrar: (Location?) -> Unit) {
        if (!tienePermisoUbicacion()) {
            alEncontrar(null)
            return
        }
        val gestor = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (gestor == null) {
            alEncontrar(null)
            return
        }
        val disponibles = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { gestor.isProviderEnabled(it) }.getOrDefault(false) }
        val ultima = disponibles
            .mapNotNull { runCatching { gestor.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (ultima != null) {
            alEncontrar(ultima)
            return
        }
        if (disponibles.isEmpty()) {
            alEncontrar(null)
            return
        }
        val proveedor = if (LocationManager.GPS_PROVIDER in disponibles) {
            LocationManager.GPS_PROVIDER
        } else {
            disponibles.first()
        }
        val pedido = runCatching {
            gestor.getCurrentLocation(proveedor, null, mainExecutor) { loc ->
                runOnUiThread { alEncontrar(loc) }
            }
        }
        if (pedido.isFailure) alEncontrar(null)
    }

    /** Rellena coordenadas, campos y marca del mapa con la posición real. */
    private fun aplicarUbicacion(loc: Location) {
        latitud = loc.latitude
        longitud = loc.longitude
        campoLat?.setText(String.format(Locale.US, "%.6f", loc.latitude))
        campoLng?.setText(String.format(Locale.US, "%.6f", loc.longitude))
        mapaWeb?.evaluateJavascript(
            "situar(" + String.format(Locale.US, "%.6f", loc.latitude) + "," +
                String.format(Locale.US, "%.6f", loc.longitude) + ")",
            null
        )
    }

    /** Texto del campo como número; acepta coma decimal. */
    private fun leerCoordenada(campo: EditText?): Double? =
        campo?.text?.toString()?.trim()?.replace(',', '.')?.toDoubleOrNull()

    /** Recibe el punto que el usuario toca en el mapa. */
    private inner class Puente {
        @JavascriptInterface
        fun punto(lat: String, lng: String) {
            runOnUiThread {
                val la = lat.toDoubleOrNull() ?: return@runOnUiThread
                val lo = lng.toDoubleOrNull() ?: return@runOnUiThread
                latitud = la
                longitud = lo
                campoLat?.setText(String.format(Locale.US, "%.6f", la))
                campoLng?.setText(String.format(Locale.US, "%.6f", lo))
            }
        }
    }

    /** Mapa de OpenStreetMap con Leaflet: sin clave de API, se mueve y se toca. */
    private fun htmlMapa(centroLat: Double, centroLng: Double, conMarca: Boolean): String = """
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
            var centro = [$centroLat, $centroLng];
            var mapa = L.map('mapa', {zoomControl: false, attributionControl: false})
                        .setView(centro, ${if (conMarca) 16 else 13});
            L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 19}).addTo(mapa);
            var marca = null;
            if ($conMarca) { L.marker(centro).addTo(mapa); }
            function ponerMarca(lat, lng) {
              if (marca) { marca.setLatLng([lat, lng]); }
              else { marca = L.marker([lat, lng]).addTo(mapa); }
            }
            function situar(lat, lng) {
              ponerMarca(lat, lng);
              mapa.setView([lat, lng], mapa.getZoom());
            }
            mapa.on('click', function (evento) {
              ponerMarca(evento.latlng.lat, evento.latlng.lng);
              Android.punto(evento.latlng.lat.toFixed(6), evento.latlng.lng.toFixed(6));
            });
          </script>
        </body>
        </html>
    """.trimIndent()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        uriImagen?.let { outState.putString(ESTADO_URI_IMAGEN, it.toString()) }
        uriFoto?.let { outState.putString(ESTADO_URI_FOTO, it.toString()) }
        uriVideo?.let { outState.putString(ESTADO_URI_VIDEO, it.toString()) }
        uriVideoGrabado?.let { outState.putString(ESTADO_URI_GRABADO, it.toString()) }
        latitud?.let { outState.putDouble(ESTADO_LAT, it) }
        longitud?.let { outState.putDouble(ESTADO_LNG, it) }
    }

    override fun onDestroy() {
        mapaWeb?.let {
            it.removeJavascriptInterface("Android")
            it.destroy()
        }
        mapaWeb = null
        super.onDestroy()
    }
}
