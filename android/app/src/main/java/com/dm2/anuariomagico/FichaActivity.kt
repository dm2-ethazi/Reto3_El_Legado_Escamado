package com.dm2.anuariomagico

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Ficha de un personaje. Pinta el resumen que ya trajo el listado y, nada más
 * abrir, consulta GET /api/v1/personajes/{identificador} para mostrar la ficha
 * completa con sus datos y medios disponibles. Si la consulta falla, se puede
 * reintentar sin cerrar la pantalla.
 */
class FichaActivity : BaseScreen() {

    private enum class Estado { CARGANDO, LISTA, VACIO, ERROR }

    companion object {
        private const val EXTRA_ID = "ficha_id"
        private const val EXTRA_NOMBRE = "ficha_nombre"
        private const val EXTRA_CASA = "ficha_casa"
        private const val EXTRA_ROL = "ficha_rol"
        private const val EXTRA_IMAGEN = "ficha_imagen"
        private const val EXTRA_NACIMIENTO = "ficha_nacimiento"

        fun intent(contexto: Context, personaje: Personaje): Intent =
            Intent(contexto, FichaActivity::class.java)
                .putExtra(EXTRA_ID, personaje.id)
                .putExtra(EXTRA_NOMBRE, personaje.nombre)
                .putExtra(EXTRA_CASA, personaje.casa)
                .putExtra(EXTRA_ROL, personaje.rol)
                .putExtra(EXTRA_IMAGEN, personaje.imagen)
                .putExtra(EXTRA_NACIMIENTO, personaje.nacimiento)
    }

    private lateinit var inicial: TextView
    private lateinit var nombre: TextView
    private lateinit var casa: TextView
    private lateinit var foto: ImageView
    private lateinit var btnCamara: ImageButton
    private lateinit var btnMultimedia: View
    private lateinit var fichaRol: TextView
    private lateinit var fichaEspecie: TextView
    private lateinit var fichaGenero: TextView
    private lateinit var etiquetaNacimiento: TextView
    private lateinit var fichaNacimiento: TextView
    private lateinit var etiquetaNacionalidad: TextView
    private lateinit var fichaNacionalidad: TextView
    private lateinit var fichaAlias: TextView
    private lateinit var bloqueDescripcion: View
    private lateinit var fichaDescripcion: TextView
    private lateinit var cargando: View
    private lateinit var puntos: View
    private lateinit var fichaError: TextView
    private lateinit var fichaReintentar: TextView

    private var nombreActual = ""
    private var casaActual: String? = null
    private var imagenActual: String? = null
    private var pidiendo = false
    private var uriFotoPerfil: Uri? = null

    /** Imagen elegida con el botón de cámara: se sube como retrato de la ficha. */
    private val selectorImagenes =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) subirPerfil(uri)
        }

    /** Foto hecha con la cámara del sistema: se sube como retrato. */
    private val tomarFoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { hecha ->
            val uri = uriFotoPerfil
            if (hecha && uri != null) subirPerfil(uri)
        }

    /** Permiso de cámara para hacer la foto de perfil. */
    private val permisoCamara =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
            if (concedido) abrirCamara()
            else Toast.makeText(this, R.string.camara_permiso_denegado, Toast.LENGTH_LONG).show()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ficha)
        setupScreen()
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.ficha_title)

        inicial = findViewById(R.id.inicial)
        nombre = findViewById(R.id.nombreFicha)
        casa = findViewById(R.id.casaFicha)
        foto = findViewById(R.id.foto)
        // Pulsar la foto de perfil la abre a pantalla completa; la cámara sigue
        // en su botón, que solo cambia la foto.
        findViewById<View>(R.id.fotoCaja).setOnClickListener { verFotoPerfil() }
        btnCamara = findViewById(R.id.btnCamara)
        btnCamara.setOnClickListener { abrirMenuFoto() }

        btnMultimedia = findViewById(R.id.btnMultimedia)
        btnMultimedia.setOnClickListener {
            startActivity(
                MultimediaActivity.intent(
                    this,
                    intent.getStringExtra(EXTRA_ID),
                    nombreActual,
                    casaActual,
                    imagenActual
                )
            )
        }
        fichaRol = findViewById(R.id.fichaRol)
        fichaEspecie = findViewById(R.id.fichaEspecie)
        fichaGenero = findViewById(R.id.fichaGenero)
        etiquetaNacimiento = findViewById(R.id.etiquetaNacimiento)
        fichaNacimiento = findViewById(R.id.fichaNacimiento)
        etiquetaNacionalidad = findViewById(R.id.etiquetaNacionalidad)
        fichaNacionalidad = findViewById(R.id.fichaNacionalidad)
        fichaAlias = findViewById(R.id.fichaAlias)
        bloqueDescripcion = findViewById(R.id.bloqueDescripcion)
        fichaDescripcion = findViewById(R.id.fichaDescripcion)
        cargando = findViewById(R.id.cargando)
        puntos = findViewById(R.id.puntos)
        fichaError = findViewById(R.id.fichaError)
        fichaReintentar = findViewById(R.id.fichaReintentar)

        fichaReintentar.setOnClickListener { cargar() }

        pintarResumen()
        cargar()
    }

    /** Lo que ya venía en el listado: encabezado y campos del resumen. */
    private fun pintarResumen() {
        nombreActual = intent.getStringExtra(EXTRA_NOMBRE).orEmpty()
        casaActual = intent.getStringExtra(EXTRA_CASA)
        imagenActual = intent.getStringExtra(EXTRA_IMAGEN)
        pintarEncabezado()

        fichaRol.text = valor(intent.getStringExtra(EXTRA_ROL))
        etiquetaNacimiento.text = getString(R.string.ficha_birth)
        fichaNacimiento.text = valor(intent.getStringExtra(EXTRA_NACIMIENTO)?.let { fecha(it) })
        etiquetaNacionalidad.text = getString(R.string.ficha_nationality)
        fichaEspecie.text = valor(null)
        fichaGenero.text = valor(null)
        fichaNacionalidad.text = valor(null)
        fichaAlias.text = valor(null)
        bloqueDescripcion.visibility = View.GONE
    }

    private fun cargar() {
        if (pidiendo) return
        val id = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        if (id.isBlank()) {
            fichaError.text = getString(R.string.ficha_error_body, Ajustes.apiUrl(this))
            mostrar(Estado.ERROR)
            return
        }

        pidiendo = true
        mostrar(Estado.CARGANDO)

        Thread {
            val resultado = runCatching { ApiClient.ficha(this, id) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                pidiendo = false
                resultado.onSuccess {
                    pintarDetalle(it)
                    mostrar(Estado.LISTA)
                }.onFailure { fallo ->
                    // Un 404 es un identificador que no existe, no un fallo de red.
                    if (fallo is ErrorHttp && fallo.codigo == 404) {
                        fichaError.text = getString(R.string.ficha_not_found_body)
                        mostrar(Estado.VACIO)
                    } else {
                        fichaError.text = listOfNotNull(
                            fallo.message,
                            getString(R.string.ficha_error_body, Ajustes.apiUrl(this))
                        ).joinToString("\n")
                        mostrar(Estado.ERROR)
                    }
                }
            }
        }.start()
    }

    /** Campos que solo llegan en GET /api/v1/personajes/{identificador}. */
    private fun pintarDetalle(detalle: DetallePersonaje) {
        nombreActual = detalle.nombre ?: nombreActual
        casaActual = detalle.casa ?: casaActual
        imagenActual = detalle.imagen ?: imagenActual
        pintarEncabezado()

        fichaRol.text = valor(detalle.rol)
        fichaEspecie.text = valor(detalle.especie)
        fichaGenero.text = valor(detalle.genero)

        // Si el dato real falta, se muestra la aproximación y se avisa en la etiqueta.
        val nacimiento = detalle.nacimiento?.let { fecha(it) }
        val nacimientoAproximado =
            nacimiento.isNullOrBlank() && !detalle.nacimientoProvisional.isNullOrBlank()
        etiquetaNacimiento.text = getString(
            if (nacimientoAproximado) R.string.ficha_birth_provisional else R.string.ficha_birth
        )
        fichaNacimiento.text = valor(nacimiento ?: detalle.nacimientoProvisional)

        val nacionalidad = detalle.nacionalidad.ifEmpty {
            listOfNotNull(detalle.nacionalidadProvisional)
        }
        val nacionalidadAproximada =
            detalle.nacionalidad.isEmpty() && !detalle.nacionalidadProvisional.isNullOrBlank()
        etiquetaNacionalidad.text = getString(
            if (nacionalidadAproximada) R.string.ficha_nationality_provisional else R.string.ficha_nationality
        )
        fichaNacionalidad.text = valor(nacionalidad.joinToString(", "))
        fichaAlias.text = valor(detalle.alias.joinToString(", "))

        if (detalle.descripcion.isNullOrBlank()) {
            bloqueDescripcion.visibility = View.GONE
        } else {
            bloqueDescripcion.visibility = View.VISIBLE
            fichaDescripcion.text = detalle.descripcion
        }

    }

    /** Foto de perfil a pantalla completa; un toque la cierra. */
    private fun verFotoPerfil() {
        val url = imagenActual
        if (url.isNullOrBlank()) return
        val vista = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            contentDescription = getString(R.string.ficha_view_photo)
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

    /** Menú del botón de cámara: hacer la foto o buscar una en el dispositivo. */
    private fun abrirMenuFoto() {
        val opciones = arrayOf(
            getString(R.string.ficha_take_photo),
            getString(R.string.ficha_pick_gallery)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.ficha_camera)
            .setItems(opciones) { _, cual ->
                when (cual) {
                    0 -> pedirCamara()
                    1 -> selectorImagenes.launch("image/*")
                }
            }
            .show()
    }

    /** Pide permiso de cámara si hace falta y abre la cámara del sistema. */
    private fun pedirCamara() {
        val concedido = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (concedido) abrirCamara() else permisoCamara.launch(Manifest.permission.CAMERA)
    }

    private fun abrirCamara() {
        val destino = Archivos.nuevoDestino(this, "perfil", "jpg")
        if (destino == null) {
            Toast.makeText(this, R.string.camara_error, Toast.LENGTH_SHORT).show()
            return
        }
        uriFotoPerfil = destino
        runCatching { tomarFoto.launch(destino) }
            .onFailure { Toast.makeText(this, R.string.camara_error, Toast.LENGTH_SHORT).show() }
    }

    /** POST al retrato de la ficha y, si va bien, se repinta la cabecera. */
    private fun subirPerfil(uri: Uri) {
        val id = intent.getStringExtra(EXTRA_ID).orEmpty().trim()
        if (id.isBlank()) {
            Toast.makeText(this, R.string.subida_error, Toast.LENGTH_LONG).show()
            return
        }

        btnCamara.isEnabled = false
        mostrarSubiendo()

        Thread {
            val resultado = runCatching { ApiClient.subirImagen(this, id, uri, perfil = true) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                ocultarSubiendo()
                btnCamara.isEnabled = true
                resultado.onSuccess { imagen ->
                    imagenActual = imagen.url ?: imagenActual
                    pintarEncabezado()
                    Toast.makeText(this, R.string.subida_perfil_ok, Toast.LENGTH_SHORT).show()
                    cargar()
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

    private fun pintarEncabezado() {
        inicial.text = nombreActual.trim().take(1).uppercase()
        nombre.text = nombreActual
        Casas.pintarPildora(casa, casaActual)
        ImageCache.cargar(imagenActual, foto)
    }

    private fun mostrar(estado: Estado) {
        val cargandoAhora = estado == Estado.CARGANDO
        val conAviso = estado == Estado.ERROR || estado == Estado.VACIO
        cargando.visibility = if (cargandoAhora) View.VISIBLE else View.GONE
        puntos.visibility = if (cargandoAhora) View.VISIBLE else View.GONE
        fichaError.visibility = if (conAviso) View.VISIBLE else View.GONE
        fichaError.setTextColor(
            getColor(if (estado == Estado.VACIO) R.color.magic_taupe else R.color.magic_error)
        )
        // Reintentar solo sirve si la consulta falló, no si el personaje no existe.
        fichaReintentar.visibility = if (estado == Estado.ERROR) View.VISIBLE else View.GONE
    }

    /** La API devuelve ISO (1979-09-19); se muestra como 19/09/1979. */
    private fun fecha(valor: String?): String? {
        if (valor.isNullOrBlank()) return null
        return runCatching {
            LocalDate.parse(valor.take(10)).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        }.getOrDefault(valor)
    }

    private fun valor(texto: String?): String =
        if (texto.isNullOrBlank()) getString(R.string.conexion_no_value) else texto
}
