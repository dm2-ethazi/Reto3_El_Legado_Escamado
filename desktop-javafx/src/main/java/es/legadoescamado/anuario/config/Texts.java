package es.legadoescamado.anuario.config;

import java.util.Locale;
import java.util.ResourceBundle;

/** Carga las traducciones al iniciar la sesión. Los valores del anuario conservan su idioma original. */
public final class Texts {
    public enum Language {
        ES, EU, EN;

        @Override public String toString() { return tr("language." + name()); }
    }

    private static volatile ResourceBundle current = bundle(Language.ES);

    public static Language activeLanguage() {
        var locale = current.getLocale();
        return locale.equals(Locale.ROOT) ? Language.ES : Language.valueOf(locale.getLanguage().toUpperCase(Locale.ROOT));
    }

    public static void activate(Language language) {
        current = bundle(language);
    }

    private Texts() {}

    static ResourceBundle bundle(Language language) {
        return ResourceBundle.getBundle("es.legadoescamado.anuario.ui.messages",
                language == Language.ES ? Locale.ROOT : Locale.forLanguageTag(language.name()));
    }

    public static ResourceBundle spanish() { return bundle(Language.ES); }
    public static ResourceBundle bundle() { return current; }
    public static String tr(String key) { return current.getString(key); }
}
