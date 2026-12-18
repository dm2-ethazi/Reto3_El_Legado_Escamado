package com.dm2.anuariomagico

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.core.widget.ImageViewCompat

/** Oculta la barra de navegación del sistema; se muestra al deslizar desde el borde. */
fun ocultarBarraNavegacion(activity: Activity) {
    val control = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    control.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    control.hide(WindowInsetsCompat.Type.navigationBars())
}

/** Base de las pantallas con barra superior y barra de navegación. */
abstract class BaseScreen : AppCompatActivity() {

    protected fun setupScreen(navActivo: Int? = null) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(ContextCompat.getColor(this, R.color.magic_brown))
        )
        ocultarBarraNavegacion(this)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            findViewById<View>(R.id.appBar)?.updatePadding(top = barras.top)
            findViewById<View>(R.id.bottomNav)?.updatePadding(bottom = barras.bottom)
            insets
        }

        findViewById<View>(R.id.btnBack)?.setOnClickListener { finish() }
        // Botón de idioma de la barra superior: está en todas las pantallas interiores.
        findViewById<Spinner>(R.id.languageSpinner)?.let {
            Idioma.configurarSelector(this, it, compacto = true)
        }
        conectarNav(navActivo)
    }

    private var dialogoSubida: AlertDialog? = null

    /** Diálogo bloqueante con rueda mientras se sube una imagen a la API. */
    protected fun mostrarSubiendo() {
        ocultarSubiendo()
        val vista = layoutInflater.inflate(R.layout.dialog_subiendo, null)
        val dialogo = AlertDialog.Builder(this)
            .setView(vista)
            .setCancelable(false)
            .create()
        dialogo.show()
        dialogo.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogoSubida = dialogo
    }

    /** Cierra el diálogo de subida si sigue abierto. */
    protected fun ocultarSubiendo() {
        dialogoSubida?.dismiss()
        dialogoSubida = null
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) ocultarBarraNavegacion(this)
    }

    override fun onDestroy() {
        ocultarSubiendo()
        super.onDestroy()
    }

    private fun conectarNav(navActivo: Int?) {
        val inicio = findViewById<View>(R.id.navHome)
        val alumnado = findViewById<View>(R.id.navAlumnado)
        if (inicio == null || alumnado == null) return

        inicio.setOnClickListener {
            if (navActivo != R.id.navHome) {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
        }
        alumnado.setOnClickListener {
            if (navActivo != R.id.navAlumnado) {
                startActivity(Intent(this, AlumnadoActivity::class.java))
            }
        }
        findViewById<View>(R.id.navConexion)?.setOnClickListener {
            if (navActivo != R.id.navConexion) {
                startActivity(Intent(this, ConexionActivity::class.java))
            }
        }

        pintarNav(R.id.navHomeIcon, R.id.navHomeLabel, navActivo == R.id.navHome)
        pintarNav(R.id.navAlumnadoIcon, R.id.navAlumnadoLabel, navActivo == R.id.navAlumnado)
        pintarNav(R.id.navConexionIcon, R.id.navConexionLabel, navActivo == R.id.navConexion)
    }

    private fun pintarNav(idIcono: Int, idEtiqueta: Int, activo: Boolean) {
        val color = ContextCompat.getColor(this, if (activo) R.color.magic_gold else R.color.magic_nav_label)
        findViewById<ImageView>(idIcono)?.let { ImageViewCompat.setImageTintList(it, ColorStateList.valueOf(color)) }
        findViewById<TextView>(idEtiqueta)?.setTextColor(color)
    }
}
