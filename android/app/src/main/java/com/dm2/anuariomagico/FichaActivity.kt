package com.dm2.anuariomagico

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Ficha de un personaje. Pinta el resumen que ya trajo el listado y, nada más
 * abrir, consulta GET /api/v1/personajes/{identificador} para mostrar la ficha
 * completa. Si la consulta falla, se puede reintentar sin cerrar la pantalla.
 */
class FichaActivity : BaseScreen() {

    private enum class Estado { CARGANDO, LISTA, ERROR }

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
    private lateinit var fichaRol: TextView
    private lateinit var fichaEspecie: TextView
    private lateinit var fichaGenero: TextView
    private lateinit var fichaNacimiento: TextView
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ficha)
        setupScreen()
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.ficha_title)

        inicial = findViewById(R.id.inicial)
        nombre = findViewById(R.id.nombreFicha)
        casa = findViewById(R.id.casaFicha)
        foto = findViewById(R.id.foto)
        fichaRol = findViewById(R.id.fichaRol)
        fichaEspecie = findViewById(R.id.fichaEspecie)
        fichaGenero = findViewById(R.id.fichaGenero)
        fichaNacimiento = findViewById(R.id.fichaNacimiento)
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
        fichaNacimiento.text = valor(intent.getStringExtra(EXTRA_NACIMIENTO))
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
                    fichaError.text = listOfNotNull(
                        fallo.message,
                        getString(R.string.ficha_error_body, Ajustes.apiUrl(this))
                    ).joinToString("\n")
                    mostrar(Estado.ERROR)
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
        fichaNacimiento.text = valor(fecha(detalle.nacimiento))
        fichaNacionalidad.text = valor(detalle.nacionalidad.joinToString(", "))
        fichaAlias.text = valor(detalle.alias.joinToString(", "))

        if (detalle.descripcion.isNullOrBlank()) {
            bloqueDescripcion.visibility = View.GONE
        } else {
            bloqueDescripcion.visibility = View.VISIBLE
            fichaDescripcion.text = detalle.descripcion
        }
    }

    private fun pintarEncabezado() {
        inicial.text = nombreActual.trim().take(1).uppercase()
        nombre.text = nombreActual
        Casas.pintarPildora(casa, casaActual)
        ImageCache.cargar(imagenActual, foto)
    }

    private fun mostrar(estado: Estado) {
        val cargandoAhora = estado == Estado.CARGANDO
        cargando.visibility = if (cargandoAhora) View.VISIBLE else View.GONE
        puntos.visibility = if (cargandoAhora) View.VISIBLE else View.GONE
        fichaError.visibility = if (estado == Estado.ERROR) View.VISIBLE else View.GONE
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
