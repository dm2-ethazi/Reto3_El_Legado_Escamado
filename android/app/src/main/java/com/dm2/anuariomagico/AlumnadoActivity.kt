package com.dm2.anuariomagico

import android.os.Bundle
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
 * Listado de alumnado: consulta GET /api/v1/personajes y pinta con RecyclerView
 * exactamente los personajes que devuelve la API.
 */
class AlumnadoActivity : BaseScreen() {

    private enum class Estado { CARGANDO, LISTA, VACIO, SIN_COINCIDENCIAS, ERROR }

    private lateinit var adapter: AlumnoAdapter
    private lateinit var lista: RecyclerView
    private lateinit var filtros: LinearLayout
    private lateinit var estados: View
    private lateinit var progreso: ProgressBar
    private lateinit var estadoTitulo: TextView
    private lateinit var estadoTexto: TextView
    private lateinit var reintentar: TextView
    private lateinit var actualizar: ImageButton

    private val alumnos = ArrayList<Personaje>()
    private var casaSeleccionada: String? = null
    private var consulta: String = ""
    private var cargando = false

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

        reintentar.setOnClickListener { cargar() }
        actualizar = findViewById(R.id.btnRefresh)
        actualizar.visibility = View.VISIBLE
        actualizar.setOnClickListener { cargar() }

        val busqueda = findViewById<EditText>(R.id.busqueda)
        busqueda.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                consulta = s?.toString().orEmpty()
                aplicarFiltro()
            }
        })
        busqueda.setOnEditorActionListener { _, accion, _ ->
            if (accion == EditorInfo.IME_ACTION_SEARCH) {
                busqueda.clearFocus()
                true
            } else false
        }

        cargar()
    }

    private fun cargar() {
        if (cargando) return
        cargando = true
        mostrarEstado(Estado.CARGANDO)

        Thread {
            val resultado = runCatching { ApiClient.listado(this) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                cargando = false
                resultado.onSuccess { recibidos ->
                    alumnos.clear()
                    alumnos.addAll(recibidos)
                    construirFiltros()
                    aplicarFiltro()
                }.onFailure {
                    alumnos.clear()
                    adapter.submit(emptyList())
                    filtros.removeAllViews()
                    mostrarEstado(Estado.ERROR)
                }
            }
        }.start()
    }

    private fun construirFiltros() {
        filtros.removeAllViews()
        val casas = listOf<String?>(null) + alumnos.mapNotNull { it.casa }.distinct().sorted()
        casas.forEach { casa ->
            val chip = TextView(this).apply {
                text = casa ?: getString(R.string.alumnado_all)
                textSize = 12f
                includeFontPadding = false
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setTextColor(ContextCompat.getColor(this@AlumnadoActivity, if (casa == casaSeleccionada) R.color.magic_carbon else R.color.magic_brown))
                background = ContextCompat.getDrawable(
                    this@AlumnadoActivity,
                    if (casa == casaSeleccionada) R.drawable.bg_chip_selected else R.drawable.bg_chip
                )
                setOnClickListener {
                    casaSeleccionada = casa
                    construirFiltros()
                    aplicarFiltro()
                }
            }
            filtros.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
    }

    private fun aplicarFiltro() {
        val buscado = Texto.normalizar(consulta)
        val visibles = alumnos.filter { alumno ->
            val coincideCasa = casaSeleccionada == null || alumno.casa == casaSeleccionada
            val coincideTexto = buscado.isEmpty() ||
                Texto.normalizar(alumno.nombre).contains(buscado) ||
                Texto.normalizar(alumno.rol.orEmpty()).contains(buscado)
            coincideCasa && coincideTexto
        }

        adapter.submit(visibles)
        when {
            alumnos.isEmpty() -> mostrarEstado(Estado.VACIO)
            visibles.isEmpty() -> mostrarEstado(Estado.SIN_COINCIDENCIAS)
            else -> mostrarEstado(Estado.LISTA)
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
