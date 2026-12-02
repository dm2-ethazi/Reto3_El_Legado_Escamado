package com.dm2.anuariomagico

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Estado de la conexión y configuración del cliente HTTP: guarda la dirección
 * de la API y consulta GET /api/v1/health, mostrando carga, error y reintento
 * sin cerrar la app.
 */
class ConexionActivity : BaseScreen() {

    private enum class Estado { SIN_COMPROBAR, COMPROBANDO, CONECTADO, PARCIAL, SIN_RESPUESTA }

    private lateinit var campoUrl: EditText
    private lateinit var errorUrl: TextView
    private lateinit var endpoint: TextView
    private lateinit var punto: View
    private lateinit var cargando: CargandoPuntos
    private lateinit var estado: TextView
    private lateinit var momento: TextView
    private lateinit var detalle: TextView
    private lateinit var version: TextView
    private lateinit var entorno: TextView
    private lateinit var servicios: TextView
    private lateinit var latencia: TextView
    private lateinit var comprobar: TextView

    private var comprobando = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_conexion)
        setupScreen(R.id.navConexion)
        findViewById<TextView>(R.id.appBarTitle).text = getString(R.string.conexion_title)

        campoUrl = findViewById(R.id.campoUrl)
        errorUrl = findViewById(R.id.errorUrl)
        endpoint = findViewById(R.id.endpoint)
        punto = findViewById(R.id.punto)
        cargando = findViewById(R.id.cargando)
        estado = findViewById(R.id.estado)
        momento = findViewById(R.id.momento)
        detalle = findViewById(R.id.detalle)
        version = findViewById(R.id.version)
        entorno = findViewById(R.id.entorno)
        servicios = findViewById(R.id.servicios)
        latencia = findViewById(R.id.latencia)
        comprobar = findViewById(R.id.comprobar)

        campoUrl.setText(Ajustes.apiUrl(this))
        endpoint.text = ApiClient.urlSalud(this)
        comprobar.setOnClickListener { guardarYComprobar() }
        pintar(Estado.SIN_COMPROBAR)
        comprobar()
    }

    /** Valida y guarda la dirección escrita antes de consultar health. */
    private fun guardarYComprobar() {
        val guardada = Ajustes.guardarApiUrl(this, campoUrl.text.toString())
        if (guardada == null) {
            errorUrl.visibility = View.VISIBLE
            errorUrl.text = getString(R.string.conexion_url_invalid)
            pintar(Estado.SIN_COMPROBAR)
            return
        }

        errorUrl.visibility = View.GONE
        campoUrl.setText(guardada)
        campoUrl.clearFocus()
        endpoint.text = ApiClient.urlSalud(this)
        comprobar()
    }

    private fun comprobar() {
        if (comprobando) return
        comprobando = true
        pintar(Estado.COMPROBANDO)

        val inicio = SystemClock.elapsedRealtime()
        Thread {
            val resultado = runCatching { ApiClient.salud(this) }
            val milisegundos = SystemClock.elapsedRealtime() - inicio
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                comprobando = false
                val salud = resultado.getOrNull()
                pintar(
                    when {
                        salud == null -> Estado.SIN_RESPUESTA
                        salud.disponible -> Estado.CONECTADO
                        salud.parcial -> Estado.PARCIAL
                        else -> Estado.SIN_RESPUESTA
                    },
                    milisegundos,
                    resultado
                )
            }
        }.start()
    }

    private fun pintar(
        estadoActual: Estado,
        milisegundos: Long = 0,
        resultado: Result<Salud>? = null
    ) {
        val color = when (estadoActual) {
            Estado.SIN_COMPROBAR -> R.color.magic_taupe
            Estado.COMPROBANDO -> R.color.magic_gold
            Estado.CONECTADO -> R.color.magic_success
            Estado.PARCIAL -> R.color.magic_partial
            Estado.SIN_RESPUESTA -> R.color.magic_error
        }
        val tinte = ContextCompat.getColor(this, color)
        punto.backgroundTintList = ColorStateList.valueOf(tinte)
        estado.setTextColor(tinte)
        // Al comprobar, el punto fijo cede su sitio a los tres puntos en movimiento.
        val comprobandoAhora = estadoActual == Estado.COMPROBANDO
        punto.visibility = if (comprobandoAhora) View.INVISIBLE else View.VISIBLE
        cargando.setColor(ContextCompat.getColor(this, R.color.magic_amber))
        cargando.visibility = if (comprobandoAhora) View.VISIBLE else View.GONE

        estado.text = getString(
            when (estadoActual) {
                Estado.SIN_COMPROBAR -> R.string.conexion_state_unknown
                Estado.COMPROBANDO -> R.string.conexion_state_checking
                Estado.CONECTADO -> R.string.conexion_state_ok
                Estado.PARCIAL -> R.string.conexion_state_partial
                Estado.SIN_RESPUESTA -> R.string.conexion_state_error
            }
        )
        comprobar.isEnabled = estadoActual != Estado.COMPROBANDO
        comprobar.alpha = if (estadoActual == Estado.COMPROBANDO) 0.55f else 1f

        if (estadoActual == Estado.COMPROBANDO) {
            momento.text = ""
            detalle.visibility = View.GONE
            version.text = getString(R.string.conexion_no_value)
            entorno.text = getString(R.string.conexion_no_value)
            servicios.text = getString(R.string.conexion_no_value)
            latencia.text = getString(R.string.conexion_no_value)
            return
        }

        val salud = resultado?.getOrNull()
        val error = resultado?.exceptionOrNull()

        momento.text = hora()
        latencia.text = getString(R.string.conexion_ms, milisegundos)

        if (salud != null) {
            version.text = salud.version ?: getString(R.string.conexion_no_value)
            entorno.text = salud.entorno ?: getString(R.string.conexion_no_value)
            servicios.text = if (salud.servicios.isEmpty()) {
                getString(R.string.conexion_no_value)
            } else {
                getString(
                    R.string.conexion_services_value,
                    salud.servicios.count { it.disponible },
                    salud.servicios.size
                )
            }

            if (estadoActual == Estado.CONECTADO) {
                detalle.visibility = View.GONE
            } else {
                detalle.visibility = View.VISIBLE
                // Con un servicio caído se dicen sus nombres y el resto sigue en pie.
                detalle.text = if (salud.caidos.isEmpty()) {
                    getString(R.string.conexion_state_degraded, salud.estado)
                } else {
                    getString(R.string.conexion_services_down, salud.caidos.joinToString(", "))
                }
            }
        } else {
            version.text = getString(R.string.conexion_no_value)
            entorno.text = getString(R.string.conexion_no_value)
            servicios.text = getString(R.string.conexion_no_value)
            detalle.visibility = View.VISIBLE
            detalle.text = listOfNotNull(
                error?.message,
                getString(R.string.conexion_error_hint)
            ).joinToString("\n")
        }
    }

    private fun hora(): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
}
