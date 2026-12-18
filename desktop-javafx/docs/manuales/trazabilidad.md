## 1. Arquitectura y acceso

F · target/fase-2-validacion-final. V en rutas · target/validacion-final-dein. J · src/main/java/es/legadoescamado/anuario. R · raíz Maven. Las referencias externas identifican solo la frontera del cliente.

<article><h3>R01 · Separación MVC, cliente, servicio y almacenamiento</h3><small>P §§2–4.3, V §§3–5, 8.1 &nbsp; · &nbsp; C01 K01 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>ShellController y CharacterRepository</strong> · FXML y CSS, controladores JavaFX, modelos, repositorios y HttpClient/Jackson. Sin SQL ni XQuery desde JavaFX</p><p>Separación de capas y arranque gráfico.</p><p><code>F / primera.txt</code></p></article>

<article><h3>R02 · API configurable, salud y comprobación lateral</h3><small>P §§4.1, 4.3, V R3-02 &nbsp; · &nbsp; S01 C07 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>ApiConfiguration y ApiClient</strong> · Prueba independiente, guardado confirmado, restauración, URL activa, hora y estado de servicios</p><p>Lectura de la URL tras reapertura.</p><p><code>F / segunda.txt</code></p></article>

<article><h3>R03 · Respuestas, errores y concurrencia</h3><small>V §§5.3–5.4, 8.3 &nbsp; · &nbsp; S04 S05 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>ApiFailure y HttpCharacterRepository</strong> · Asincronía, referencia de petición en ApiFailure, If-Match de ficha, XML y medio, borrador en conflicto</p><p>Versiones y respuestas dirigidas.</p><p><code>V / contrato2.log</code></p></article>

<article><h3>R04 · Listado, consulta por UUID, búsqueda por nombre, filtros AND, paginación y fichas</h3><small>P §§4.3, 4.8, V §§8.1, 13.4.1 &nbsp; · &nbsp; S02 C03 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>StudentsController</strong> · nombre, casa, rol y especie. Búsqueda sin alias por decisión del equipo</p><p>Consulta con filtro, página y selección.</p><p><code>F / ES-sync.txt</code></p></article>
---
## 2. Comunidad y alta

<article><h3>R05 · Vinculación vigente, cuatro casas y roles</h3><small>Acuerdo local, V §§2, 5, 8 &nbsp; · &nbsp; C02 &nbsp; · &nbsp; Parcialmente implementado</small><p><strong>MemberEligibility</strong> · Comprobar nombre, rol y casa. Vigencia pendiente del origen.</p><p>Inspección de elegibilidad sin atributo de vigencia.</p><p><code>J / characters/MemberEligibility.java</code></p></article>

<article><h3>R06 · Alias técnico y Sin casa</h3><small>V §§2.2, 5.3, 8.1–2, 8.6 &nbsp; · &nbsp; U01 &nbsp; · &nbsp; Fuera del alcance acordado</small><p><strong>StudentForm y CharacterProfile</strong> · Cliente conserva alias sin editor específico, sin búsqueda por alias ni filtro Sin casa. La API ofrece alias separado</p><p>Conservación de alias, sin editor ni filtro Sin casa.</p><p><code>J / ui/StudentForm.java</code></p></article>

<article><h3>R07 · Alta, lectura, cambio parcial y baja relacional</h3><small>P §4.8, V §§8.1, 13.4 &nbsp; · &nbsp; S03 S04 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>StudentForm y HttpCharacterRepository</strong> · UUID, versión y conflicto, alias, género, descripción, nacionalidades, especie</p><p>Alta, PATCH y baja de la ficha de ensayo.</p><p><code>F / ok/logs/anuario.log</code></p></article>

<article><h3>R08 · Nacimiento provisional, confirmado y límite de hoy</h3><small>V §§7, 8.6.1, decisión local &nbsp; · &nbsp; S04 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>StudentForm y StudentFacts</strong> · Calendario y teclado. Al confirmar una sugerencia se limpia el provisional en el mismo PATCH</p><p>Casos de fechas y corrección de sugerencias.</p><p><code>V / fechas.log</code></p></article>
---
## 3. Persistencia y Magia

<article><h3>R09 · Persistencia después de cerrar y abrir la ventana real</h3><small>P §§3, 4.1, V R3-22 &nbsp; · &nbsp; S01 S02 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>AnuarioApp y StudentsController</strong> · Dos procesos gráficos con la misma URL, búsqueda por nombre y verificación del UUID</p><p>Dos procesos, mismo UUID, bajas 204 y 404.</p><p><code>F / RESULTADOS.md</code></p></article>

<article><h3>R10 · Magia XML y BaseX</h3><small>P §§4.5, 4.8, V §§7.3, 8.1, R3-22 &nbsp; · &nbsp; S07 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>StudentMagicController y MagicRepository</strong> · GET, PUT, PATCH y DELETE. Patronus, varitas, historia, revisión y ETag propios</p><p>Relectura de Patronus, historia y revisión.</p><p><code>F / despues.json</code></p></article>

<article><h3>R11 · Indisponibilidad y fallos entre motores</h3><small>V §§5.4, 7.4.1 &nbsp; · &nbsp; C06 &nbsp; · &nbsp; Dependencia de otro módulo</small><p><strong>ApiFailure y estados de servicio</strong> · Distinguir ausencia y fallo del servicio.</p><p>503 controlado. Las interrupciones entre motores requieren al equipo.</p><p><code>F / ES-sync.txt</code></p></article>

<article><h3>R12 · GPS y mapa auxiliar</h3><small>P §§4.6, 4.8, V §§8, 13.5.1 &nbsp; · &nbsp; S08 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>StudentLocationController y LocationMap</strong> · PUT con decimales, nombre, hora y origen, null para baja. OSM con atribución y caché HTTP, enlaces alternativos de Google</p><p>Coordenadas leídas tras el reinicio.</p><p><code>F / reinicio-gps.png</code></p></article>
---
## 4. Cartografía y medios

<article><h3>R13 · Tipo compuesto, consultas y filtro GPS</h3><small>P §4.6, V §§6, 13.5.1 &nbsp; · &nbsp; S08 &nbsp; · &nbsp; Dependencia de otro módulo</small><p><strong>LocationRepository</strong> · Lectura individual de ubicación. Sin consulta geográfica de conjunto.</p><p>Alcance de consulta por ficha. El filtro geográfico depende del servicio.</p><p><code>J / characters/LocationRepository.java</code></p></article>

<article><h3>R14 · Foto de perfil por API</h3><small>P §4.7, V §§8.1, 8.6.1 &nbsp; · &nbsp; S06 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>StudentMediaController</strong> · Alta, sustitución, ampliación, baja, referencia original o iniciales. Separada de galería</p><p>SHA-256 del retrato y del original.</p><p><code>F / retrato.sha256</code></p></article>

<article><h3>R15 · Retrato externo del catálogo</h3><small>P §3, V §§3.1, 8.6.1 &nbsp; · &nbsp; C04 &nbsp; · &nbsp; Parcialmente implementado</small><p><strong>ProfilePhotoCache y ReportPhoto</strong> · Si la referencia es externa, StudentPortrait y ProfilePhotoCache permiten descarga de catálogo. ReportPhoto exige mismo origen que la API</p><p>Revisión de la dependencia de URL externa.</p><p><code>J / characters/ProfilePhotoCache.java</code></p></article>

<article><h3>R16 · Galería y vídeo</h3><small>P §§4.7–8, V §§8–9 &nbsp; · &nbsp; C04 S06 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>MediaRepository y StudentMediaController</strong> · Adjuntar, consultar, ampliar imágenes, descargar y borrar por UUID y revisión. Carga asíncrona y liberación al salir</p><p>Descarga comparada byte a byte.</p><p><code>F / destino.txt</code></p></article>
---
## 5. Vídeo e informes

<article><h3>R17 · Límites y avisos</h3><small>P §4.7, V §9, #50 &nbsp; · &nbsp; S06 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>MediaFileValidation y MediaRepository</strong> · Imágenes 25 MiB, vídeos 50 MiB y 60 segundos. Validación previa de tamaño y aviso 413</p><p>Límites de carga ya contrastados.</p><p><code>V / limites.log</code></p></article>

<article><h3>R18 · Reproducción proporcional y controles</h3><small>P §4.8, decisiones de diseño &nbsp; · &nbsp; C04 &nbsp; · &nbsp; Implementado, pendiente de verificar</small><p><strong>MediaPlayer y VideoControls</strong> · MediaPlayer, MediaView y controles de avance, pausa, reinicio, volumen y pantalla completa</p><p>Clip vertical anterior; reproducción del JAR específico Windows 1.0.0 confirmada por el usuario. Pendiente el mismo JAR multiplataforma en ambos sistemas.</p><p><code>V / vertical2.log</code></p></article>

<article><h3>R19 · Informes por API y vista previa</h3><small>P §4.8, V §§8.2, 8.6.3 &nbsp; · &nbsp; S09 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>ReportsController y ReportPreparation</strong> · JRXML, JRBeanCollectionDataSource, JasperReports y PDFBox. Exporta el documento preparado</p><p>Preparación y vista previa del documento.</p><p><code>V / fechas.log</code></p></article>

<article><h3>R20 · Ficha individual A4 vertical</h3><small>V §8.6.1 &nbsp; · &nbsp; C05 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>JasperReportsService.individual</strong> · Nueve campos, foto vigente opcional, varitas, pie y paginación. Sin galería, historia ni DNI</p><p>Muestra A4 de ficha individual.</p><p><code>V / api-ficha.pdf</code></p></article>
---
## 6. Archivos e intercambio

<article><h3>R21 · Listado filtrado A4 horizontal</h3><small>V §8.6.2 &nbsp; · &nbsp; S09 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>JasperReportsService.listing</strong> · Cinco columnas sin foto, encabezados, fecha, filtros, orden, total, pie, todas las páginas y aviso de vacío</p><p>Muestra A4 del listado.</p><p><code>V / api-listado.pdf</code></p></article>

<article><h3>R22 · Marca de agua diferenciada</h3><small>Acuerdo visual &nbsp; · &nbsp; C05 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>JasperReportsService y JRXML</strong> · Dos tamaños en las plantillas aprobadas</p><p>Marca de agua en el documento preparado.</p><p><code>V / api-listado.pdf</code></p></article>

<article><h3>R23 · CSV íntegro independiente de filtros</h3><small>V R3-15, #50 &nbsp; · &nbsp; S10 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>Transfers.csv</strong> · GET de bytes originales, validación UTF-8 y cinco columnas, archivo temporal y publicación al terminar</p><p>Igualdad de bytes y extensión.</p><p><code>F / destino.txt</code></p></article>

<article><h3>R24 · Selector de archivos y sobrescritura</h3><small>Acuerdo CSV y descargas &nbsp; · &nbsp; S10 C04 &nbsp; · &nbsp; Implementado, pendiente de verificar</small><p><strong>ReportsController y StudentMediaController</strong> · FileChooser y DirectoryChooser</p><p>Confirmación del controlador. Falta selector nativo.</p><p><code>F / destino.txt</code></p></article>
---
## 7. Sincronización y origen

<article><h3>R25 · Recarga y sincronización separadas</h3><small>V §§7.4, 13.5, #50 &nbsp; · &nbsp; S11 S12 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>ShellController y SyncView</strong> · Actualización del listado, POST asíncrono y protección de formularios</p><p>Recarga, bloqueo de duplicados, borrador y 503.</p><p><code>F / ES-sync.txt</code></p></article>

<article><h3>R26 · JSON paginado, CSV técnico, XML/XSD y BaseX</h3><small>P §§4.4–5, V §§7, 12 &nbsp; · &nbsp; K01 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>Límite del cliente en Transfers</strong> · Consumo de resultados por el cliente.</p><p>Evidencia histórica del servicio. No ejecutada por DEIN en fase 3.</p><p><code>V / backend2.log</code></p></article>

<article><h3>R27 · MessagePack, HMAC-SHA256 e integridad</h3><small>P §4.5, V §7 &nbsp; · &nbsp; K01 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>Sin implementación en el cliente</strong> · Garantía externa al transporte de escritorio.</p><p>Integridad del origen. Estado heredado del equipo.</p><p><code>V / backend2.log</code></p></article>

<article><h3>R28 · Reimportación conservadora</h3><small>V §§7.4, 13.5.1 &nbsp; · &nbsp; S12 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>Transfers.Batch</strong> · Recargar datos después de un lote completo.</p><p>Dos lotes anteriores. La política de conservación es externa.</p><p><code>V / reimportacion.log</code></p></article>
---
## 8. Integración y diseño

<article><h3>R29 · Reanudación y recuperación selectiva</h3><small>V §§7.4.1–2, R3-25 &nbsp; · &nbsp; S12 &nbsp; · &nbsp; Parcialmente implementado</small><p><strong>Servicio externo de importación</strong> · Recuperación a cargo del servicio.</p><p>Recuperación selectiva pendiente. JavaFX solo solicita el lote.</p><p><code>V / contrato.md</code></p></article>

<article><h3>R30 · Android y propagación inmediata</h3><small>P §§3, 4.8.2, V §§9, 13.5.2 &nbsp; · &nbsp; K01 &nbsp; · &nbsp; Dependencia de otro módulo</small><p><strong>Integración externa mediante FastAPI</strong> · Actualizar y cotejar el mismo UUID.</p><p>Falta recorrido compartido con dispositivo.</p><p><code>R / CUMPLIMIENTO-FINAL-DEIN.md</code></p></article>

<article><h3>R31 · Unity</h3><small>P §4.8.1, V §§10, 13.5 &nbsp; · &nbsp; K01 &nbsp; · &nbsp; Dependencia de otro módulo</small><p><strong>Integración externa mediante FastAPI</strong> · Compartir la identidad del catálogo.</p><p>Falta demostración de la misma ficha.</p><p><code>R / CUMPLIMIENTO-FINAL-DEIN.md</code></p></article>

<article><h3>R32 · Usabilidad, paleta y escalado</h3><small>P §§3, 4.8, V §§8.3–8.4.3 &nbsp; · &nbsp; C03 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>ResponsiveLayout y hojas CSS</strong> · Menú persistente, estados con texto, controles coherentes, ayuda y confirmaciones. Bordes funcionales de contraste reforzado</p><p>Comprobación gráfica y distintas vistas.</p><p><code>V / revision.png</code></p></article>
---
## 9. Acceso y distribución

<article><h3>R33 · Accesibilidad</h3><small>P §4.8, V §8.3 &nbsp; · &nbsp; C03 U02 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>KeyboardNavigation, KeyTips y AccessibilitySupport</strong> · LabelFor, AccessibleText, AccessibleHelp, foco, roles, atajos contextuales, F1 y Alt</p><p>Contraste y etiquetas. Lectores comunicados por el usuario.</p><p><code>R / ACCESIBILIDAD-DEIN.md</code></p></article>

<article><h3>R34 · Idioma de interfaz ES, EU, EN</h3><small>Petición de cierre &nbsp; · &nbsp; C07 S13 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>Texts y LanguagePreference</strong> · Inicio y Configuración comparten selección. Manual vigente: cambio inmediato, arranque en castellano</p><p>Pruebas de fase 2 históricas; revisar el comportamiento de idioma actualizado.</p><p><code>F / EU-EN.txt</code></p></article>

<article><h3>R35 · Logs locales de JavaFX</h3><small>Petición de cierre &nbsp; · &nbsp; C07 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>AppLog y HttpLog</strong> · AppLog y HttpLog, UTF-8, cinco archivos de 5 MiB, logs/ excluido</p><p>Escritura, privacidad y fallo forzado. Rotación en logs-javafx.</p><p><code>F / logs-control.txt</code></p></article>

<article><h3>R36 · Java 21 y misma aplicación Windows/Linux</h3><small>P §4.8, V §§8.3, 13.5.1 R3-21 &nbsp; · &nbsp; D01 &nbsp; · &nbsp; Implementado, pendiente de verificar</small><p><strong>Launcher y Maven Shade</strong> · Fat JAR 1.0.0 único con nativos Windows y Linux x86-64</p><p>Compilación multiplataforma confirmada por el usuario. Ejecución del mismo JAR en ambos sistemas pendiente de acreditar.</p><p><code>R / pom.xml</code></p></article>
---
## 10. Entregables documentales

<article><h3>R37 · Instalación, requisitos, ejecución y configuración</h3><small>P §§4.1, 4.11, V R3-23 &nbsp; · &nbsp; D01 S01 &nbsp; · &nbsp; Parcialmente implementado</small><p><strong>Guía de instalación</strong> · Guía de instalación para Windows y Linux</p><p>Guía 1.0.0 actualizada. Falta acreditar instalación del mismo JAR en ambos sistemas.</p><p><code>R / docs/pdf/instalacion.pdf</code></p></article>

<article><h3>R38 · Manual de uso y evidencias reproducibles</h3><small>P §4.11, V R3-23/29 &nbsp; · &nbsp; U01 U02 &nbsp; · &nbsp; Implementado y verificado</small><p><strong>Manual de usuario</strong> · Manual de usuario con 21 apartados</p><p>21 apartados y 16 capturas identificadas.</p><p><code>R / docs/pdf/usuario.pdf</code></p></article>

<article><h3>R39 · Manual técnico y justificación de persistencia</h3><small>P §§4.5–7, 4.11, V §§7, 14 &nbsp; · &nbsp; C01 K01 &nbsp; · &nbsp; Parcialmente implementado</small><p><strong>Manual técnico del cliente</strong> · Manual técnico JavaFX con MVC, comunicación y recorrido del dato</p><p>Flujo HTTP y decisiones del escritorio. Persistencia interna externa.</p><p><code>R / docs/pdf/tecnico.pdf</code></p></article>

<article><h3>R40 · UML y anexos</h3><small>P §§4.2, 4.11, V §§8.5, 14.2 &nbsp; · &nbsp; C01 D01 &nbsp; · &nbsp; Parcialmente implementado</small><p><strong>Atlas UML y fuentes PlantUML</strong> · 24 diagramas de escritorio en PlantUML y SVG</p><p>24 diagramas. Pendiente contrato y anexos de equipo.</p><p><code>R / docs/uml/README.md</code></p></article>
---
## 11. Defensa y alcance

<article><h3>R41 · Explicación pública del código</h3><small>P §4.8 y anexo II &nbsp; · &nbsp; C01 S04 &nbsp; · &nbsp; Pendiente</small><p><strong>Controladores y repositorio HTTP</strong> · Recorrido disponible para preparar la defensa</p><p>Material de apoyo disponible. Falta defensa pública.</p><p><code>R / docs/pdf/tecnico.pdf</code></p></article>

<article><h3>R42 · Logs del servidor, repositorio, CI/CD y trazabilidad</h3><small>P §§4.9–10, V §§11–13 &nbsp; · &nbsp; K01 &nbsp; · &nbsp; Dependencia de otro módulo</small><p><strong>Responsabilidad del equipo</strong> · Evidencia de colaboración y diagnóstico del servicio.</p><p>Faltan trazas de integración y revisión de CI/CD.</p><p><code>R / CUMPLIMIENTO-FINAL-DEIN.md</code></p></article>

<article><h3>R43 · Historial gráfico, sustituir un elemento de galería o vídeo, modo cine, intercambio XML o binario independiente</h3><small>Acuerdo del equipo &nbsp; · &nbsp; U01 U02 &nbsp; · &nbsp; Fuera del alcance acordado</small><p><strong>Delimitación de interfaz</strong> · Descartados. Se conservan el retrato sustituible, el CRUD XML y el último resultado</p><p>Exclusiones del acuerdo. Pendiente de contraste contractual.</p><p><code>R / CUMPLIMIENTO-FINAL-DEIN.md</code></p></article>

Las filas R26–R31 y R42 mantienen el alcance y las dependencias del equipo. No se ha certificado la integración de otros clientes. El inventario enlazado desde docs/TRAZABILIDAD.md permite abrir las evidencias del proyecto.