# Anuario Digital de Hogwarts — El Legado Escamado

Cliente de escritorio del Reto 03 (DEIN) · Versión 1.0.0. Permite consultar y gestionar la comunidad educativa de Hogwarts mediante una interfaz gráfica desarrollada en JavaFX y conectada a FastAPI.

## Funcionalidades

- Consulta, búsqueda por nombre, filtrado, paginación y gestión de personajes.
- Gestión de fotografías de perfil, galerías de imágenes y vídeos.
- Consulta y edición de complementos mágicos (Patronus, varitas e historia).
- Gestión de ubicaciones GPS y visualización cartográfica.
- Generación de fichas individuales y listados filtrados en PDF, con vista previa y exportación CSV del anuario completo.
- Actualización de datos del anuario y sincronización manual con PotterDB a través de FastAPI.
- Configuración de la conexión, interfaz en castellano, euskara e inglés, accesibilidad y atajos de teclado.

## Tecnologías

| Tecnología | Finalidad |
| --- | --- |
| Java 21 y JavaFX 21 | Aplicación de escritorio con arquitectura MVC |
| FXML y CSS | Interfaz gráfica y estilos |
| Maven | Gestión de dependencias, compilación y distribución |
| HttpClient y Jackson | Comunicación HTTP y tratamiento de JSON |
| JasperReports y PDFBox | Generación y previsualización de informes PDF |
| OpenStreetMap | Cartografía integrada, con enlaces alternativos a Google Maps |

JavaFX accede a los datos remotos exclusivamente a través de FastAPI, sin conexión directa a PostgreSQL ni BaseX.

## Requisitos e instalación

- Windows o Linux de 64 bits (x86-64), con entorno gráfico y bibliotecas multimedia compatibles.
- Java 21 para ejecutar el Fat JAR; JDK 21 y Maven 3.9 o posterior para compilar desde las fuentes.
- Conexión a Internet o a la red del servidor FastAPI para utilizar el anuario compartido.
- Permisos de escritura en las carpetas de configuración y registros.

Desde el directorio `desktop-javafx`, comprueba el entorno y ejecuta la aplicación:

```bash
java -version
mvn -v
mvn javafx:run
```

Para construir un único Fat JAR para Windows y Linux (x86-64):

```bash
mvn package -Pmultiplataforma -DskipTests
java -jar target/desktop-javafx-1.0.0-all-multiplataforma.jar
```

El perfil `multiplataforma` incluye los nativos de JavaFX para Windows y Linux x86-64 en el mismo archivo. Copia el Fat JAR a una carpeta con permisos de escritura y ejecútalo con `java -jar desktop-javafx-1.0.0-all-multiplataforma.jar`. No incluye una JVM. El JAR específico de Windows 1.0.0 se validó según las comprobaciones del usuario; la compilación multiplataforma está confirmada por el usuario, pero falta acreditar la ejecución del mismo archivo en ambos sistemas. Consulta la [guía de instalación](docs/pdf/instalacion.pdf).

## Configuración y uso

En **Configuración → Conexión con la API**, introduce la URL del servidor proporcionada por el equipo, prueba la conexión y guarda la configuración. El estado de la API también puede comprobarse desde el menú lateral.

El idioma se selecciona desde **Inicio** o **Configuración**. El cambio se aplica al instante durante la sesión. La aplicación siempre arranca en castellano.

**Actualizar datos del anuario** consulta los datos vigentes de FastAPI; **Sincronizar con PotterDB** solicita una importación al backend. Son operaciones distintas. Utiliza la sincronización únicamente cuando esté autorizada para la instancia compartida.

Pulsa **F1** para consultar la ayuda de teclado, **Alt** para mostrar los KeyTips y **F11** para alternar la pantalla completa.

## Estructura del proyecto

```text
desktop-javafx/
├── cartografia/         # Recursos para la integración alternativa de mapas
├── docs/               # Manuales, diagramas y trazabilidad
├── src/
│   ├── main/           # Código y recursos de la aplicación
│   └── test/           # Pruebas y recursos de prueba
├── pom.xml             # Configuración Maven
└── README.md
```

Las preferencias y datos locales se conservan en `datos-locales/` con la configuración habitual. Los registros de funcionamiento se generan en `logs/`, junto al POM durante el desarrollo o junto al JAR en la distribución. Se mantienen cinco archivos de hasta 5 MiB cada uno, sin registrar credenciales ni cuerpos de peticiones. Los directorios generados durante la ejecución y `target/` no forman parte del código fuente.

## Documentación

- [Índice de documentación](docs/README.md)
- [Manual de usuario](docs/pdf/usuario.pdf)
- [Manual técnico](docs/pdf/tecnico.pdf)
- [Guía de instalación](docs/pdf/instalacion.pdf)
- [Accesibilidad (manual técnico)](docs/pdf/tecnico.pdf)
- [Matriz de trazabilidad](docs/TRAZABILIDAD.md)

La documentación recoge el funcionamiento de JavaFX y sus dependencias externas. El estado de las comprobaciones y los requisitos pendientes se detalla en la matriz de cumplimiento.
