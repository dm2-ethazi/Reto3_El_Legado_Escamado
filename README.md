# Anuario Digital de Hogwarts — Reto 03

**Equipo** · El Legado Escamado

**Integrantes** · Iván Alonso, Kenneth Álvarez y Henri Tejada

El proyecto plantea un anuario digital para consultar y gestionar fichas de personajes de Hogwarts. La solución prevista reúne una API común, una aplicación de escritorio, una aplicación móvil nativa y un escenario interactivo 3D.

## Tecnologías previstas

| Módulo | Tecnologías |
| --- | --- |
| Backend y datos | Python, FastAPI, PostgreSQL, BaseX y pytest |
| Escritorio e informes | JavaFX, Maven y JasperReports |
| Móvil | Android nativo y Gradle |
| Escenario 3D | Unity y C# |
| Integración continua | GitHub Actions |

## Estructura del repositorio

| Ruta | Finalidad |
| --- | --- |
| `api/` | Backend, persistencia y pruebas |
| `desktop-javafx/` | Aplicación de escritorio e informes |
| `android/` | Aplicación móvil nativa |
| `unity/` | Escenario interactivo 3D |
| `docs/` | Diagramas UML, decisiones técnicas, manuales y evidencias |
| `.github/workflows/` | Futura configuración de CI/CD |
| `README.md` | Presentación del proyecto |
| `.gitignore` | Exclusiones del control de versiones |

## Aplicación Android

La app nativa (`android/`, paquete `com.dm2.anuariomagico`) consume la API común y ya incluye:

- Listado de alumnado paginado por páginas de 20, con **Anterior**/**Siguiente**, búsqueda por nombre o alias y filtro por casa.
- Ficha completa con sus datos y su galería multimedia en pestañas (imágenes, vídeos y lugares).
- Subida de imágenes a la API (retrato y galería) con un indicador de carga mientras se envía el archivo.
- Borrado de imágenes de la API desde el menú de cada imagen.
- Pantalla de conexión con la dirección de la API y el estado de salud.
- Área táctil de 48 dp en los botones, como recomienda Android.

Para compilar el APK de depuración:

```bash
cd android
./gradlew assembleDebug
```

## Metodología de trabajo

El desarrollo del proyecto se organizará mediante:

- Issues para la planificación y el seguimiento de tareas.
- Ramas independientes para cada funcionalidad.
- Commits siguiendo la nomenclatura Conventional Commits.
- Pull Requests con revisión por parte de otro integrante.
- Validaciones automáticas mediante GitHub Actions.
