package com.dm2.anuariomagico

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Estado real de la conexión: consulta el listado de la API y muestra endpoint,
 * respuesta HTTP, número de registros y latencia de la última comprobación.
 */
class ConexionActivity : BaseScreen() {

    private enum class Estado { SIN_COMPROBAR, COMPROBANDO, CONECTADO, SIN_RESPUESTA }

    private lateinit var endpoint: TextView
    private lateinit var punto: View
    private lateinit var estado: TextView
    private lateinit var momento: TextView
    private lateinit var detalle: TextView
    private lateinit var respuesta: TextView
    private lateinit var registros: TextView
    private lateinit var latencia: TextView
    private lateinit var ultima: TextView
    private lateinit var comprobar: TextView

    private var comprobando = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_conexion)
        setupScreen(R.id.navConexion)
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.conexion_title)

        endpoint = findViewById(R.id.endpoint)
        punto = findViewById(R.id.punto)
        estado = findViewById(R.id.estado)
        momento = findViewById(R.id.momento)
        detalle = findViewById(R.id.detalle)
        respuesta = findViewById(R.id.respuesta)
        registros = findViewById(R.id.registros)
        latencia = findViewById(R.id.latencia)
        ultima = findViewById(R.id.ultima)
        comprobar = findViewById(R.id.comprobar)

        endpoint.text = PersonajesApi.URL_LISTADO
        comprobar.setOnClickListener { comprobar() }
        pintar(Estado.SIN_COMPROBAR)
        comprobar()
    }

    private fun comprobar() {
        if (comprobando) return
        comprobando = true
        pintar(Estado.COMPROBANDO)

        val inicio = SystemClock.elapsedRealtime()
        Thread {
            val resultado = runCatching { PersonajesApi.listado() }
            val milisegundos = SystemClock.elapsedRealtime() - inicio
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                comprobando = false
                val correcta = resultado.isSuccess
                pintar(if (correcta) Estado.CONECTADO else Estado.SIN_RESPUESTA, milisegundos, resultado)
            }
        }.start()
    }

    private fun pintar(
        estadoActual: Estado,
        milisegundos: Long = 0,
        resultado: Result<List<Personaje>>? = null
    ) {
        val color = when (estadoActual) {
            Estado.SIN_COMPROBAR -> R.color.magic_taupe
            Estado.COMPROBANDO -> R.color.magic_gold
            Estado.CONECTADO -> R.color.magic_success
            Estado.SIN_RESPUESTA -> R.color.magic_error
        }
        val tinte = ContextCompat.getColor(this, color)
        punto.backgroundTintList = ColorStateList.valueOf(tinte)
        estado.setTextColor(tinte)

        estado.text = getString(
            when (estadoActual) {
                Estado.SIN_COMPROBAR -> R.string.conexion_state_unknown
                Estado.COMPROBANDO -> R.string.conexion_state_checking
                Estado.CONECTADO -> R.string.conexion_state_ok
                Estado.SIN_RESPUESTA -> R.string.conexion_state_error
            }
        )
        comprobar.isEnabled = estadoActual != Estado.COMPROBANDO
        comprobar.alpha = if (estadoActual == Estado.COMPROBANDO) 0.55f else 1f

        if (estadoActual == Estado.COMPROBANDO) {
            momento.text = ""
            detalle.visibility = View.GONE
            respuesta.text = getString(R.string.conexion_no_value)
            registros.text = getString(R.string.conexion_no_value)
            latencia.text = getString(R.string.conexion_no_value)
            ultima.text = getString(R.string.conexion_no_value)
            return
        }

        val ahora = hora()
        momento.text = ahora
        ultima.text = ahora
        latencia.text = getString(R.string.conexion_ms, milisegundos)

        val datos = resultado?.getOrNull()
        if (datos != null) {
            respuesta.text = getString(R.string.conexion_http_ok)
            registros.text = datos.size.toString()
            detalle.visibility = View.GONE
        } else {
            respuesta.text = getString(R.string.conexion_no_value)
            registros.text = getString(R.string.conexion_no_value)
            detalle.visibility = View.VISIBLE
            detalle.text = resultado?.exceptionOrNull()?.message
                ?: getString(R.string.conexion_state_error)
        }
    }

    private fun hora(): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
}
