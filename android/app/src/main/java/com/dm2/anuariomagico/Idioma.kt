package com.dm2.anuariomagico

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/** Idiomas admitidos: español (por defecto), euskera e inglés. */
object Idioma {
    const val ESPANOL = "es"
    const val EUSKERA = "eu"
    const val INGLES = "en"

    val OPCIONES = listOf(ESPANOL, EUSKERA, INGLES)

    /** Código del idioma que se está viendo en la aplicación. */
    fun actual(contexto: Context): String {
        val codigo = contexto.resources.configuration.locales[0].language
        return if (codigo in OPCIONES) codigo else ESPANOL
    }

    /** Cambia el idioma de toda la app; AppCompat recrea las pantallas abiertas. */
    fun aplicar(codigo: String) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(codigo))
    }
}
