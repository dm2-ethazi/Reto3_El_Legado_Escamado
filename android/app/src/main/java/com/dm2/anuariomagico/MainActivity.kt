package com.dm2.anuariomagico

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

class MainActivity : AppCompatActivity() {

    private lateinit var punto: View
    private lateinit var lamina: View
    private lateinit var rotulo: TextView
    private lateinit var cargando: CargandoPuntos
    private lateinit var filete: View
    private lateinit var texto: TextView
    private var comprobando = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(getColor(R.color.magic_brown))
        )
        ocultarBarraNavegacion(this)
        setContentView(R.layout.activity_main)

        val header = findViewById<View>(R.id.headerContent)
        val bottomNav = findViewById<View>(R.id.bottomNav)
        val headerTop = resources.getDimensionPixelSize(R.dimen.hero_header_padding_top)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            header.updatePadding(top = headerTop + bars.top)
            bottomNav.updatePadding(bottom = bars.bottom)
            insets
        }

        punto = findViewById(R.id.connectionDot)
        lamina = findViewById(R.id.connectionPill)
        rotulo = findViewById(R.id.connectionLabel)
        cargando = findViewById(R.id.connectionLoading)
        filete = findViewById(R.id.connectionDivider)
        texto = findViewById(R.id.connectionText)

        findViewById<View>(R.id.connectionIndicator).setOnClickListener {
            startActivity(Intent(this, ConexionActivity::class.java))
        }
        findViewById<View>(R.id.navAlumnado).setOnClickListener {
            startActivity(Intent(this, AlumnadoActivity::class.java))
        }
        findViewById<View>(R.id.navConexion).setOnClickListener {
            startActivity(Intent(this, ConexionActivity::class.java))
        }

        prepararSelectorIdioma()
    }

    /** Desplegable de la portada para cambiar el idioma de toda la app. */
    private fun prepararSelectorIdioma() {
        val selector = findViewById<Spinner>(R.id.languageSpinner)
        val etiquetas = listOf(
            getString(R.string.lang_es),
            getString(R.string.lang_eu),
            getString(R.string.lang_en)
        )
        val adaptador = ArrayAdapter(this, android.R.layout.simple_spinner_item, etiquetas)
        adaptador.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        selector.adapter = adaptador
        selector.setSelection(Idioma.OPCIONES.indexOf(Idioma.actual(this)).coerceAtLeast(0), false)
        selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val elegido = Idioma.OPCIONES[position]
                if (elegido != Idioma.actual(this@MainActivity)) Idioma.aplicar(elegido)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    override fun onResume() {
        super.onResume()
        comprobar()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) ocultarBarraNavegacion(this)
    }

    /** Refleja el estado real de la API en el indicador de la portada. */
    private fun comprobar() {
        if (comprobando) return
        comprobando = true
        pintar(R.color.magic_gold, getString(R.string.connection_checking))

        Thread {
            val salud = runCatching { ApiClient.salud(this) }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                comprobando = false
                when {
                    salud?.disponible == true ->
                        pintar(R.color.magic_success, getString(R.string.connection_online))
                    // health responde 503 cuando se cae un servicio dependiente.
                    salud?.parcial == true ->
                        pintar(R.color.magic_partial, getString(R.string.connection_partial))
                    else ->
                        pintar(R.color.magic_error, getString(R.string.connection_offline))
                }
            }
        }.start()
    }

    private fun pintar(colorRes: Int, etiqueta: String) {
        val color = ContextCompat.getColor(this, colorRes)
        val crema = ContextCompat.getColor(this, R.color.magic_parchment)
        val marron = ContextCompat.getColor(this, R.color.magic_brown)

        // Lámina crema teñida del color del estado, con filete del mismo tono.
        lamina.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 1000f
            setColor(ColorUtils.blendARGB(crema, color, 0.24f))
            setStroke((1.4f * resources.displayMetrics.density).toInt(), color)
        }

        punto.backgroundTintList = ColorStateList.valueOf(color)
        // Mientras animan los tres puntos, el punto fijo deja su hueco libre.
        val comprobando = colorRes == R.color.magic_gold
        punto.visibility = if (comprobando) View.INVISIBLE else View.VISIBLE
        cargando.setColor(if (comprobando) marron else color)
        cargando.visibility = if (comprobando) View.VISIBLE else View.GONE
        rotulo.setTextColor(marron)
        rotulo.alpha = 0.75f
        filete.backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(marron, 90))
        texto.text = etiqueta
        // Sobre el crema dorado el verde/rojo no contrastan; el dorado va en marrón.
        texto.setTextColor(if (colorRes == R.color.magic_gold) marron else color)
    }
}
