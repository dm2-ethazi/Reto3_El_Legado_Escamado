package es.legadoescamado.anuario.ui;

enum Section {
    HOME("Inicio", "home", ""),
    STUDENTS("Comunidad educativa", "students", "Consultar y gestionar"),
    MEDIA("Multimedia", "media", "Imágenes, vídeos\ny ubicaciones"),
    REPORTS("Informes PDF", "reports", "Generar listados\ny fichas"),
    SYNC("Sincronización", "sync", "Enviar y recibir\ncambios"),
    SETTINGS("Configuración", "settings", ""),
    ABOUT("Acerca de", "about", "");

    final String title;
    final String icon;
    final String description;

    Section(String title, String icon, String description) {
        this.title = title;
        this.icon = icon;
        this.description = description;
    }
}
