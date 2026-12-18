package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

/** Agrupa el título, el icono y la descripción de cada destino de la navegación principal. */
enum Section {
    HOME("inicio", "home", ""),
    STUDENTS("comunidad_educativa", "students", "consultar_y_gestionar"),
    MEDIA("multimedia", "media", "imagenes_videos_y_ubicaciones"),
    REPORTS("informes", "reports", "generar_listados_y_fichas"),
    SYNC("sincronizacion", "sync", "actualizar_datos_y_consultar_el_servicio"),
    SETTINGS("configuracion", "settings", ""),
    ABOUT("acerca_de", "about", "");

    final String title;
    final String icon;
    final String description;

    String title() { return tr(title); }
    String description() { return description.isEmpty() ? "" : tr(description); }

    Section(String title, String icon, String description) {
        this.title = title;
        this.icon = icon;
        this.description = description;
    }
}
