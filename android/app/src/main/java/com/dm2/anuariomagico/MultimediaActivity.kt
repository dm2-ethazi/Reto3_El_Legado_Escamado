package com.dm2.anuariomagico

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import kotlin.math.roundToInt

/**
 * Galería del alumno: pestañas de imágenes, vídeos y lugares, cada tarjeta con su
 * menú y una tarjeta «Añadir» al final. Las imágenes se suben a la API y se leen
 * del detalle; los vídeos siguen en [MediosLocales] y el lugar se guarda en la API.
 */
class MultimediaActivity : BaseScreen() {

    companion object {
        private const val EXTRA_ID = "mm_id"
        private const val EXTRA_NOMBRE = "mm_nombre"
        private const val EXTRA_CASA = "mm_casa"
        private const val EXTRA_IMAGEN = "mm_imagen"
        private const val ESTADO_PESTANA = "mm_pestana"
        private const val ESTADO_SCROLL = "mm_scroll"

        fun intent(
            contexto: Context,
            id: String?,
            nombre: String,
            casa: String?,
            imagen: String?
        ): Intent = Intent(contexto, MultimediaActivity::class.java)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_NOMBRE, nombre)
            .putExtra(EXTRA_CASA, casa)
            .putExtra(EXTRA_IMAGEN, imagen)
    }

    private enum class Pestana { IMAGENES, VIDEOS, LUGARES }

    private var pestana = Pestana.IMAGENES
    private var idPersonaje = ""
    private var imagenActual: String? = null
    private var imagenesApi: List<ImagenMedia> = emptyList()
    private var videosApi: List<VideoMedia> = emptyList()
    private var ubicacionApi: UbicacionMedia? = null

    /** Desplazamiento a recuperar tras girar la pantalla. */
    private var scrollPendiente: Int? = null

    private lateinit var rejilla: GridLayout
    private lateinit var scroll: ScrollView
    private lateinit var vacio: TextView
    private lateinit var tabImagenes: TextView
    private lateinit var tabVideos: TextView
    private lateinit var tabLugares: TextView
    private lateinit var actualizar: ImageButton
    private var cargando = false

    /** Al volver de añadir algo se repinta la rejilla. */
    private val agregar = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { resultado ->
        if (resultado.resultCode == RESULT_OK) {
            repintar()
            cargar()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_multimedia)
        setupScreen()

        // Al girar se conserva la pestaña abierta y el desplazamiento de la rejilla.
        pestana = savedInstanceState?.getString(ESTADO_PESTANA)
            ?.let { nombre -> Pestana.values().firstOrNull { it.name == nombre } }
            ?: Pestana.IMAGENES
        scrollPendiente = savedInstanceState?.getInt(ESTADO_SCROLL, 0)?.takeIf { it > 0 }

        val nombre = intent.getStringExtra(EXTRA_NOMBRE).orEmpty()
        // Título corto y centrado; el nombre del alumno ya se ve en la cabecera.
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.ficha_multimedia)
        findViewById<TextView>(R.id.mmNombre).text = nombre
        findViewById<TextView>(R.id.mmInicial).text = nombre.trim().take(1).uppercase()
        Casas.pintarPildora(findViewById(R.id.mmCasa), intent.getStringExtra(EXTRA_CASA))
        idPersonaje = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        imagenActual = intent.getStringExtra(EXTRA_IMAGEN)
        ImageCache.cargar(imagenActual, findViewById(R.id.mmFoto))

        rejilla = findViewById(R.id.rejilla)
        scroll = findViewById(R.id.scrollMultimedia)
        vacio = findViewById(R.id.vacio)
        tabImagenes = findViewById(R.id.tabImagenes)
        tabVideos = findViewById(R.id.tabVideos)
        tabLugares = findViewById(R.id.tabLugares)

        tabImagenes.setOnClickListener { cambiar(Pestana.IMAGENES) }
        tabVideos.setOnClickListener { cambiar(Pestana.VIDEOS) }
        tabLugares.setOnClickListener { cambiar(Pestana.LUGARES) }

        // Botón de recarga de la barra superior, como en el listado de alumnado.
        actualizar = findViewById(R.id.btnRefresh)
        actualizar.visibility = View.VISIBLE
        actualizar.contentDescription = getString(R.string.multimedia_refresh)
        actualizar.setOnClickListener { cargar() }

        repintar()
        cargar()
    }

    private fun cambiar(nueva: Pestana) {
        if (nueva == pestana) return
        pestana = nueva
        repintar()
    }

    /** Imágenes y vídeos que trae la API para este alumno. */
    private fun cargar() {
        val id = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        if (id.isBlank() || cargando) return
        cargando = true
        actualizar.isEnabled = false
        actualizar.alpha = 0.55f

        Thread {
            val resultado = runCatching { ApiClient.ficha(this, id) }
            runOnUiThread {
                cargando = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                actualizar.isEnabled = true
                actualizar.alpha = 1f
                resultado.onSuccess { detalle ->
                    imagenesApi = detalle.imagenes
                    videosApi = detalle.videos
                    ubicacionApi = detalle.ubicacion
                    // Al subir un retrato, la cabecera muestra el nuevo.
                    if (detalle.imagen != null && detalle.imagen != imagenActual) {
                        imagenActual = detalle.imagen
                        ImageCache.cargar(imagenActual, findViewById(R.id.mmFoto))
                    }
                    repintar()
                }.onFailure { error ->
                    Toast.makeText(
                        this,
                        error.message ?: getString(R.string.alumnado_error_title),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    // ------------------------------------------------------------- pestañas

    private fun repintar() {
        val totalImagenes = imagenesApi.size
        pintarPestana(tabImagenes, R.string.multimedia_tab_images, totalImagenes, pestana == Pestana.IMAGENES)
        pintarPestana(tabVideos, R.string.multimedia_tab_videos, videosApi.size, pestana == Pestana.VIDEOS)
        pintarPestana(tabLugares, R.string.multimedia_tab_places, if (ubicacionApi != null) 1 else 0, pestana == Pestana.LUGARES)

        rejilla.removeAllViews()
        // En horizontal la rejilla vive en la columna derecha: hace falta su ancho
        // real, así que se espera a que el layout la coloque.
        if (rejilla.width == 0) {
            rejilla.post { if (!isFinishing && !isDestroyed) repintar() }
            return
        }
        // El tamaño de tarjeta se adapta al ancho de la rejilla: 132 dp en móvil
        // vertical y tarjetas más grandes en pantallas anchas. En un móvil en
        // horizontal (cabecera a la izquierda) las tarjetas son medianas para que
        // quepan varias columnas en la columna derecha.
        val anchoDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
        val altoDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        val minimo = when {
            altoDp < 520f -> 112
            anchoDp >= 900f -> 190
            anchoDp >= 600f -> 170
            else -> 132
        }
        val disponible = rejilla.width
        val columnas = maxOf(2, (disponible + dp(12)) / dp(minimo))
        rejilla.columnCount = columnas
        val ancho = (disponible - dp(12) * (columnas - 1)) / columnas

        val cuantos = when (pestana) {
            Pestana.IMAGENES -> pintarImagenes(ancho)
            Pestana.VIDEOS -> pintarVideos(ancho)
            Pestana.LUGARES -> pintarLugares(ancho)
        }

        vacio.visibility = if (cuantos == 0) View.VISIBLE else View.GONE
        vacio.text = getString(
            when (pestana) {
                Pestana.IMAGENES -> R.string.multimedia_empty_images
                Pestana.VIDEOS -> R.string.multimedia_empty_videos
                Pestana.LUGARES -> R.string.multimedia_empty_places
            }
        )

        // Con la rejilla ya pintada se recupera el desplazamiento guardado.
        if (cuantos > 0) {
            scrollPendiente?.let { y ->
                scrollPendiente = null
                scroll.post { scroll.scrollTo(0, y) }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(ESTADO_PESTANA, pestana.name)
        if (::scroll.isInitialized) outState.putInt(ESTADO_SCROLL, scroll.scrollY)
    }

    private fun pintarPestana(vista: TextView, texto: Int, cuantos: Int, activa: Boolean) {
        vista.text = getString(texto, cuantos)
        vista.setBackgroundResource(if (activa) R.drawable.bg_btn_gold else R.drawable.bg_btn_outline)
    }

    // --------------------------------------------------------------- imagen

    private fun pintarImagenes(ancho: Int): Int {
        var cuantos = 0

        imagenesApi.forEach { imagen ->
            // La API ya da el enlace del archivo; si falta, se arma con su id.
            val url = imagen.url ?: imagen.id?.let { ApiClient.urlMedio(this, it) }
            val pie = getString(R.string.ficha_media_image, imagen.mime, tamano(imagen.bytes))
            tarjeta(ancho, pie, { menuImagen(imagen) }, { verImagen(url) }) { marco ->
                ImageCache.cargar(url, cuadro(marco))
            }
            cuantos++
        }

        celdaAnadir(ancho, getString(R.string.multimedia_add_image)) {
            agregar.launch(AgregarActivity.paraImagen(this, idPersonaje))
        }
        return cuantos
    }

    /** Un `ImageView` cuadrado que llena la tarjeta. */
    private fun cuadro(marco: FrameLayout): ImageView {
        val vista = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = getString(R.string.ficha_media_title)
        }
        marco.addView(vista)
        return vista
    }

    // ---------------------------------------------------------------- vídeo

    private fun pintarVideos(ancho: Int): Int {
        var cuantos = 0

        videosApi.forEach { video ->
            val pie = getString(
                R.string.ficha_media_video,
                video.mime,
                duracion(video.duracionSegundos),
                tamano(video.bytes)
            )
            val url = video.url ?: video.id?.let { ApiClient.urlMedio(this, it) }
            tarjeta(ancho, pie, { menuVideo(video) }, { url?.let { reproducirVideo(Uri.parse(it)) } }) { marco ->
                icono(marco, R.drawable.ic_video)
            }
            cuantos++
        }

        celdaAnadir(ancho, getString(R.string.multimedia_add_video)) {
            agregar.launch(AgregarActivity.paraVideo(this, idPersonaje))
        }
        return cuantos
    }

    // --------------------------------------------------------------- lugares

    private fun pintarLugares(ancho: Int): Int {
        var cuantos = 0
        val lugar = ubicacionApi

        if (lugar != null) {
            val pie = pieLugar(lugar.nombre, lugar.latitud, lugar.longitud)
            tarjeta(
                ancho,
                pie,
                { menuUbicacionApi(lugar) },
                { verLugar(lugar.nombre, lugar.latitud, lugar.longitud) }
            ) { marco -> icono(marco, R.drawable.ic_place) }
            cuantos++
        }

        // Solo hay un lugar por alumno: si ya existe, se modifica desde su menú «…».
        if (lugar == null) {
            celdaAnadir(ancho, getString(R.string.multimedia_add_place)) {
                agregar.launch(AgregarActivity.paraUbicacion(this, idPersonaje))
            }
        }
        return cuantos
    }

    private fun pieLugar(nombre: String, latitud: Double, longitud: Double): String =
        "%s · %s, %s".format(nombre, "%.5f".format(latitud), "%.5f".format(longitud))

    // --------------------------------------------------------------- piezas

    /** Tarjeta cuadrada con su pie y el menú de tres puntos. */
    private fun tarjeta(
        ancho: Int,
        pie: String,
        alMenu: (() -> Unit)?,
        alPulsar: (() -> Unit)? = null,
        rellenar: (FrameLayout) -> Unit
    ) {
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = celda(ancho)
        }

        val marco = FrameLayout(this).apply {
            // Cuadro cuadrado: la vista previa tiene el mismo ancho que alto.
            layoutParams = LinearLayout.LayoutParams(ancho, ancho)
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
            if (alPulsar != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { alPulsar() }
            }
        }
        rellenar(marco)

        if (alMenu != null) {
            marco.addView(ImageButton(this).apply {
                // 48 dp de alto y ancho: área táctil cómoda en tarjetas pequeñas.
                layoutParams = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END)
                    .apply { setMargins(0, dp(2), dp(2), 0) }
                setBackgroundResource(R.drawable.bg_circle_light)
                setImageResource(R.drawable.ic_more)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(14), dp(14), dp(14), dp(14))
                contentDescription = getString(R.string.multimedia_menu)
                setOnClickListener { alMenu() }
            })
        }

        columna.addView(marco)
        columna.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ancho, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
            text = pie
            textSize = when {
                ancho < dp(130) -> 9.5f
                anchoDp() >= 600f -> 12.5f
                else -> 10.5f
            }
            setTextColor(getColor(R.color.magic_taupe))
            includeFontPadding = false
            maxLines = 2
        })

        rejilla.addView(columna)
    }

    /** Tarjeta «Añadir» con su cruz. */
    private fun celdaAnadir(ancho: Int, texto: String, alPulsar: () -> Unit) {
        val marco = FrameLayout(this).apply {
            layoutParams = celda(ancho).apply { width = ancho; height = ancho }
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
            isClickable = true
            isFocusable = true
            setOnClickListener { alPulsar() }
        }

        marco.addView(LinearLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            addView(ImageView(this@MultimediaActivity).apply {
                val lado = if (ancho < dp(130)) dp(20) else dp(26)
                layoutParams = LinearLayout.LayoutParams(lado, lado)
                setImageResource(R.drawable.ic_add)
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            addView(TextView(this@MultimediaActivity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                text = texto
                textSize = when {
                    ancho < dp(130) -> 11f
                    anchoDp() >= 600f -> 14f
                    else -> 12.5f
                }
                setTextColor(getColor(R.color.magic_carbon))
                includeFontPadding = false
            })
        })

        rejilla.addView(marco)
    }

    /** Icono centrado, para los vídeos de la API y los lugares. */
    private fun icono(marco: FrameLayout, dibujo: Int) {
        marco.addView(ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
            setImageResource(dibujo)
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
    }

    private fun celda(ancho: Int): GridLayout.LayoutParams =
        GridLayout.LayoutParams().apply {
            width = ancho
            height = GridLayout.LayoutParams.WRAP_CONTENT
            setMargins(0, 0, dp(12), dp(14))
        }

    /** Menú de un vídeo de la API: eliminarlo. */
    private fun menuVideo(video: VideoMedia) {
        AlertDialog.Builder(this)
            .setTitle(R.string.multimedia_menu)
            .setItems(arrayOf(getString(R.string.multimedia_delete))) { _, _ -> borrarVideo(video) }
            .show()
    }

    /** Borra el vídeo en la API y lo quita de la rejilla al confirmar. */
    private fun borrarVideo(video: VideoMedia) {
        val id = video.id ?: return
        Thread {
            val resultado = runCatching { ApiClient.borrarMedio(this, id) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                resultado.onSuccess {
                    videosApi = videosApi.filterNot { it.id == id }
                    repintar()
                    Toast.makeText(this, R.string.multimedia_removed, Toast.LENGTH_SHORT).show()
                    cargar()
                }.onFailure { error ->
                    Toast.makeText(this, error.message ?: "HTTP error", Toast.LENGTH_LONG).show()
                    cargar()
                }
            }
        }.start()
    }

    /** Menú de una imagen de la API: por ahora solo eliminarla. */
    private fun menuImagen(imagen: ImagenMedia) {
        AlertDialog.Builder(this)
            .setTitle(R.string.multimedia_menu)
            .setItems(arrayOf(getString(R.string.multimedia_delete))) { _, _ -> borrarImagen(imagen) }
            .show()
    }

    /** Borra la imagen en la API y la quita de la rejilla al confirmar el 204. */
    private fun borrarImagen(imagen: ImagenMedia) {
        val id = imagen.id ?: return
        Thread {
            val resultado = runCatching { ApiClient.borrarMedio(this, id) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                resultado.onSuccess {
                    imagenesApi = imagenesApi.filterNot { it.id == id }
                    repintar()
                    Toast.makeText(this, R.string.multimedia_removed, Toast.LENGTH_SHORT).show()
                    cargar()
                }.onFailure { error ->
                    Toast.makeText(this, error.message ?: "HTTP error", Toast.LENGTH_LONG).show()
                    cargar()
                }
            }
        }.start()
    }

    /** Los medios de la API que no se borran. */
    private fun avisoApi() {
        AlertDialog.Builder(this)
            .setTitle(R.string.multimedia_menu)
            .setMessage(R.string.multimedia_api_locked)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ------------------------------------------------- visor de medios

    /** Imagen a pantalla completa; un toque la cierra. */
    private fun verImagen(url: String?) {
        if (url.isNullOrBlank()) return
        val vista = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            contentDescription = getString(R.string.ficha_media_title)
        }
        ImageCache.cargar(url, vista)
        val dialogo = Dialog(this)
        dialogo.setContentView(vista)
        vista.setOnClickListener { dialogo.dismiss() }
        dialogo.show()
        dialogo.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    /** Vídeo a pantalla completa en [ReproductorActivity], con controles. */
    private fun reproducirVideo(uri: Uri) {
        startActivity(ReproductorActivity.intent(this, uri))
    }

    /** Mapa con la marca del lugar al pulsar su tarjeta. */
    private fun verLugar(nombre: String, latitud: Double, longitud: Double) {
        val mapa = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(getColor(R.color.magic_parchment))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
        }
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.magic_parchment))
            setPadding(dp(18), dp(16), dp(18), dp(10))
            addView(TextView(this@MultimediaActivity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
                text = nombre.ifBlank { getString(R.string.agregar_map) }
                textSize = 18f
                setTextColor(getColor(R.color.magic_carbon))
            })
            addView(mapa)
            addView(TextView(this@MultimediaActivity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                text = getString(R.string.multimedia_close)
                gravity = Gravity.END
                textSize = 14f
                setTextColor(getColor(R.color.magic_gold))
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isClickable = true
            })
        }

        val dialogo = Dialog(this)
        dialogo.setContentView(columna)
        dialogo.setOnDismissListener { mapa.destroy() }
        columna.getChildAt(2).setOnClickListener { dialogo.dismiss() }
        dialogo.show()
        dialogo.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(480)
        )
        mapa.loadDataWithBaseURL(
            "https://tile.openstreetmap.org",
            htmlLugar(latitud, longitud),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun htmlLugar(latitud: Double, longitud: Double): String = """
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
            var punto = [$latitud, $longitud];
            var mapa = L.map('mapa', {zoomControl: false, attributionControl: false})
                        .setView(punto, 16);
            L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 19}).addTo(mapa);
            L.marker(punto).addTo(mapa);
          </script>
        </body>
        </html>
    """.trimIndent()

    // ------------------------------------------- borrar la ubicación de la API

    private fun menuUbicacionApi(lugar: UbicacionMedia) {
        val opciones = arrayOf(getString(R.string.multimedia_edit), getString(R.string.multimedia_delete))
        AlertDialog.Builder(this)
            .setTitle(R.string.multimedia_menu)
            .setItems(opciones) { _, indice ->
                if (indice == 0) {
                    agregar.launch(
                        AgregarActivity.paraUbicacion(
                            this,
                            idPersonaje,
                            lugar.nombre,
                            lugar.latitud,
                            lugar.longitud
                        )
                    )
                } else {
                    borrarUbicacionApi()
                }
            }
            .show()
    }

    /** Borra la ubicación con PUT `null` y la quita de la rejilla al confirmar. */
    private fun borrarUbicacionApi() {
        val id = idPersonaje
        if (id.isBlank()) return
        Thread {
            val resultado = runCatching { ApiClient.borrarUbicacion(this, id) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                resultado.onSuccess {
                    ubicacionApi = null
                    repintar()
                    Toast.makeText(this, R.string.multimedia_place_removed, Toast.LENGTH_SHORT).show()
                    cargar()
                }.onFailure { error ->
                    Toast.makeText(this, error.message ?: "HTTP error", Toast.LENGTH_LONG).show()
                    cargar()
                }
            }
        }.start()
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).roundToInt()

    private fun anchoDp(): Float =
        resources.displayMetrics.widthPixels / resources.displayMetrics.density

    private fun tamano(bytes: Long): String = when {
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
        bytes > 0 -> "$bytes B"
        else -> getString(R.string.conexion_no_value)
    }

    private fun duracion(segundos: Double): String {
        if (segundos <= 0.0) return getString(R.string.conexion_no_value)
        val total = segundos.roundToInt()
        return "%d:%02d".format(total / 60, total % 60)
    }
}
