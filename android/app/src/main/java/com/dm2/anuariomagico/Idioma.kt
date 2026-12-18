package com.dm2.anuariomagico

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat

/** Idiomas admitidos: español (por defecto), euskera e inglés. */
object Idioma {
    const val ESPANOL = "es"
    const val EUSKERA = "eu"
    const val INGLES = "en"

    val OPCIONES = listOf(ESPANOL, EUSKERA, INGLES)

    /** Códigos cortos que se ven en el botón de idioma de la barra superior. */
    private val CODIGOS = listOf("ES", "EU", "EN")

    /** Código del idioma que se está viendo en la aplicación. */
    fun actual(contexto: Context): String {
        val codigo = contexto.resources.configuration.locales[0].language
        return if (codigo in OPCIONES) codigo else ESPANOL
    }

    /** Cambia el idioma de toda la app; AppCompat recrea las pantallas abiertas. */
    fun aplicar(codigo: String) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(codigo))
    }

    /**
     * Prepara un desplegable de idioma. En modo [compacto] el botón muestra solo
     * el código («ES», «EU», «EN») para caber en la barra superior; la lista
     * desplegable muestra siempre los nombres completos.
     */
    fun configurarSelector(actividad: AppCompatActivity, selector: Spinner, compacto: Boolean = false) {
        val etiquetas = OPCIONES.map { codigo ->
            actividad.getString(
                when (codigo) {
                    EUSKERA -> R.string.lang_eu
                    INGLES -> R.string.lang_en
                    else -> R.string.lang_es
                }
            )
        }
        val adaptador = object : ArrayAdapter<String>(
            actividad,
            android.R.layout.simple_spinner_item,
            etiquetas
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val vista = (convertView as? TextView) ?: TextView(actividad).apply {
                    setTextColor(ContextCompat.getColor(actividad, R.color.magic_brown))
                    textSize = if (compacto) 13f else 14f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setPadding(dp(actividad, if (compacto) 10 else 16), dp(actividad, 8), dp(actividad, if (compacto) 10 else 16), dp(actividad, 8))
                }
                val nombre = if (compacto) CODIGOS[position] else etiquetas[position]
                vista.text = "$nombre ▾"
                return vista
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val vista = super.getDropDownView(position, convertView, parent) as TextView
                vista.text = etiquetas[position]
                vista.setTextColor(ContextCompat.getColor(actividad, R.color.magic_carbon))
                vista.setPadding(dp(actividad, 18), dp(actividad, 12), dp(actividad, 18), dp(actividad, 12))
                return vista
            }
        }
        adaptador.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        selector.adapter = adaptador
        // Se marca la opción antes de escuchar: así no se vuelve a aplicar el idioma.
        selector.setSelection(OPCIONES.indexOf(actual(actividad)).coerceAtLeast(0), false)
        selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val elegido = OPCIONES[position]
                if (elegido != actual(actividad)) aplicar(elegido)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun dp(contexto: Context, valor: Int): Int =
        (valor * contexto.resources.displayMetrics.density).toInt()
}
