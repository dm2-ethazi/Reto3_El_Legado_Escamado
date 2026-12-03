package com.dm2.anuariomagico

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Listado de alumnado paginado contra la API: pide la página siguiente al
 * llegar al final y deja la búsqueda y el filtro de casa al servidor, para no
 * descargar todas las fichas de golpe.
 */
class AlumnadoActivity : BaseScreen() {

    private enum class Estado { CARGANDO, LISTA, VACIO, SIN_COINCIDENCIAS, ERROR }

    companion object {
        /** Casas del enumerado `casa` de la API. */
        private val CASAS = listOf("Gryffindor", "Hufflepuff", "Ravenclaw", "Slytherin")
    }

    private lateinit var adapter: AlumnoAdapter
    private lateinit var lista: RecyclerView
    private lateinit var filtros: LinearLayout
    private lateinit var estados: View
    private lateinit var progreso: ProgressBar
    private lateinit var estadoTitulo: TextView
    private lateinit var estadoTexto: TextView
    private lateinit var reintentar: TextView
    private lateinit var actualizar: ImageButton
    private lateinit var resumen: TextView

    private val alumnos = ArrayList<Personaje>()
    private var casaSeleccionada: String? = null
    private var consulta = ""
    private var pagina = 0
    private var total = 0
    private var totalPaginas = 0
    private var cargando = false

    /** Cambia al recargar para descartar respuestas de una consulta anterior. */
    private var generacion = 0

    /** La búsqueda espera a que se deje de escribir para no pedir por cada tecla. */
    private val espera = Handler(Looper.getMainLooper())
    private val lanzarBusqueda = Runnable { recargar() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alumnado)
        setupScreen(R.id.navAlumnado)
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.alumnado_title)

        adapter = AlumnoAdapter { abrirFicha(it) }
        lista = findViewById(R.id.lista)
        lista.layoutManager = LinearLayoutManager(this)
        lista.adapter = adapter
        lista.addItemDecoration(SeparadorFilas(this))
        lista.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recicla: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || cargando || adapter.itemCount == 0) return
                val gestor = recicla.layoutManager as? LinearLayoutManager ?: return
                if (gestor.findLastVisibleItemPosition() >= adapter.itemCount - 4) {
                    cargarSiguiente()
                }
            }
        })

        filtros = findViewById(R.id.filtros)
        estados = findViewById(R.id.estado)
        progreso = findViewById(R.id.progreso)
        estadoTitulo = findViewById(R.id.estadoTitulo)
        estadoTexto = findViewById(R.id.estadoTexto)
        reintentar = findViewById(R.id.reintentar)
        resumen = findViewById(R.id.resumen)

        reintentar.setOnClickListener { recargar() }
        actualizar = findViewById(R.id.btnRefresh)
        actualizar.visibility = View.VISIBLE
        actualizar.setOnClickListener { recargar() }

        val busqueda = findViewById<EditText>(R.id.busqueda)
        busqueda.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                consulta = s?.toString().orEmpty()
                espera.removeCallbacks(lanzarBusqueda)
                espera.postDelayed(lanzarBusqueda, 350)
            }
        })
        busqueda.setOnEditorActionListener { _, accion, _ ->
            if (accion == EditorInfo.IME_ACTION_SEARCH) {
                busqueda.clearFocus()
                true
            } else false
        }

        construirFiltros()
        recargar()
    }

    override fun onDestroy() {
        espera.removeCallbacks(lanzarBusqueda)
        super.onDestroy()
    }

    /** Chips de casa: la API solo acepta las cuatro casas de Hogwarts. */
    private fun construirFiltros() {
        filtros.removeAllViews()
        val casas = listOf<String?>(null) + CASAS
        casas.forEach { casa ->
            val chip = TextView(this).apply {
                text = casa ?: getString(R.string.alumnado_all)
                textSize = 12f
                includeFontPadding = false
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setTextColor(
                    ContextCompat.getColor(
                        this@AlumnadoActivity,
                        if (casa == casaSeleccionada) R.color.magic_carbon else R.color.magic_brown
                    )
                )
                background = ContextCompat.getDrawable(
                    this@AlumnadoActivity,
                    if (casa == casaSeleccionada) R.drawable.bg_chip_selected else R.drawable.bg_chip
                )
                setOnClickListener {
                    if (casaSeleccionada == casa) return@setOnClickListener
                    casaSeleccionada = casa
                    construirFiltros()
                    recargar()
                }
            }
            filtros.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
    }

    /** Vuelve a empezar desde la primera página (texto, casa o Reintentar). */
    private fun recargar() {
        espera.removeCallbacks(lanzarBusqueda)
        generacion++
        cargando = false
        pagina = 0
        total = 0
        totalPaginas = 0
        alumnos.clear()
        adapter.submit(emptyList())
        resumen.visibility = View.GONE
        cargarSiguiente()
    }

    /**
     * Pide la página siguiente. Con texto de búsqueda, la API devuelve todas las
     * coincidencias de nombre y alias de una vez, así que no hay más páginas.
     */
    private fun cargarSiguiente() {
        if (cargando) return
        if (pagina > 0 && pagina >= totalPaginas) return

        cargando = true
        val actual = generacion
        val texto = consulta.trim()
        val casa = casaSeleccionada
        val siguiente = pagina + 1
        val primera = pagina == 0

        if (primera) mostrarEstado(Estado.CARGANDO) else pintarCargando()

        Thread {
            val resultado = runCatching { ApiClient.paginaListado(this, texto, casa, siguiente) }
            runOnUiThread {
                if (actual != generacion || isFinishing || isDestroyed) return@runOnUiThread
                cargando = false
                resultado.onSuccess { datos ->
                    pagina = datos.pagina
                    total = datos.total
                    totalPaginas = datos.totalPaginas
                    if (primera) adapter.submit(datos.items) else adapter.agregar(datos.items)
                    alumnos.addAll(datos.items)
                    aplicarFiltro()
                }.onFailure {
                    if (primera) {
                        alumnos.clear()
                        adapter.submit(emptyList())
                        mostrarEstado(Estado.ERROR)
                    } else {
                        // Se conserva lo cargado y se deja reintentar esa página.
                        pintarErrorPie()
                    }
                }
            }
        }.start()
    }

    private fun aplicarFiltro() {
        val filtrando = consulta.isNotBlank() || casaSeleccionada != null
        when {
            alumnos.isEmpty() && filtrando -> mostrarEstado(Estado.SIN_COINCIDENCIAS)
            alumnos.isEmpty() -> mostrarEstado(Estado.VACIO)
            else -> {
                mostrarEstado(Estado.LISTA)
                pintarResumen()
            }
        }
    }

    private fun pintarResumen() {
        resumen.setOnClickListener(null)
        resumen.visibility = View.VISIBLE
        resumen.text = when {
            consulta.isNotBlank() -> getString(R.string.alumnado_matches, alumnos.size)
            pagina >= totalPaginas -> getString(R.string.alumnado_count_all, total)
            else -> getString(R.string.alumnado_count, alumnos.size, total)
        }
    }

    private fun pintarCargando() {
        resumen.setOnClickListener(null)
        resumen.visibility = View.VISIBLE
        resumen.text = getString(R.string.alumnado_more_loading, alumnos.size, total)
    }

    private fun pintarErrorPie() {
        resumen.visibility = View.VISIBLE
        resumen.text = getString(R.string.alumnado_more_error)
        resumen.setOnClickListener { cargarSiguiente() }
    }

    private fun mostrarEstado(estado: Estado) {
        val conAviso = estado != Estado.LISTA
        estados.visibility = if (conAviso) View.VISIBLE else View.GONE
        lista.visibility = if (conAviso) View.GONE else View.VISIBLE
        progreso.visibility = if (estado == Estado.CARGANDO) View.VISIBLE else View.GONE
        reintentar.visibility = if (estado == Estado.ERROR) View.VISIBLE else View.GONE
        actualizar.isEnabled = estado != Estado.CARGANDO
        actualizar.alpha = if (estado == Estado.CARGANDO) 0.55f else 1f
        if (conAviso) resumen.visibility = View.GONE

        when (estado) {
            Estado.CARGANDO -> {
                estadoTitulo.text = getString(R.string.alumnado_loading)
                estadoTexto.text = ApiClient.urlPersonajes(this)
            }
            Estado.VACIO -> {
                estadoTitulo.text = getString(R.string.alumnado_empty_title)
                estadoTexto.text = getString(R.string.alumnado_empty_body)
            }
            Estado.SIN_COINCIDENCIAS -> {
                estadoTitulo.text = getString(R.string.alumnado_no_match_title)
                estadoTexto.text = getString(R.string.alumnado_no_match_body)
            }
            Estado.ERROR -> {
                estadoTitulo.text = getString(R.string.alumnado_error_title)
                estadoTexto.text = getString(R.string.alumnado_error_body, Ajustes.apiUrl(this))
            }
            Estado.LISTA -> Unit
        }
    }

    private fun abrirFicha(alumno: Personaje) =
        startActivity(FichaActivity.intent(this, alumno))

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()
}
