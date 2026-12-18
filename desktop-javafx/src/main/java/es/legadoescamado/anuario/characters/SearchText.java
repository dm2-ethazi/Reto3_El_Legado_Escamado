package es.legadoescamado.anuario.characters;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Prepara claves de búsqueda que permiten comparar textos sin distinguir mayúsculas ni tildes. */
final class SearchText {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private SearchText() {}

    static String normalize(String text) {
        // NFD separa las letras de sus marcas diacríticas para poder retirar solo las marcas.
        return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT);
    }
}
