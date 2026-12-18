package com.dm2.anuariomagico

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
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
 * Listado de alumnado paginado contra la API: cada página trae sus fichas y se
 * cambia con Anterior/Siguiente, sin ir acumulando lo ya visto al bajar. La
 * búsqueda y el filtro de casa se resuelven en el servidor.
 */
class AlumnadoActivity : BaseScreen() {

    private enum class Estado { CARGANDO, LISTA, VACIO, SIN_COINCIDENCIAS, ERROR }

    companion object {
        /** Casas del enumerado `casa` de la API. */
        private val CASAS = listOf("Gryffindor", "Hufflepuff", "Ravenclaw", "Slytherin")

        /** Claves para recuperar búsqueda, filtro y página tras girar la pantalla. */
        private const val ESTADO_CONSULTA = "alumnado_consulta"
        private const val ESTADO_CASA = "alumnado_casa"
        private const val ESTADO_PAGINA = "alumnado_pagina"
        private const val ESTADO_SCROLL = "alumnado_scroll"
        private const val ESTADO_OFFSET = "alumnado_offset"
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
    private lateinit var paginado: View
    private lateinit var paginaAnterior: TextView
    private lateinit var paginaActual: TextView
    private lateinit var paginaSiguiente: TextView

    private val alumnos = ArrayList<Personaje>()
    private var casaSeleccionada: String? = null
    private var consulta = ""
    private var pagina = 1
    private var total = 0
    private var totalPaginas = 0
    private var cargando = false

    /** Estado de la búsqueda por texto; se conserva mientras no se recargue. */
    private var busqueda: ApiClient.Busqueda? = null

    /** Cambia al recargar para descartar respuestas de una consulta anterior. */
    private var generacion = 0

    /** Posición de la lista a recuperar tras girar la pantalla. */
    private var scrollPendiente: Int? = null
    private var offsetPendiente = 0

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

        filtros = findViewById(R.id.filtros)
        estados = findViewById(R.id.estado)
        progreso = findViewById(R.id.progreso)
        estadoTitulo = findViewById(R.id.estadoTitulo)
        estadoTexto = findViewById(R.id.estadoTexto)
        reintentar = findViewById(R.id.reintentar)
        resumen = findViewById(R.id.resumen)
        paginado = findViewById(R.id.paginado)
        paginaAnterior = findViewById(R.id.paginaAnterior)
        paginaActual = findViewById(R.id.paginaActual)
        paginaSiguiente = findViewById(R.id.paginaSiguiente)

        reintentar.setOnClickListener { cargar(pagina) }
        actualizar = findViewById(R.id.btnRefresh)
        actualizar.visibility = View.VISIBLE
        actualizar.setOnClickListener { recargar() }

        paginaAnterior.setOnClickListener { cargar(pagina - 1) }
        paginaSiguiente.setOnClickListener { cargar(pagina + 1) }

        // Al girar se conserva la búsqueda, la casa y la página; el texto del
        // campo se repone a mano para que el vigilante no recargue la página 1.
        if (savedInstanceState != null) {
            consulta = savedInstanceState.getString(ESTADO_CONSULTA, "").orEmpty()
            casaSeleccionada = savedInstanceState.getString(ESTADO_CASA)
            pagina = savedInstanceState.getInt(ESTADO_PAGINA, 1).coerceAtLeast(1)
            val pos = savedInstanceState.getInt(ESTADO_SCROLL, 0)
            if (pos > 0) {
                scrollPendiente = pos
                offsetPendiente = savedInstanceState.getInt(ESTADO_OFFSET, 0)
            }
        }

        val campoBusqueda = findViewById<EditText>(R.id.busqueda)
        campoBusqueda.isSaveEnabled = false
        if (consulta.isNotEmpty()) {
            campoBusqueda.setText(consulta)
            campoBusqueda.setSelection(consulta.length)
        }
        campoBusqueda.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                consulta = s?.toString().orEmpty()
                espera.removeCallbacks(lanzarBusqueda)
                espera.postDelayed(lanzarBusqueda, 350)
            }
        })
        campoBusqueda.setOnEditorActionListener { _, accion, _ ->
            if (accion == EditorInfo.IME_ACTION_SEARCH) {
                campoBusqueda.clearFocus()
                true
            } else false
        }

        construirFiltros()
        if (savedInstanceState != null && pagina > 1) {
            busqueda = if (consulta.isBlank()) {
                null
            } else {
                ApiClient.Busqueda(this, consulta.trim(), casaSeleccionada)
            }
            cargar(pagina)
        } else {
            recargar()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(ESTADO_CONSULTA, consulta)
        outState.putString(ESTADO_CASA, casaSeleccionada)
        outState.putInt(ESTADO_PAGINA, pagina)
        val gestor = lista.layoutManager as? LinearLayoutManager
        val pos = gestor?.findFirstVisibleItemPosition() ?: -1
        if (pos >= 0) {
            outState.putInt(ESTADO_SCROLL, pos)
            outState.putInt(ESTADO_OFFSET, gestor?.findViewByPosition(pos)?.top ?: 0)
        }
    }

    override fun onDestroy() {
        espera.removeCallbacks(lanzarBusqueda)
        super.onDestroy()
    }

    /** Chips de casa: la API solo acepta las cuatro casas de Hogwarts. */
    private fun construirFiltros() {
        filtros.removeAllViews()
        val casas = listOf<String?>(null) + CASAS
        val vertical = filtros.orientation == LinearLayout.VERTICAL
        val anchoDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
        val grande = anchoDp >= 600f
        casas.forEach { casa ->
            val chip = TextView(this).apply {
                text = casa ?: getString(R.string.alumnado_all)
                textSize = if (grande) 15f else 12f
                includeFontPadding = false
                setPadding(
                    if (grande) dp(18) else dp(14),
                    if (grande) dp(12) else dp(7),
                    if (grande) dp(18) else dp(14),
                    if (grande) dp(12) else dp(7)
                )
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
                // En vertical ocupan toda la columna y miden 48 dp de alto.
                if (vertical) LinearLayout.LayoutParams.MATCH_PARENT
                else LinearLayout.LayoutParams.WRAP_CONTENT,
                if (vertical) dp(48) else LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (vertical) {
                    gravity = Gravity.CENTER
                    bottomMargin = dp(8)
                } else {
                    marginEnd = dp(8)
                }
            })
        }
    }

    /** Vuelve a la primera página (texto, casa o Actualizar). */
    private fun recargar() {
        espera.removeCallbacks(lanzarBusqueda)
        generacion++
        cargando = false
        pagina = 1
        total = 0
        totalPaginas = 0
        busqueda = if (consulta.isBlank()) {
            null
        } else {
            ApiClient.Busqueda(this, consulta.trim(), casaSeleccionada)
        }
        alumnos.clear()
        adapter.submit(emptyList())
        resumen.visibility = View.GONE
        paginado.visibility = View.GONE
        cargar(1)
    }

    /**
     * Pide la página [destino] y sustituye la que hubiera. Sin texto pagina
     * directamente la API; con texto se unen las páginas de nombre y alias sin
     * repetir fichas.
     */
    private fun cargar(destino: Int) {
        if (cargando || destino < 1) return
        if (busqueda == null && totalPaginas > 0 && destino > totalPaginas) return

        cargando = true
        val actual = generacion
        val casa = casaSeleccionada
        val buscando = busqueda

        mostrarEstado(Estado.CARGANDO)

        Thread {
            val resultado = runCatching {
                if (buscando == null) {
                    ApiClient.paginaListado(this, casa, destino)
                } else {
                    PaginaPersonajes(
                        buscando.pagina(destino, ApiClient.TAMANO_PAGINA),
                        destino,
                        0,
                        0
                    )
                }
            }
            runOnUiThread {
                if (actual != generacion || isFinishing || isDestroyed) return@runOnUiThread
                cargando = false
                resultado.onSuccess { datos ->
                    pagina = destino
                    total = datos.total
                    totalPaginas =
                        if (buscando == null) datos.totalPaginas else buscando.totalPaginas()
                    alumnos.clear()
                    alumnos.addAll(datos.items)
                    adapter.submit(datos.items)
                    val posPendiente = scrollPendiente
                    if (posPendiente != null) {
                        scrollPendiente = null
                        (lista.layoutManager as? LinearLayoutManager)
                            ?.scrollToPositionWithOffset(posPendiente, offsetPendiente)
                    } else {
                        lista.scrollToPosition(0)
                    }
                    aplicarFiltro()
                }.onFailure {
                    pagina = destino
                    alumnos.clear()
                    adapter.submit(emptyList())
                    mostrarEstado(Estado.ERROR)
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
                pintarPaginado()
                pintarResumen()
            }
        }
    }

    /** En qué página estamos y a cuáles se puede ir desde ella. */
    private fun pintarPaginado() {
        val buscando = busqueda
        val fin = if (buscando == null) pagina >= totalPaginas else buscando.terminada()

        paginado.visibility = View.VISIBLE
        paginaActual.text = if (buscando == null || fin) {
            getString(R.string.alumnado_page_count, pagina, maxOf(totalPaginas, pagina))
        } else {
            // En la búsqueda el total no se conoce hasta llegar a la última página.
            getString(R.string.alumnado_page_single, pagina)
        }
        pintarPaso(paginaAnterior, pagina > 1)
        pintarPaso(paginaSiguiente, !fin)
    }

    private fun pintarPaso(paso: TextView, activo: Boolean) {
        paso.isEnabled = activo
        paso.alpha = if (activo) 1f else 0.4f
    }

    /** Total de fichas del filtro; en la búsqueda solo cuando ya no queda más. */
    private fun pintarResumen() {
        val buscando = busqueda
        val oculto = buscando != null && !buscando.terminada()
        resumen.visibility = if (oculto) View.GONE else View.VISIBLE
        resumen.text = if (buscando != null) {
            getString(R.string.alumnado_matches, buscando.total())
        } else {
            getString(R.string.alumnado_count_all, total)
        }
    }

    private fun mostrarEstado(estado: Estado) {
        val conAviso = estado != Estado.LISTA
        estados.visibility = if (conAviso) View.VISIBLE else View.GONE
        lista.visibility = if (conAviso) View.GONE else View.VISIBLE
        progreso.visibility = if (estado == Estado.CARGANDO) View.VISIBLE else View.GONE
        reintentar.visibility = if (estado == Estado.ERROR) View.VISIBLE else View.GONE
        actualizar.isEnabled = estado != Estado.CARGANDO
        actualizar.alpha = if (estado == Estado.CARGANDO) 0.55f else 1f
        if (conAviso) {
            resumen.visibility = View.GONE
            paginado.visibility = View.GONE
        }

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
