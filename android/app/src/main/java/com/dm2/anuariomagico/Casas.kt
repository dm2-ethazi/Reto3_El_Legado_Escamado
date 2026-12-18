package com.dm2.anuariomagico

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import androidx.core.content.ContextCompat

/** Color de la casa según el nombre recibido; si es desconocida, se reparte por hash. */
object Casas {

    private val conocidas = mapOf(
        "roble" to R.color.magic_success,
        "alamo" to R.color.magic_error,
        "sicomoro" to R.color.magic_blue,
        "ambar" to R.color.magic_amber
    )

    private val reserva = listOf(
        R.color.magic_success,
        R.color.magic_error,
        R.color.magic_blue,
        R.color.magic_amber,
        R.color.magic_gold,
        R.color.magic_taupe
    )

    fun colorRes(casa: String?): Int {
        val clave = Texto.normalizar(casa ?: "")
        conocidas[clave]?.let { return it }
        return reserva[Math.floorMod(clave.hashCode(), reserva.size)]
    }

    /**
     * Píldora pequeña con relleno tenue y contorno del color de la casa. La
     * casa es un campo opcional: si falta, se dice «Sin casa» en vez de dejar
     * el hueco vacío.
     */
    fun pintarPildora(pildora: TextView, casa: String?) {
        if (casa.isNullOrBlank()) {
            pintar(pildora, pildora.context.getString(R.string.alumnado_no_house), R.color.magic_taupe)
            return
        }
        pintar(pildora, casa, colorRes(casa))
    }

    private fun pintar(pildora: TextView, texto: String, tono: Int) {
        val contexto = pildora.context
        pildora.visibility = TextView.VISIBLE
        pildora.text = texto

        val color = ContextCompat.getColor(contexto, tono)
        val densidad = contexto.resources.displayMetrics.density
        val relleno = (color and 0x00FFFFFF) or 0x1A000000

        pildora.background = GradientDrawable().apply {
            cornerRadius = 6f * densidad
            setColor(relleno)
            setStroke((0.9f * densidad).toInt().coerceAtLeast(1), color)
        }
        pildora.setTextColor(color)
    }
}
