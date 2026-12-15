package com.dm2.anuariomagico

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import kotlin.math.roundToInt

/**
 * Galería del alumno: pestañas de imágenes, vídeos y lugares, cada tarjeta con su
 * menú y una tarjeta «Añadir» al final. Las imágenes se suben a la API y se leen
 * del detalle; los vídeos y los lugares siguen en [MediosLocales].
 */
class MultimediaActivity : BaseScreen() {

    companion object {
        private const val EXTRA_ID = "mm_id"
        private const val EXTRA_NOMBRE = "mm_nombre"
        private const val EXTRA_CASA = "mm_casa"
        private const val EXTRA_IMAGEN = "mm_imagen"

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

    private lateinit var rejilla: GridLayout
    private lateinit var vacio: TextView
    private lateinit var tabImagenes: TextView
    private lateinit var tabVideos: TextView
    private lateinit var tabLugares: TextView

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

        val nombre = intent.getStringExtra(EXTRA_NOMBRE).orEmpty()
        findViewById<TextView>(R.id.appBarTitle).text =
            getString(R.string.multimedia_title_name, nombre)
        findViewById<TextView>(R.id.mmNombre).text = nombre
        findViewById<TextView>(R.id.mmInicial).text = nombre.trim().take(1).uppercase()
        Casas.pintarPildora(findViewById(R.id.mmCasa), intent.getStringExtra(EXTRA_CASA))
        idPersonaje = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        imagenActual = intent.getStringExtra(EXTRA_IMAGEN)
        ImageCache.cargar(imagenActual, findViewById(R.id.mmFoto))

        rejilla = findViewById(R.id.rejilla)
        vacio = findViewById(R.id.vacio)
        tabImagenes = findViewById(R.id.tabImagenes)
        tabVideos = findViewById(R.id.tabVideos)
        tabLugares = findViewById(R.id.tabLugares)

        tabImagenes.setOnClickListener { cambiar(Pestana.IMAGENES) }
        tabVideos.setOnClickListener { cambiar(Pestana.VIDEOS) }
        tabLugares.setOnClickListener { cambiar(Pestana.LUGARES) }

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
        if (id.isBlank()) return

        Thread {
            val resultado = runCatching { ApiClient.ficha(this, id) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                resultado.onSuccess { detalle ->
                    imagenesApi = detalle.imagenes
                    videosApi = detalle.videos
                    // Al subir un retrato, la cabecera muestra el nuevo.
                    if (detalle.imagen != null && detalle.imagen != imagenActual) {
                        imagenActual = detalle.imagen
                        ImageCache.cargar(imagenActual, findViewById(R.id.mmFoto))
                    }
                    repintar()
                }
            }
        }.start()
    }

    // ------------------------------------------------------------- pestañas

    private fun repintar() {
        val totalImagenes = imagenesApi.size
        pintarPestana(tabImagenes, R.string.multimedia_tab_images, totalImagenes, pestana == Pestana.IMAGENES)
        pintarPestana(tabVideos, R.string.multimedia_tab_videos, videosApi.size + MediosLocales.videos.size, pestana == Pestana.VIDEOS)
        pintarPestana(tabLugares, R.string.multimedia_tab_places, MediosLocales.lugares.size, pestana == Pestana.LUGARES)

        rejilla.removeAllViews()
        val ancho = (resources.displayMetrics.widthPixels - dp(22) * 2 - dp(12)) / 2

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
            tarjeta(ancho, pie, { menuImagen(imagen) }) { marco ->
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
            tarjeta(ancho, pie, { avisoApi() }) { marco -> icono(marco, R.drawable.ic_video) }
            cuantos++
        }

        MediosLocales.videos.forEach { uri ->
            tarjeta(ancho, getString(R.string.ficha_video_local), {
                quitar(uri, MediosLocales.videos)
            }) { marco ->
                ImageCache.cargarVideo(this, uri, cuadro(marco))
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
        MediosLocales.lugares.toList().forEach { lugar ->
            val pie = "%s · %s, %s".format(
                lugar.nombre,
                "%.5f".format(lugar.latitud),
                "%.5f".format(lugar.longitud)
            )
            tarjeta(ancho, pie, { quitar(lugar) }) { marco -> icono(marco, R.drawable.ic_place) }
        }

        celdaAnadir(ancho, getString(R.string.multimedia_add_place)) {
            agregar.launch(AgregarActivity.paraUbicacion(this))
        }
        return MediosLocales.lugares.size
    }

    // --------------------------------------------------------------- piezas

    /** Tarjeta cuadrada con su pie y el menú de tres puntos. */
    private fun tarjeta(
        ancho: Int,
        pie: String,
        alMenu: (() -> Unit)?,
        rellenar: (FrameLayout) -> Unit
    ) {
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = celda(ancho)
        }

        val marco = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ancho, ancho)
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
        }
        rellenar(marco)

        if (alMenu != null) {
            marco.addView(ImageButton(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.END)
                    .apply { setMargins(0, dp(6), dp(6), 0) }
                setBackgroundResource(R.drawable.bg_circle_light)
                setImageResource(R.drawable.ic_more)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(7), dp(7), dp(7), dp(7))
                contentDescription = getString(R.string.multimedia_menu)
                setOnClickListener { alMenu() }
            })
        }

        columna.addView(marco)
        columna.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ancho, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(7) }
            text = pie
            textSize = 10.5f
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
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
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
                textSize = 12.5f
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

    private fun quitar(uri: Uri, lista: MutableList<Uri>) {
        AlertDialog.Builder(this)
            .setTitle(R.string.multimedia_menu)
            .setItems(arrayOf(getString(R.string.multimedia_delete))) { _, _ ->
                lista.remove(uri)
                repintar()
                Toast.makeText(this, R.string.multimedia_removed, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun quitar(lugar: Lugar) {
        AlertDialog.Builder(this)
            .setTitle(R.string.multimedia_menu)
            .setItems(arrayOf(getString(R.string.multimedia_delete))) { _, _ ->
                MediosLocales.lugares.remove(lugar)
                repintar()
                Toast.makeText(this, R.string.multimedia_removed, Toast.LENGTH_SHORT).show()
            }
            .show()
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

    /** Los medios de la API que no se borran (vídeos). */
    private fun avisoApi() {
        AlertDialog.Builder(this)
            .setTitle(R.string.multimedia_menu)
            .setMessage(R.string.multimedia_api_locked)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).roundToInt()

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
