package com.dm2.anuariomagico

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

/** Lista de alumnos: pinta tantas filas como personajes entregue la API. */
class AlumnoAdapter(
    private val alSeleccionar: (Personaje) -> Unit = {}
) : RecyclerView.Adapter<AlumnoAdapter.Fila>() {

    private val alumnos = ArrayList<Personaje>()

    fun submit(lista: List<Personaje>) {
        alumnos.clear()
        alumnos.addAll(lista)
        notifyDataSetChanged()
    }

    /** Añade la página siguiente sin repintar las filas que ya estaban. */
    fun agregar(lista: List<Personaje>) {
        if (lista.isEmpty()) return
        val desde = alumnos.size
        alumnos.addAll(lista)
        notifyItemRangeInserted(desde, lista.size)
    }

    override fun getItemCount(): Int = alumnos.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Fila {
        val vista = LayoutInflater.from(parent.context).inflate(R.layout.item_alumno, parent, false)
        return Fila(vista)
    }

    override fun onBindViewHolder(holder: Fila, position: Int) =
        holder.bind(alumnos[position], alSeleccionar)

    class Fila(vista: View) : RecyclerView.ViewHolder(vista) {
        private val inicial: TextView = vista.findViewById(R.id.inicial)
        private val foto: ImageView = vista.findViewById(R.id.foto)
        private val nombre: TextView = vista.findViewById(R.id.nombre)
        private val casa: TextView = vista.findViewById(R.id.casa)

        fun bind(alumno: Personaje, alSeleccionar: (Personaje) -> Unit) {
            nombre.text = alumno.nombre
            inicial.text = alumno.nombre.trim().take(1).uppercase()
            Casas.pintarPildora(casa, alumno.casa)
            ImageCache.cargar(alumno.imagen, foto)
            itemView.setOnClickListener { alSeleccionar(alumno) }
        }
    }
}

/** Separador fino alineado con el texto de la fila. */
class SeparadorFilas(contexto: Context) : RecyclerView.ItemDecoration() {

    private val densidad = contexto.resources.displayMetrics.density
    private val lapiz = Paint().apply {
        color = ContextCompat.getColor(contexto, R.color.magic_divider)
        strokeWidth = densidad
    }
    private val sangria = 72f * densidad

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val izquierda = parent.paddingLeft + sangria
        val derecha = (parent.width - parent.paddingRight).toFloat()
        for (indice in 0 until parent.childCount - 1) {
            val fila = parent.getChildAt(indice)
            c.drawLine(izquierda, fila.bottom.toFloat(), derecha, fila.bottom.toFloat(), lapiz)
        }
    }
}
