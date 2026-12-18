package com.dm2.anuariomagico

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat

/**
 * Tres puntos que laten en cadena mientras la app espera la respuesta de la API.
 * La animación solo corre cuando el View está visible; al ocultarse se detiene.
 */
class CargandoPuntos @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG)
    private val densidad = resources.displayMetrics.density
    private val radio = 4f * densidad
    private val hueco = 5.5f * densidad
    private val salto = 1.6f * densidad

    private var color = ContextCompat.getColor(context, R.color.magic_gold)
    private var fase = 0f

    private val animador = ValueAnimator.ofFloat(0f, 3f).apply {
        duration = 1050L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            fase = it.animatedValue as Float
            invalidate()
        }
    }

    /** Tiñe los tres puntos según el estado: dorado al comprobar, verde o rojo. */
    fun setColor(colorNuevo: Int) {
        if (colorNuevo != color) {
            color = colorNuevo
            invalidate()
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) animador.start() else animador.cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE) animador.start()
    }

    override fun onDetachedFromWindow() {
        animador.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val centroY = height / 2f
        val anchoTotal = radio * 6f + hueco * 2f
        var x = (width - anchoTotal) / 2f + radio

        for (indice in 0 until 3) {
            val pulso = pulso(indice)
            pintura.color = color
            pintura.alpha = (255f * (0.28f + 0.72f * pulso)).toInt()
            canvas.drawCircle(
                x,
                centroY - salto * pulso,
                radio * (0.9f + 0.25f * pulso),
                pintura
            )
            x += radio * 2f + hueco
        }
    }

    /** Onda triangular 0→1→0 que hace que cada punto suba y baje por turnos. */
    private fun pulso(indice: Int): Float {
        val posicion = (fase - indice + 3f) % 3f
        return when {
            posicion < 1f -> posicion
            posicion > 2f -> 3f - posicion
            else -> 0f
        }
    }
}
