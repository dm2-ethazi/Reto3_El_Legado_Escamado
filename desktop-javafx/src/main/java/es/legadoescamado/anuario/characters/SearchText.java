package es.legadoescamado.anuario.characters;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class SearchText {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private SearchText() {}

    static String normalize(String text) {
        return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT);
    }
}
