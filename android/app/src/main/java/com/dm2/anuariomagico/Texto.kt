package com.dm2.anuariomagico

import java.text.Normalizer

/** Utilidades de texto compartidas por búsqueda y colores de casa. */
object Texto {

    /** Minúsculas sin tildes: el contrato exige búsqueda tolerante a acentos. */
    fun normalizar(valor: String): String =
        Normalizer.normalize(valor, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .trim()
}
