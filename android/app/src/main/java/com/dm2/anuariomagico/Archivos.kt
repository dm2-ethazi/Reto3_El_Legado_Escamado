package com.dm2.anuariomagico

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Archivos temporales para la cámara del sistema (foto o vídeo). */
object Archivos {

    /** Crea un archivo vacío en la caché y devuelve su Uri para la cámara. */
    fun nuevoDestino(contexto: Context, prefijo: String, extension: String): Uri? =
        runCatching {
            val carpeta = File(contexto.cacheDir, "camara").apply { mkdirs() }
            val archivo = File(carpeta, "${prefijo}_${System.currentTimeMillis()}.$extension")
            FileProvider.getUriForFile(
                contexto,
                contexto.packageName + ".fileprovider",
                archivo
            )
        }.getOrNull()
}
