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

## Estado del backend

La API de `api/` es la pieza común ya implementada: fichas de personajes, importación
del catálogo, GPS, medios de imagen y vídeo, y complementos de magia en XML.

- Todas las rutas funcionales van bajo `/api/v1`; la guía completa está en
  [`api/docs/README.md`](api/docs/README.md).
- Cada imagen admite 25 MiB (`MAXIMO_SUBIDA_BYTES`) y cada vídeo 50 MiB
  (`MAXIMO_SUBIDA_VIDEO_BYTES`), con una duración máxima de 60 segundos.
- Las imágenes y los vídeos se eliminan por su identificador con
  `DELETE /api/v1/multimedia/{id}`, que admite `If-Match` sobre la revisión.
- La importación se lanza con `POST /api/v1/importaciones` y el CSV
  simplificado se descarga con `GET /api/v1/exportaciones/csv`.
- Los logs salen por la terminal y también se guardan en `api/logs/api.log`, con
  rotación a 5 MiB y hasta 5 copias.

## Metodología de trabajo

El desarrollo del proyecto se organizará mediante:

- Issues para la planificación y el seguimiento de tareas.
- Ramas independientes para cada funcionalidad.
- Commits siguiendo la nomenclatura Conventional Commits.
- Pull Requests con revisión por parte de otro integrante.
- Validaciones automáticas mediante GitHub Actions.
