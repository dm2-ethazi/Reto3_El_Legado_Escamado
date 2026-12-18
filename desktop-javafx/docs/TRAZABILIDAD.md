# Matriz de trazabilidad de JavaFX · 18/12/2026

R01–R43 conservan el orden de la matriz de cumplimiento interna. P designa el pliego oficial y V la propuesta v2.1. Los estados de dependencias externas corresponden a la matriz común y no acreditan pruebas adicionales de escritorio. Los enlaces a target requieren el árbol local de evidencias. Actualización 1.0.0: se mantienen los estados de aceptación del Fat JAR multiplataforma pendientes; el comportamiento de idioma descrito en la documentación vigente difiere de la revisión probada en fase 2. [Versión paginada](pdf/trazabilidad.pdf).

## 1. Arquitectura y acceso

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R01 · Separación MVC, cliente, servicio y almacenamiento|P §§2–4.3, V §§3–5, 8.1|ShellController y CharacterRepository. FXML y CSS, controladores JavaFX, modelos, repositorios y HttpClient/Jackson. Sin SQL ni XQuery desde JavaFX|[C01](uml/svg/C01.svg) [K01](uml/svg/K01.svg)|Separación de capas y arranque gráfico|`target/fase-2-validacion-final/primera.txt` (evidencia local)|Implementado y verificado|
|R02 · API configurable, salud y comprobación lateral|P §§4.1, 4.3, V R3-02|ApiConfiguration y ApiClient. Prueba independiente, guardado confirmado, restauración, URL activa, hora y estado de servicios|[S01](uml/svg/S01.svg) [C07](uml/svg/C07.svg)|Lectura de la URL tras reapertura|`target/fase-2-validacion-final/segunda.txt` (evidencia local)|Implementado y verificado|
|R03 · Respuestas, errores y concurrencia|V §§5.3–5.4, 8.3|ApiFailure y HttpCharacterRepository. Asincronía, referencia de petición en ApiFailure, If-Match de ficha, XML y medio, borrador en conflicto|[S04](uml/svg/S04.svg) [S05](uml/svg/S05.svg)|Versiones y respuestas dirigidas|`target/validacion-final-dein/contrato2.log` (evidencia local)|Implementado y verificado|
|R04 · Listado, consulta por UUID, búsqueda por nombre, filtros AND, paginación y fichas|P §§4.3, 4.8, V §§8.1, 13.4.1|StudentsController. nombre, casa, rol y especie. Búsqueda sin alias por decisión del equipo|[S02](uml/svg/S02.svg) [C03](uml/svg/C03.svg)|Consulta con filtro, página y selección|`target/fase-2-validacion-final/ES-sync.txt` (evidencia local)|Implementado y verificado|
## 2. Comunidad y alta

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R05 · Vinculación vigente, cuatro casas y roles|Acuerdo local, V §§2, 5, 8|MemberEligibility. Comprobar nombre, rol y casa. Vigencia pendiente del origen.|[C02](uml/svg/C02.svg)|Inspección de elegibilidad sin atributo de vigencia|[MemberEligibility.java](../src/main/java/es/legadoescamado/anuario/characters/MemberEligibility.java)|Parcialmente implementado|
|R06 · Alias técnico y Sin casa|V §§2.2, 5.3, 8.1–2, 8.6|StudentForm y CharacterProfile. Cliente conserva alias sin editor específico, sin búsqueda por alias ni filtro Sin casa. La API ofrece alias separado|[U01](uml/svg/U01.svg)|Conservación de alias, sin editor ni filtro Sin casa|[StudentForm.java](../src/main/java/es/legadoescamado/anuario/ui/StudentForm.java)|Fuera del alcance acordado|
|R07 · Alta, lectura, cambio parcial y baja relacional|P §4.8, V §§8.1, 13.4|StudentForm y HttpCharacterRepository. UUID, versión y conflicto, alias, género, descripción, nacionalidades, especie|[S03](uml/svg/S03.svg) [S04](uml/svg/S04.svg)|Alta, PATCH y baja de la ficha de ensayo|`target/fase-2-validacion-final/ok/logs/anuario.log` (evidencia local)|Implementado y verificado|
|R08 · Nacimiento provisional, confirmado y límite de hoy|V §§7, 8.6.1, decisión local|StudentForm y StudentFacts. Calendario y teclado. Al confirmar una sugerencia se limpia el provisional en el mismo PATCH|[S04](uml/svg/S04.svg)|Casos de fechas y corrección de sugerencias|`target/validacion-final-dein/fechas.log` (evidencia local)|Implementado y verificado|
## 3. Persistencia y Magia

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R09 · Persistencia después de cerrar y abrir la ventana real|P §§3, 4.1, V R3-22|AnuarioApp y StudentsController. Dos procesos gráficos con la misma URL, búsqueda por nombre y verificación del UUID|[S01](uml/svg/S01.svg) [S02](uml/svg/S02.svg)|Dos procesos, mismo UUID, bajas 204 y 404|`target/fase-2-validacion-final/RESULTADOS.md` (evidencia local)|Implementado y verificado|
|R10 · Magia XML y BaseX|P §§4.5, 4.8, V §§7.3, 8.1, R3-22|StudentMagicController y MagicRepository. GET, PUT, PATCH y DELETE. Patronus, varitas, historia, revisión y ETag propios|[S07](uml/svg/S07.svg)|Relectura de Patronus, historia y revisión|`target/fase-2-validacion-final/despues.json` (evidencia local)|Implementado y verificado|
|R11 · Indisponibilidad y fallos entre motores|V §§5.4, 7.4.1|ApiFailure y estados de servicio. Distinguir ausencia y fallo del servicio.|[C06](uml/svg/C06.svg)|503 controlado. Las interrupciones entre motores requieren al equipo|`target/fase-2-validacion-final/ES-sync.txt` (evidencia local)|Dependencia de otro módulo|
|R12 · GPS y mapa auxiliar|P §§4.6, 4.8, V §§8, 13.5.1|StudentLocationController y LocationMap. PUT con decimales, nombre, hora y origen, null para baja. OSM con atribución y caché HTTP, enlaces alternativos de Google|[S08](uml/svg/S08.svg)|Coordenadas leídas tras el reinicio|`target/fase-2-validacion-final/reinicio-gps.png` (evidencia local)|Implementado y verificado|
## 4. Cartografía y medios

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R13 · Tipo compuesto, consultas y filtro GPS|P §4.6, V §§6, 13.5.1|LocationRepository. Lectura individual de ubicación. Sin consulta geográfica de conjunto.|[S08](uml/svg/S08.svg)|Alcance de consulta por ficha. El filtro geográfico depende del servicio|[LocationRepository.java](../src/main/java/es/legadoescamado/anuario/characters/LocationRepository.java)|Dependencia de otro módulo|
|R14 · Foto de perfil por API|P §4.7, V §§8.1, 8.6.1|StudentMediaController. Alta, sustitución, ampliación, baja, referencia original o iniciales. Separada de galería|[S06](uml/svg/S06.svg)|SHA-256 del retrato y del original|`target/fase-2-validacion-final/retrato.sha256` (evidencia local)|Implementado y verificado|
|R15 · Retrato externo del catálogo|P §3, V §§3.1, 8.6.1|ProfilePhotoCache y ReportPhoto. Si la referencia es externa, StudentPortrait y ProfilePhotoCache permiten descarga de catálogo. ReportPhoto exige mismo origen que la API|[C04](uml/svg/C04.svg)|Revisión de la dependencia de URL externa|[ProfilePhotoCache.java](../src/main/java/es/legadoescamado/anuario/characters/ProfilePhotoCache.java)|Parcialmente implementado|
|R16 · Galería y vídeo|P §§4.7–8, V §§8–9|MediaRepository y StudentMediaController. Adjuntar, consultar, ampliar imágenes, descargar y borrar por UUID y revisión. Carga asíncrona y liberación al salir|[C04](uml/svg/C04.svg) [S06](uml/svg/S06.svg)|Descarga comparada byte a byte|`target/fase-2-validacion-final/destino.txt` (evidencia local)|Implementado y verificado|
## 5. Vídeo e informes

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R17 · Límites y avisos|P §4.7, V §9, #50|MediaFileValidation y MediaRepository. Imágenes 25 MiB, vídeos 50 MiB y 60 segundos. Validación previa de tamaño y aviso 413|[S06](uml/svg/S06.svg)|Límites de carga ya contrastados|`target/validacion-final-dein/limites.log` (evidencia local)|Implementado y verificado|
|R18 · Reproducción proporcional y controles|P §4.8, decisiones de diseño|MediaPlayer y VideoControls. MediaPlayer, MediaView y controles de avance, pausa, reinicio, volumen y pantalla completa|[C04](uml/svg/C04.svg)|Clip vertical anterior; reproducción del JAR específico Windows 1.0.0 confirmada por el usuario. Pendiente el mismo JAR multiplataforma en ambos sistemas|`target/validacion-final-dein/vertical2.log` (evidencia local)|Implementado, pendiente de verificar|
|R19 · Informes por API y vista previa|P §4.8, V §§8.2, 8.6.3|ReportsController y ReportPreparation. JRXML, JRBeanCollectionDataSource, JasperReports y PDFBox. Exporta el documento preparado|[S09](uml/svg/S09.svg)|Preparación y vista previa del documento|`target/validacion-final-dein/fechas.log` (evidencia local)|Implementado y verificado|
|R20 · Ficha individual A4 vertical|V §8.6.1|JasperReportsService.individual. Nueve campos, foto vigente opcional, varitas, pie y paginación. Sin galería, historia ni DNI|[C05](uml/svg/C05.svg)|Muestra A4 de ficha individual|`target/validacion-final-dein/api-ficha.pdf` (evidencia local)|Implementado y verificado|
## 6. Archivos e intercambio

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R21 · Listado filtrado A4 horizontal|V §8.6.2|JasperReportsService.listing. Cinco columnas sin foto, encabezados, fecha, filtros, orden, total, pie, todas las páginas y aviso de vacío|[S09](uml/svg/S09.svg)|Muestra A4 del listado|`target/validacion-final-dein/api-listado.pdf` (evidencia local)|Implementado y verificado|
|R22 · Marca de agua diferenciada|Acuerdo visual|JasperReportsService y JRXML. Dos tamaños en las plantillas aprobadas|[C05](uml/svg/C05.svg)|Marca de agua en el documento preparado|`target/validacion-final-dein/api-listado.pdf` (evidencia local)|Implementado y verificado|
|R23 · CSV íntegro independiente de filtros|V R3-15, #50|Transfers.csv. GET de bytes originales, validación UTF-8 y cinco columnas, archivo temporal y publicación al terminar|[S10](uml/svg/S10.svg)|Igualdad de bytes y extensión|`target/fase-2-validacion-final/destino.txt` (evidencia local)|Implementado y verificado|
|R24 · Selector de archivos y sobrescritura|Acuerdo CSV y descargas|ReportsController y StudentMediaController. FileChooser y DirectoryChooser|[S10](uml/svg/S10.svg) [C04](uml/svg/C04.svg)|Confirmación del controlador. Falta selector nativo|`target/fase-2-validacion-final/destino.txt` (evidencia local)|Implementado, pendiente de verificar|
## 7. Sincronización y origen

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R25 · Recarga y sincronización separadas|V §§7.4, 13.5, #50|ShellController y SyncView. Actualización del listado, POST asíncrono y protección de formularios|[S11](uml/svg/S11.svg) [S12](uml/svg/S12.svg)|Recarga, bloqueo de duplicados, borrador y 503|`target/fase-2-validacion-final/ES-sync.txt` (evidencia local)|Implementado y verificado|
|R26 · JSON paginado, CSV técnico, XML/XSD y BaseX|P §§4.4–5, V §§7, 12|Límite del cliente en Transfers. Consumo de resultados por el cliente.|[K01](uml/svg/K01.svg)|Evidencia histórica del servicio. No ejecutada por DEIN en fase 3|`target/validacion-final-dein/backend2.log` (evidencia local)|Implementado y verificado|
|R27 · MessagePack, HMAC-SHA256 e integridad|P §4.5, V §7|Sin implementación en el cliente. Garantía externa al transporte de escritorio.|[K01](uml/svg/K01.svg)|Integridad del origen. Estado heredado del equipo|`target/validacion-final-dein/backend2.log` (evidencia local)|Implementado y verificado|
|R28 · Reimportación conservadora|V §§7.4, 13.5.1|Transfers.Batch. Recargar datos después de un lote completo.|[S12](uml/svg/S12.svg)|Dos lotes anteriores. La política de conservación es externa|`target/validacion-final-dein/reimportacion.log` (evidencia local)|Implementado y verificado|
## 8. Integración y diseño

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R29 · Reanudación y recuperación selectiva|V §§7.4.1–2, R3-25|Servicio externo de importación. Recuperación a cargo del servicio.|[S12](uml/svg/S12.svg)|Recuperación selectiva pendiente. JavaFX solo solicita el lote|`target/validacion-final-dein/contrato.md` (evidencia local)|Parcialmente implementado|
|R30 · Android y propagación inmediata|P §§3, 4.8.2, V §§9, 13.5.2|Integración externa mediante FastAPI. Actualizar y cotejar el mismo UUID.|[K01](uml/svg/K01.svg)|Falta recorrido compartido con dispositivo|Matriz interna (no publicada)|Dependencia de otro módulo|
|R31 · Unity|P §4.8.1, V §§10, 13.5|Integración externa mediante FastAPI. Compartir la identidad del catálogo.|[K01](uml/svg/K01.svg)|Falta demostración de la misma ficha|Matriz interna (no publicada)|Dependencia de otro módulo|
|R32 · Usabilidad, paleta y escalado|P §§3, 4.8, V §§8.3–8.4.3|ResponsiveLayout y hojas CSS. Menú persistente, estados con texto, controles coherentes, ayuda y confirmaciones. Bordes funcionales de contraste reforzado|[C03](uml/svg/C03.svg)|Comprobación gráfica y distintas vistas|`target/validacion-final-dein/revision.png` (evidencia local)|Implementado y verificado|
## 9. Acceso y distribución

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R33 · Accesibilidad|P §4.8, V §8.3|KeyboardNavigation, KeyTips y AccessibilitySupport. LabelFor, AccessibleText, AccessibleHelp, foco, roles, atajos contextuales, F1 y Alt|[C03](uml/svg/C03.svg) [U02](uml/svg/U02.svg)|Contraste y etiquetas. Lectores comunicados por el usuario|Validación de accesibilidad interna (no publicada)|Implementado y verificado|
|R34 · Idioma de interfaz ES, EU, EN|Petición de cierre|Texts y LanguagePreference. Inicio y Configuración comparten selección. Manual vigente: cambio inmediato, arranque en castellano|[C07](uml/svg/C07.svg) [S13](uml/svg/S13.svg)|Pruebas de fase 2 históricas; revisar el comportamiento de idioma actualizado|`target/fase-2-validacion-final/EU-EN.txt` (evidencia local)|Implementado y verificado|
|R35 · Logs locales de JavaFX|Petición de cierre|AppLog y HttpLog. AppLog y HttpLog, UTF-8, cinco archivos de 5 MiB, logs/ excluido|[C07](uml/svg/C07.svg)|Escritura, privacidad y fallo forzado. Rotación en logs-javafx|`target/fase-2-validacion-final/logs-control.txt` (evidencia local)|Implementado y verificado|
|R36 · Java 21 y misma aplicación Windows/Linux|P §4.8, V §§8.3, 13.5.1 R3-21|Launcher y Maven Shade. Fat JAR 1.0.0 único con nativos Windows y Linux x86-64|[D01](uml/svg/D01.svg)|Compilación multiplataforma confirmada por el usuario. Ejecución del mismo JAR en ambos sistemas pendiente de acreditar|[pom.xml](../pom.xml)|Implementado, pendiente de verificar|
## 10. Entregables documentales

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R37 · Instalación, requisitos, ejecución y configuración|P §§4.1, 4.11, V R3-23|Guía de instalación. Guía de instalación para Windows y Linux|[D01](uml/svg/D01.svg) [S01](uml/svg/S01.svg)|Guía 1.0.0 actualizada. Falta acreditar instalación del mismo JAR en ambos sistemas|[instalacion.pdf](../docs/pdf/instalacion.pdf)|Parcialmente implementado|
|R38 · Manual de uso y evidencias reproducibles|P §4.11, V R3-23/29|Manual de usuario. Manual de usuario con 21 apartados|[U01](uml/svg/U01.svg) [U02](uml/svg/U02.svg)|21 apartados y 16 capturas identificadas|[usuario.pdf](../docs/pdf/usuario.pdf)|Implementado y verificado|
|R39 · Manual técnico y justificación de persistencia|P §§4.5–7, 4.11, V §§7, 14|Manual técnico del cliente. Manual técnico JavaFX con MVC, comunicación y recorrido del dato|[C01](uml/svg/C01.svg) [K01](uml/svg/K01.svg)|Flujo HTTP y decisiones del escritorio. Persistencia interna externa|[tecnico.pdf](../docs/pdf/tecnico.pdf)|Parcialmente implementado|
|R40 · UML y anexos|P §§4.2, 4.11, V §§8.5, 14.2|Atlas UML y fuentes PlantUML. 24 diagramas de escritorio en PlantUML y SVG|[C01](uml/svg/C01.svg) [D01](uml/svg/D01.svg)|24 diagramas. Pendiente contrato y anexos de equipo|[README.md](../docs/uml/README.md)|Parcialmente implementado|
## 11. Defensa y alcance

|ID y requisito|Pliego o propuesta|Implementación y componente|UML|Prueba o condición|Evidencia|Estado|
|---|---|---|---|---|---|---|
|R41 · Explicación pública del código|P §4.8 y anexo II|Controladores y repositorio HTTP. Recorrido disponible para preparar la defensa|[C01](uml/svg/C01.svg) [S04](uml/svg/S04.svg)|Material de apoyo disponible. Falta defensa pública|[tecnico.pdf](../docs/pdf/tecnico.pdf)|Pendiente|
|R42 · Logs del servidor, repositorio, CI/CD y trazabilidad|P §§4.9–10, V §§11–13|Responsabilidad del equipo. Evidencia de colaboración y diagnóstico del servicio.|[K01](uml/svg/K01.svg)|Faltan trazas de integración y revisión de CI/CD|Matriz interna (no publicada)|Dependencia de otro módulo|
|R43 · Historial gráfico, sustituir un elemento de galería o vídeo, modo cine, intercambio XML o binario independiente|Acuerdo del equipo|Delimitación de interfaz. Descartados. Se conservan el retrato sustituible, el CRUD XML y el último resultado|[U01](uml/svg/U01.svg) [U02](uml/svg/U02.svg)|Exclusiones del acuerdo. Pendiente de contraste contractual|Matriz interna (no publicada)|Fuera del alcance acordado|
