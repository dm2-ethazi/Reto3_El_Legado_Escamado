package com.dm2.anuariomagico

import org.json.JSONObject

/** Respuesta de GET /api/v1/health. */
data class Salud(
    val estado: String,
    val version: String?,
    val entorno: String?,
    val servicios: List<Servicio>
) {
    val disponible: Boolean
        get() = estado.lowercase() in ESTADOS_DISPONIBLES

    /**
     * La API sigue respondiendo y aún puede dar datos: queda algún servicio
     * dependiente en pie, o health no informa de servicios. Si informa de
     * servicios y no queda ninguno, no es parcial: no se puede leer nada.
     */
    val parcial: Boolean
        get() = !disponible &&
            (servicios.isEmpty() || servicios.any { it.disponible }) &&
            (estado.lowercase() in ESTADOS_PARCIALES || servicios.any { !it.disponible })

    /** Nombres de los servicios que no responden en este momento. */
    val caidos: List<String>
        get() = servicios.filterNot { it.disponible }.map { it.nombre }

    companion object {
        private val ESTADOS_DISPONIBLES = setOf("disponible", "ok", "healthy", "up")
        private val ESTADOS_PARCIALES = setOf("degradado", "degraded", "parcial", "partial")

        fun interpretar(cuerpo: String): Salud {
            val limpio = cuerpo.trim()
            if (limpio.isEmpty()) return Salud("desconocido", null, null, emptyList())
            val raiz = runCatching { JSONObject(limpio) }.getOrNull()
                ?: return Salud("desconocido", null, null, emptyList())

            return Salud(
                estado = texto(raiz, "estado", "status", "state") ?: "desconocido",
                version = texto(raiz, "version"),
                entorno = texto(raiz, "entorno", "environment", "env"),
                servicios = servicios(raiz)
            )
        }

        private fun servicios(raiz: JSONObject): List<Servicio> {
            val array = raiz.optJSONArray("servicios")
                ?: raiz.optJSONArray("services")
                ?: return emptyList()
            val salida = ArrayList<Servicio>(array.length())
            for (i in 0 until array.length()) {
                val objeto = array.optJSONObject(i) ?: continue
                salida += Servicio(
                    nombre = texto(objeto, "nombre", "name", "servicio") ?: "servicio",
                    estado = texto(objeto, "estado", "status", "state") ?: "desconocido",
                    latenciaMs = (objeto.opt("latencia_ms") as? Number)?.toDouble()
                        ?: (objeto.opt("latency_ms") as? Number)?.toDouble()
                )
            }
            return salida
        }

        private fun texto(objeto: JSONObject, vararg claves: String): String? {
            for (clave in claves) {
                if (objeto.isNull(clave)) continue
                when (val valor = objeto.opt(clave)) {
                    is String -> if (valor.isNotBlank()) return valor
                    is Number -> return valor.toString()
                }
            }
            return null
        }
    }
}

/** Un servicio dependiente (PostgreSQL, BaseX…) tal como lo informa health. */
data class Servicio(
    val nombre: String,
    val estado: String,
    val latenciaMs: Double?
) {
    val disponible: Boolean
        get() = estado.lowercase() in setOf("disponible", "ok", "healthy", "up")
}
