package com.dm2.anuariomagico

import android.content.Context
import android.os.Build
import java.net.URI

/**
 * Configuración del cliente HTTP. La dirección de la API se guarda en
 * SharedPreferences para poder cambiarla desde la pantalla de conexión sin
 * recompilar la app.
 */
object Ajustes {

    /** API pública por túnel; se puede cambiar en cualquier momento desde Conexión. */
    const val API_POR_DEFECTO = "https://uncivil-kindred-clock.ngrok-free.dev"

    /** En el emulador 10.0.2.2 es el equipo anfitrión. */
    const val API_EMULADOR = "http://10.0.2.2:8000"

    private const val FICHERO = "anuariomagico"
    private const val CLAVE_API = "api_url"

    fun apiUrl(contexto: Context): String =
        preferencias(contexto).getString(CLAVE_API, null)
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf { it.isNotEmpty() }
            ?: porDefecto()

    /** Dirección inicial: el emulador llega al host por 10.0.2.2; un móvil, por la LAN. */
    fun porDefecto(): String = if (esEmulador()) API_EMULADOR else API_POR_DEFECTO

    private fun esEmulador(): Boolean {
        val huella = Build.FINGERPRINT.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        val producto = Build.PRODUCT.lowercase()
        return huella.startsWith("generic") || huella.contains("emulator") ||
            hardware.contains("goldfish") || hardware.contains("ranchu") ||
            producto.startsWith("sdk_") || producto.contains("emulator")
    }

    /** Valida y guarda la dirección; devuelve la forma canónica o null si no sirve. */
    fun guardarApiUrl(contexto: Context, entrada: String): String? {
        val limpia = normalizar(entrada) ?: return null
        preferencias(contexto).edit().putString(CLAVE_API, limpia).apply()
        return limpia
    }

    /** Solo http(s) con host: evita guardar texto suelto o rutas relativas. */
    fun normalizar(entrada: String): String? {
        val limpia = entrada.trim().trimEnd('/')
        if (limpia.isEmpty()) return null
        val uri = runCatching { URI(limpia) }.getOrNull() ?: return null
        val esquema = uri.scheme?.lowercase()
        if (esquema != "http" && esquema != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return limpia
    }

    private fun preferencias(contexto: Context) =
        contexto.applicationContext.getSharedPreferences(FICHERO, Context.MODE_PRIVATE)
}
