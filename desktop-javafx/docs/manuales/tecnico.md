## 1. Alcance y criterios de aceptación
El Anuario Digital de Hogwarts permite consultar y administrar fichas de la comunidad educativa desde un escritorio Windows o Linux. El usuario busca una persona, comprueba los datos vigentes, solicita cambios y puede obtener documentos para compartirlos. DEIN comprende la interacción, el modelo del cliente y la comunicación con FastAPI.

### 1.1 Funciones y fronteras
|Necesidad|Respuesta del cliente|Referencia|
|---|---|---|
|Localizar un miembro|Nombre, casa, rol y especie, listado paginado y detalle|U01 · S02|
|Mantener la ficha|Alta, edición parcial y baja. Retrato, galería, vídeo, Magia y ubicación|S03–S08|
|Obtener documentos|Ficha individual, listado filtrado y CSV completo|C05 · S09–S10|
|Mantener la sesión|Salud, recarga, sincronización y preferencias|S01 · S11–S13|

### 1.2 Requisitos de calidad
La interfaz debe seguir respondiendo mientras se consulta la red. Una respuesta atrasada no debe sustituir la consulta actual. El cliente debe distinguir la ausencia de datos de una indisponibilidad, conservar borradores y pedir confirmación en cambios sensibles. El teclado, los indicadores de foco y el texto de los errores complementan el color.

La distribución 1.0.0 utiliza un Fat JAR con nativos para Windows y Linux x86-64. Los permisos locales, las bibliotecas del sistema y los códecs requieren comprobaciones por sistema. El plazo de una petición y el tamaño de un archivo se limitan para evitar esperas indefinidas y entradas inadecuadas.

### 1.3 Fuentes y límites
El pliego §4.8 y el anexo II vinculan la interacción con RA1, RA2, RA4, RA5 y RA7. El §4.11 asigna la documentación a RA6. La propuesta v2.1 §§8 y 14.2 concreta las vistas y UML. El contrato CT-ANUARIO-R3-2026 y sus anexos A–I no constan como documentos independientes. Queda pendiente su contraste.

> Los códigos U, C, S, K y D remiten al atlas UML. La matriz de trazabilidad identifica la evidencia y el estado de cada requisito.
---
## 2. Arquitectura y responsabilidades
El cliente organiza la presentación según MVC. La vista describe la escena y emite eventos. Los controladores deciden qué operación iniciar y cómo representar el resultado. Los modelos describen los datos que la interfaz necesita. Los repositorios encapsulan el acceso a las fichas y los servicios preparan transferencias e informes.

### 2.1 Mapa del código
La raíz Java es `src/main/java/es/legadoescamado/anuario`. Los nombres de la tabla son relativos a ella.

|Paquete o recurso|Responsabilidad y tipos de referencia|
|---|---|
|Raíz|Launcher delega en AnuarioApp. AppLog registra el ciclo de vida y los resultados técnicos.|
|ui|ShellController coordina las secciones. StudentsController gestiona consultas y formularios. StudentDetailController organiza las pestañas. ReportsController gestiona documentos.|
|characters|CharacterProfile representa una ficha. CharacterRepository, MagicRepository, LocationRepository y MediaRepository delimitan las operaciones. MemberEligibility concentra la elegibilidad.|
|api|ApiClient prepara solicitudes y transforma respuestas. ApiFailure interpreta errores. Transfers negocia capacidades, exporta e inicia lotes. HttpLog registra metadatos técnicos.|
|config|ApiConfiguration valida la dirección del servicio. Texts proporciona el idioma activo y sus recursos.|
|reports|ReportPreparation reúne datos. ReportData los adapta. JasperReportsService genera bytes. ReportPdf representa el documento, su vista previa y la exportación.|
|Recursos|FXML, CSS, imágenes, catálogos JSON, traducciones y plantillas JRXML se cargan desde el classpath.|

### 2.2 Ensamblaje
ShellController crea los colaboradores y configura los controladores obtenidos de FXMLLoader. La implementación remota recibe ApiClient y un proveedor de URL. En demostración, MockCharacterRepository usa recursos de prueba y un almacén independiente. Los cuatro contratos permiten reutilizar las vistas. Las operaciones que requieren el servidor, como importar, se desactivan en demostración.

**Lectura complementaria** · C01, C02 y K01. El diagrama de componentes resume las dependencias externas del escritorio.
---
## 3. Arranque, navegación y estado
### 3.1 Inicio y parada
1. El complemento JavaFX de Maven arranca AnuarioApp. El manifiesto de distribución señala a Launcher, que delega en AnuarioApp.main.
2. En start(Stage), AppLog.start prepara los registros. Se conserva el manejador anterior de excepciones del hilo y se instala el registro de fallos no controlados.
3. FXMLLoader carga ui/fxml/shell.fxml con Texts.bundle(). El título de la ventana se enlaza a windowTitleProperty(). Se configuran el icono, la barra y el tamaño.
4. AnuarioApp instala navegación de teclado y control del cierre. Una confirmación abierta o un borrador pueden interrumpir la salida. Al mostrar la ventana, startMonitoring() inicia la vigilancia de la conexión.
5. stop() detiene multimedia y monitorización, restaura el manejador y finaliza el registro. Un cierre forzado del proceso puede impedir el último apunte.

### 3.2 Navegación interna
Section identifica Inicio, Comunidad educativa, Multimedia, Informes, Sincronización, Configuración y Acerca de. Las tarjetas y el menú llaman a navigate(). El controlador consulta si debe conservar un formulario o una edición de pestaña antes de cambiar la sección. showSection() selecciona el contenido que presenta el visor central.

En la página de estudiantes conviven el listado, la ficha y el formulario. La selección se identifica mediante UUID. El buscador, la página y el orden pertenecen a la consulta. La navegación a Multimedia reutiliza la selección de miembros para llegar a los medios de una ficha.

### 3.3 Trabajo asíncrono
Las consultas devuelven CompletionStage o CompletableFuture. Las continuaciones que actualizan nodos vuelven al hilo gráfico con Platform.runLater. En informes se emplean tareas JavaFX con progreso y cancelación. Los contadores de petición y las referencias a trabajos en curso permiten ignorar resultados caducados. Cancelar la espera local no permite deducir si una escritura remota se completó.

> S01 y C03 muestran el ciclo inicial y el reparto entre controladores. S11 explica cuándo se difiere una recarga.
---
## 4. Construcción de la interfaz
### 4.1 Vistas y estilos
Los recursos de interfaz se encuentran en `src/main/resources/es/legadoescamado/anuario/ui`. Los identificadores fx:id asocian los campos de los controladores a nodos. Las claves con el prefijo % se resuelven al cargar el FXML. Los controles creados desde Java emplean Texts.tr cuando el texto es traducible.

|Vista|Decisión de presentación|
|---|---|
|shell.fxml y window-title-bar.fxml|Barra lateral y panel de Inicio. La barra personalizada permite controlar la ventana. El argumento --title-bar=native solicita la barra del sistema.|
|students.fxml y student-detail.fxml|Tabla, filtros, acciones y pestañas. El formulario StudentForm se construye en Java como BorderPane.|
|student-magic.fxml, student-location.fxml y student-media.fxml|Vistas especializadas con carga y acciones ligadas a la ficha activa.|
|reports.fxml, sync.fxml y settings.fxml|Preparación de documentos, acciones del servicio y preferencias.|
|content-status.fxml y about.fxml|Estados de carga o indisponibilidad e información de la aplicación.|

### 4.2 Adaptación a la pantalla
ResponsiveLayout toma como referencia un mínimo de 1000 × 720 y el área disponible. El cálculo parte de 14 px y limita el factor de escala entre 0,93 y 1,34. El panel central admite desplazamiento. F11 alterna la pantalla completa y mantiene la navegación lateral. Deben revisarse etiquetas extensas en los tres idiomas y al cambiar el escalado del sistema.

### 4.3 Componentes compartidos
theme.css establece la base visual y los colores por casa. Las hojas específicas de estudiantes, multimedia, informes y sincronización delimitan estilos por vista. ConfirmationDialog presenta el contexto y devuelve el foco tras cerrar. En operaciones destructivas se prioriza Cancelar. ContentStatusController centraliza estados de indisponibilidad y reintento. Los selectores de archivo y carpeta pertenecen al sistema operativo.

**Referencia** · C03 y manual de usuario, apartados 2–4.
---
## 5. Conexión y protocolo HTTP
### 5.1 Dirección y salud
ApiConfiguration acepta una URL HTTP o HTTPS con servidor. Rechaza credenciales integradas, consultas, fragmentos y puertos inválidos. Normaliza el sufijo /api/v1 y la barra final para resolver rutas relativas, incluido un prefijo de despliegue. settingsFile() identifica el archivo. save() escribe primero un temporal.

La dirección de respaldo procede de la propiedad anuario.api.base-url, después de ANUARIO_API_BASE_URL y finalmente de http://127.0.0.1:8000. El arranque lee la preferencia guardada. Probar una dirección en Configuración y guardarla son acciones diferentes.

ShellController.checkConnection() invoca ApiClient.checkHealth(). El lateral representa disponibilidad, degradación o desconexión a partir del servicio y sus dependencias. El monitor usa un intervalo de 30 segundos. Una respuesta de salud no garantiza que cada operación esté publicada. Transfers.routes() y supportsMagic() contrastan las capacidades necesarias con OpenAPI.

### 5.2 Transporte y tiempos
|Operación|Límite configurado|Consecuencia práctica|
|---|---|---|
|Conexión y JSON ordinario|4 segundos|Si una escritura agota el plazo, releer antes de repetir.|
|Consulta de rutas en Transfers y CSV|30 segundos|Comprobar el destino y el servicio si no aparece el archivo.|
|Carga y descarga de medios en ApiClient|3 minutos|El tiempo es independiente del límite de duración del vídeo.|
|Petición de importación|15 minutos|La ventana sigue operativa. Evitar iniciar otro lote si el resultado es incierto.|

### 5.3 Representación
HttpClient envía solicitudes asíncronas. Jackson ObjectMapper interpreta JSON y los nodos construidos por HttpCharacterRepository distinguen un atributo omitido de un valor nulo explícito. Los UUID identifican recursos. Los ETag identifican versiones. Las transferencias binarias usan cuerpos de archivo, sin incrustar los bytes en el JSON del personaje.

**Referencia** · C06, S01 y guía de instalación §4.
---
## 6. Operaciones HTTP del cliente
Las rutas parten de la base configurada. **P** equivale a `/api/v1/personajes`, **F** a `P/{uuid}` y **M** a `/api/v1/multimedia/{uuidMedio}`. Los identificadores entre llaves son variables. La tabla distingue condiciones impuestas por el cliente de simples confirmaciones visuales.

|Método|Ruta|Finalidad|Concurrencia o condición|
|---|---|---|---|
|GET|/api/v1/health|Salud y dependencias|Lectura sin etiqueta previa|
|GET|/openapi.json|Capacidades de Magia y transferencias|Lectura por base|
|GET|P|Búsqueda, listado e informes|Páginas, filtros y control de resultados caducados|
|GET|F|Detalle y estado GPS|Captura el ETag del personaje|
|POST|P|Alta de miembro|Sin If-Match. Se espera 201|
|PATCH|F|Cambios parciales|If-Match del personaje|
|DELETE|F|Baja de miembro|Confirmación local, sin If-Match|
|PUT|F/ubicacion|Guardar o retirar con null|If-Match del personaje|
|GET|F/magia|Consultar complemento|Contrasta revisión y ETag propios|
|PUT|F/magia|Crear complemento|Relectura de ausencia, sin If-Match|
|PATCH|F/magia|Cambiar campos|If-Match de revisión XML|
|DELETE|F/magia|Retirar complemento|Relectura y comparación, sin If-Match|
|GET|F/multimedia|Inventario de medios|Lectura de referencias y revisiones|
|POST|F/multimedia/perfil|Añadir o cambiar foto|Multipart, sin etiqueta previa|
|POST|F/multimedia/imagenes|Añadir a galería|Un envío por archivo|
|POST|F/multimedia/videos|Añadir vídeo|Multipart, sin etiqueta previa|
|GET|M/contenido|Descargar binario|UUID del medio|
|DELETE|M|Retirar un medio|If-Match si consta revisión del medio|
|GET|/api/v1/exportaciones/csv|CSV completo|Independiente de filtros|
|POST|/api/v1/importaciones|Iniciar sincronización|Confirmación y bloqueo local de duplicados|

En las secuencias se abrevia el prefijo común /api/v1. Las URL de imágenes devueltas por el catálogo pueden variar. El mapa utiliza un proveedor externo.
---
## 7. Concurrencia y tratamiento de errores
### 7.1 Cuatro identidades distintas
La ficha conserva el UUID durante su vida. RemoteVersion registra el origen y la etiqueta del detalle leído. Para actualizar, versionFor comprueba que la versión procede del servicio actual y que el ETag contiene un entero positivo entre comillas. Al cambiar de servidor, el cliente debe solicitar datos nuevos.

|Objeto modificado|Valor que debe seguir vigente|
|---|---|
|Personaje o ubicación|ETag del detalle del personaje. La ubicación también contrasta el estado que se estaba editando.|
|Complemento mágico|Revisión independiente obtenida al consultar Magia.|
|Archivo multimedia|UUID del archivo y, si está disponible, su revisión para la baja.|

La confirmación de una baja relacional no protege frente a cambios remotos simultáneos. En Magia, comparar antes de eliminar reduce el riesgo, pero sigue existiendo un intervalo entre la lectura y la baja.

### 7.2 Resolución de incidencias
|Señal|Interpretación y actuación|
|---|---|
|400 o 422|Revisar el campo y el diagnóstico de validación. Evitar descartar el borrador.|
|404|Distinguir miembro ausente, ruta inexistente y complemento todavía sin crear.|
|409|Consultar la versión vigente. Verificar los cambios propios y ajenos antes de reintentar.|
|413|Revisar el límite de tamaño del medio concreto.|
|503 o desconexión|Comprobar salud y dirección. Conservar datos introducidos y reintentar la consulta cuando se recupere el servicio.|
|Tiempo agotado o respuesta incompatible|Distinguir fallo de transporte y de protocolo. Buscar el recurso antes de volver a enviar una creación.|

ApiFailure traduce errores de servicio y acota la referencia de diagnóstico. StudentForm.showSaveFailure() permite revisar el conflicto. reviewVersion() obtiene la ficha actual y rebase() permite revisar el borrador contra esa base antes de guardar. El estado uncertainCreate evita repetir un alta cuyo resultado se desconoce.

**Recorridos** · S04 y S05. No reutilizar la etiqueta de otra ficha ni sustituirla por el UUID.
---
## 8. Comunidad y consulta paginada
### 8.1 Quién aparece
MemberEligibility admite un nombre no vacío, una de las casas Gryffindor, Slytherin, Ravenclaw o Hufflepuff y un rol reconocido de Estudiante, Profesor, Director o Subdirector. La vigencia institucional depende del origen. El cliente no puede demostrar por estos campos si una persona sigue vinculada.

### 8.2 Construcción de la consulta
1. StudentsController toma el nombre, la casa, el rol, la especie, el orden y la página. El campo de texto espera 220 ms tras una modificación para reducir peticiones sucesivas.
2. La consulta combina los criterios. HttpCharacterRepository.search() codifica los parámetros nombre, casa, rol y especie cuando corresponden. La primera página HTTP es 1, mientras que el índice del cliente empieza en 0.
3. searchMembers() solicita lotes de 100, comprueba la coherencia de los totales y de los identificadores, aplica la elegibilidad y obtiene el subconjunto visible. La diferencia entre página remota y página visible evita huecos derivados de perfiles excluidos.
4. La tabla presenta 5, 10 o 20 filas por página, con 10 inicialmente. Si la página deja de existir, se retrocede a la última válida. Una consulta sin coincidencias presenta un aviso distinto del de una lista sin miembros.

### 8.3 Decisiones de alcance
El nombre es el criterio de búsqueda textual. Los alias existentes se conservan en CharacterProfile y en la edición. No hay un editor específico ni un buscador de alias. El filtro Sin casa queda fuera del acuerdo local. La opción de especie sin especificar se reserva a la demostración porque el repositorio HTTP no admite esa consulta.

### 8.4 Selección persistente
Al recargar se guarda el elemento previo y se busca su UUID en el resultado. No se asigna el elemento que ocupa por casualidad la misma posición. Si el registro desaparece, la tabla queda sin esa selección. Cambiar los filtros inicia una nueva consulta.

**Referencia** · C02, S02 y S11. Pruebas HttpCharacterRepositoryTest y DashboardTest.
---
## 9. Ciclo de una ficha
### 9.1 Alta y consulta
StudentForm valida el nombre tras eliminar espacios extremos. El máximo es de 160 puntos de código. La persona debe tener casa y rol. Para una creación se ejecuta save() sin confirmación de sustitución. La respuesta 201 proporciona la identidad definitiva. openDetail() solicita el detalle mediante loadDetail() y StudentDetailController.showProfile() distribuye los datos.

### 9.2 Valores del catálogo
|Dato|Tratamiento|
|---|---|
|Nacimiento|Una sugerencia provisional puede ser texto incompleto. La fecha confirmada es LocalDate y se transmite en formato ISO. Se rechazan fechas futuras. Al confirmar una fecha existente se limpia la sugerencia provisional cuando procede.|
|Nacionalidad|NationalityCatalog y NationalityPicker separan la sugerencia de los valores confirmados. Se admiten varias elecciones. Una lista vacía expresa la retirada de valores confirmados.|
|Especie|SpeciesCatalog distingue etiquetas visibles, valor del catálogo y variantes. El selector permite elegir o introducir el valor admitido por el formulario.|
|Género y descripción|El formulario conserva los valores de origen si no se modifican. Para un campo opcional, retirar el valor requiere distinguir el borrado de la omisión.|

### 9.3 Edición y baja
En la lista conectada, editFromList() obtiene el detalle por UUID antes de abrir el editor. De esta forma el formulario dispone de la versión y los campos que no forman parte del resumen.

Al modificar se compara el formulario con la copia original. Sin diferencias, el usuario recibe un aviso. Con diferencias, ConfirmationDialog presenta el resumen. El repositorio genera PATCH con los campos afectados y la versión vigente. La respuesta actualiza la ficha y se solicita de nuevo la lista.

Para eliminar, el diálogo identifica al miembro. Solo la confirmación activa la baja. El repositorio comprueba elegibilidad y origen antes de emitir DELETE. Ante un fallo de respuesta se debe consultar el UUID antes de decidir si hay que repetir.

> En fase 2, el proceso 20364 cerró la ventana y el proceso 16304 abrió nuevamente la misma ficha. La API devolvió los mismos valores. Tras la baja devolvió 404. La comprobación no incluye propagación a otros clientes.
---
## 10. Fotografías, galería y vídeo
### 10.1 Identidad y transferencia
Una fotografía de perfil se distingue de una imagen de galería por su tipo. StudentMediaController consulta findMedia() y presenta los elementos de la ficha activa. Cada MediaRepository.Item puede incorporar el UUID del archivo, referencia, tipo MIME, tamaño y revisión. Una referencia externa no implica permiso para eliminarla.

|Medio|Límites de la integración|Selección|
|---|---|---|
|Perfil|JPEG o PNG, hasta 25 MiB|Una imagen. Cambiar sustituye el retrato.|
|Galería|JPEG o PNG, hasta 25 MiB por archivo|Una o varias. Se tramita cada envío.|
|Vídeo|MP4 o WebM, hasta 50 MiB y 60 segundos|Uno por operación en modo API. La demostración selecciona MP4.|

MediaFileValidation.check() revisa la selección. El repositorio comprueba archivos y tamaños antes del POST multipart. En la ruta remota el servidor determina la aceptación final del contenido y la duración. En demostración interviene VideoProbe.duration(). Tras un error en una selección múltiple conviene volver a consultar qué elementos se guardaron.

### 10.2 Caché y descarga
ProfilePhotoCache identifica las copias por la referencia exacta y conserva PNG bajo `user.home/.anuario/fotos-api`. Una URL distinta puede generar otra copia. Las miniaturas se cargan de forma asíncrona. Si no hay retrato utilizable la interfaz dispone de una representación alternativa.

Para descargar se elige carpeta mediante DirectoryChooser. safeName() sanea el nombre y la extensión. Una colisión pide permiso para sustituir. La eliminación identifica el archivo, adjunta la revisión si se conoce y solicita el detalle actualizado.

> En fase 2 el SHA-256 del retrato descargado coincidió con el original. La ruta de origen se suministró a importFiles(). La interacción nativa queda pendiente. Véanse C04 y S06.
---
## 11. Reproductor y recursos
### 11.1 Del medio al visor
1. viewVideo() construye el visor y sus controles. La referencia de contenido y el archivo de trabajo se resuelven sin bloquear la interfaz.
2. En modo remoto, playbackSource() crea un archivo temporal con extensión .mp4 o .webm. El repositorio descarga allí el contenido. En demostración se usa la referencia local.
3. Media describe el origen. MediaPlayer gestiona reproducción y posición. MediaView presenta el fotograma respetando la proporción. Los controles se habilitan según la disponibilidad del reproductor.
4. VideoControls enlaza los estados e indicadores de tiempo, volumen, silencio, pausa y pantalla completa. El control de posición permite saltos de cinco segundos con las flechas horizontales en el contexto del visor.

### 11.2 Liberación
Cerrar el visor o cambiar de ficha obliga a desasociar la vista y liberar MediaPlayer mediante dispose(). La transferencia y la referencia al archivo temporal se gestionan por separado. La retirada del archivo se realiza fuera del hilo gráfico y, si el sistema aún lo bloquea, se solicita su eliminación al salir.

### 11.3 Diagnóstico de compatibilidad
Un formato admitido para subida puede requerir un decodificador ausente en el equipo. Si el usuario puede descargar y no reproducir, comprobar primero la copia, el estado del visor, el tipo de archivo y la salida de sonido. Registrar sistema, arquitectura, JDK, JavaFX y momento del error.

Durante la fase 3, dos MP4 locales produjeron MediaException sin causa aislada. El usuario confirmó después la reproducción correcta en el Fat JAR específico de Windows 1.0.0. Falta acreditar la reproducción con el mismo Fat JAR multiplataforma en ambos sistemas.

**Referencia** · Manual de usuario §10 y guía de instalación §6. El control de duración de subida y la reproducción local son verificaciones independientes.
---
## 12. Complemento de Magia
### 12.1 Consulta y ausencia
La pestaña Magia solicita el complemento del UUID activo. supportsMagic() consulta el contrato publicado. El repositorio intercambia JSON con el servicio que gestiona el documento XML. El cliente no abre una conexión al motor XML ni construye manualmente un documento para importarlo.

Si el GET responde 404 con COMPLEMENTO_XML_NO_ENCONTRADO, findMagic() devuelve ausencia y puede ofrecerse el alta. Un personaje inexistente y un fallo del servicio deben conservar su propio diagnóstico.

### 12.2 Contenido
|Campo|Validación del repositorio remoto|
|---|---|
|Patronus|Obligatorio. Límite de 100 caracteres.|
|Historia ampliada|Obligatoria. Límite de 10 000 caracteres.|
|Varitas|Lista opcional. En el alta se introduce una por línea, con un máximo de 300 caracteres por descripción.|

### 12.3 Escritura y conflictos
En el alta se verifica que el complemento siga ausente antes del PUT. Al editar, writeMagic() construye el PATCH a partir de las diferencias. Si se modifica la colección de varitas se transmite la lista resultante. La revisión positiva se expresa en If-Match y se contrasta con la etiqueta de la respuesta.

Al recibir un conflicto, StudentMagicController ofrece revisar el estado vigente. El borrador permite comparar los valores antes de decidir qué conservar. Eliminar una varita implica actualizar el documento. Dar de baja el complemento implica DELETE de todo el recurso.

Antes de la baja, el repositorio relee Magia. Si el documento ya no existe, la ausencia satisface la operación. Si ha cambiado, la comparación evita eliminar una revisión ajena. La petición final no incorpora If-Match.

**Evidencia** · S07, MagicRepositoryTest y la relectura de Patronus, historia y revisión tras el reinicio gráfico de fase 2.
---
## 13. Ubicación y cartografía
### 13.1 Formato de los datos
CharacterProfile.Ubicacion conserva latitud y longitud como BigDecimal, nombre del lugar, fecha de actualización y origen. El editor admite signo y punto o coma decimal. Exige entre uno y seis decimales si hay separador. Las coordenadas enteras también son válidas. La escala de almacenamiento del modelo es seis.

|Validación|Regla|
|---|---|
|Latitud|De −90 a 90, extremos incluidos.|
|Longitud|De −180 a 180, extremos incluidos.|
|Lugar|Nombre tras recortar espacios, entre 1 y 100 caracteres.|
|Metadatos|Se leen actualizada_en y origen. Entre los orígenes reconocidos figuran local e importacion.|

### 13.2 Consulta y modificación
StudentLocationController obtiene el perfil mediante findLocationProfile(). El estado vacío habilita el alta. La edición parte del valor actual. validateAndSave() muestra los errores por campo y solicita confirmación. changeLocation() comprueba el valor esperado y envía el PUT con el ETag del personaje.

Eliminar envía el literal JSON null a la misma ruta. El cliente procesa el perfil devuelto y su versión. Ante conflicto, la revisión de la ficha vigente precede a cualquier nuevo intento.

### 13.3 Proveedor de mapas
LocationMap centra la proyección en las coordenadas y presenta un marcador. MapTiles solicita teselas de OpenStreetMap y mantiene atribución visible. La caché guarda contenido y metadatos HTTP. Al caducar, usa ETag y Last-Modified si están disponibles. Un 304 permite reutilizar los bytes.

La carpeta predeterminada es datos-locales/map-cache. Con anuario.map.online=false se pueden validar los campos sin red cartográfica. Los enlaces a Google Maps abren el navegador del sistema. Una tesela ausente no equivale a una ubicación eliminada.

**Referencia** · S08 y LocationRepositoryTest. El cliente gestiona una ubicación por ficha y no ofrece búsquedas geográficas de conjunto.
---
## 14. Informes y vista previa
### 14.1 Preparación reproducible
ReportsController crea una tarea para el informe. ReportPreparation fija el extremo HTTP al iniciar el trabajo para evitar mezclar servidores. individual() obtiene el detalle del UUID. listing() recorre el conjunto filtrado en páginas de 100 y obtiene descripciones que faltan con grupos de hasta cuatro solicitudes.

Un segundo recorrido contrasta los identificadores, las versiones y los datos relevantes. Si el listado ha cambiado se interrumpe la preparación. El usuario puede regenerarlo desde datos vigentes. Una colección vacía se comunica antes de generar.

### 14.2 Plantillas
|Plantilla JRXML|Salida y datos|
|---|---|
|ficha_individual.jrxml|A4 vertical. Nombre, casa, rol, nacimiento, nacionalidad, especie, género, Patronus y varitas. Retrato opcional. No incluye galería ni historia ampliada.|
|listado_personajes.jrxml|A4 horizontal. Nombre, casa, rol, especie y descripción. Encabezado, fecha, filtros, total y paginación. Sin fotografías individuales.|

JasperReportsService carga las plantillas de /reports, las compila con JasperCompileManager y conserva el resultado por tipo. Prepara parámetros y adapta las filas con JRBeanCollectionDataSource. JasperFillManager rellena el informe. La marca de agua procede de hogwarts-marca-de-agua.png. Se atenúa con un factor alfa de 0,25 y cada plantilla determina su tamaño. El logotipo es un parámetro independiente.

### 14.3 De los bytes al PDF
ReportPdf verifica el documento y sus páginas con PDFBox. previewPage() renderiza una página bajo demanda. La navegación y el zoom se aplican a la vista. export() utiliza los mismos bytes, completa la extensión y publica el archivo tras la escritura temporal. Si falla la foto, el flujo individual permite generar sin retrato.

**Referencia** · C05 y S09. ReportPdfTest comprueba aspectos del documento. ReportPreparationTest se centra en coherencia, filtros y obtención de datos.
---
## 15. CSV y publicación de archivos
### 15.1 Qué se exporta
El CSV procede de GET /api/v1/exportaciones/csv. La consulta no incluye los filtros de pantalla. No se recompone a partir de las filas que el cliente considera elegibles. El listado PDF es la opción para un subconjunto filtrado.

### 15.2 Secuencia de publicación
1. ReportsController.chooseCsv() prepara el selector. saveCsv(null) comunica la cancelación. Una ruta sin la extensión esperada recibe .csv.
2. Si el archivo existe, ConfirmationDialog permite rechazar la sustitución. Al aceptarla, downloadCsv() deshabilita temporalmente el botón.
3. Transfers.csv() comprueba el estado HTTP 200 y decodifica de forma estricta en UTF-8. Para comparar la primera línea admite una marca BOM inicial. Exige la cabecera exacta que aparece debajo.
4. La escritura temporal conserva los bytes recibidos, incluidos tildes, saltos de línea y comillas. Al reemplazar se solicita movimiento atómico. La cláusula de limpieza retira el temporal si queda pendiente.

`id,nombre,casa,rol,descripcion`

### 15.3 Límites de la comprobación
Validar decodificación y cabecera no demuestra que todas las filas estén bien formadas. La comprobación de fase 2 comparó un CSV sintético con tildes, coma y comillas byte a byte. El PDF reutilizó una muestra existente. Al cancelar la sustitución permaneció el contenido de control. Al aceptar se recuperaron los bytes esperados.

Las pruebas suministraron el destino al controlador y comprobaron las confirmaciones de JavaFX. La apertura, navegación y cancelación dentro de las ventanas del sistema operativo siguen pendientes. El mismo límite se aplica a la elección de carpeta para descargar fotos y vídeos.

> Si el destino está protegido, bloqueado o no admite la operación solicitada, conservar el original y escoger una carpeta local con permisos de escritura. S10 detalla la secuencia.
---
## 16. Actualización y sincronización
|Acción|Trabajo solicitado|Efecto esperado|
|---|---|---|
|Actualizar datos del anuario|Volver a consultar FastAPI y comprobar la conexión.|Se ven los cambios ya guardados. No se inicia una importación.|
|Sincronizar con PotterDB|Tras confirmación, enviar POST sin cuerpo a /api/v1/importaciones.|El servicio tramita la operación y entrega un lote. Al completarse se solicita la recarga.|

### 16.1 Estado de la vista
reloadYearbook() crea el listado si aún no existe o invoca updateYearbook(). El controlador invalida fotografías en memoria y aplaza la recarga cuando un formulario está abierto. Al cerrarlo se procesa la espera pendiente. Si hay una ficha visible, refreshDisplayedData() comprueba el contexto antes de renovarla.

### 16.2 Control del lote
probe() comprueba la disponibilidad. confirmImport() pide autorización. startImport() rechaza reentradas, el modo de demostración y una base distinta a la capturada. Durante la petición marca importing, deshabilita el envío y muestra progreso.

SyncView.clearBatch() oculta el panel y limpia los tiempos y el estado anterior antes de enviar. Al terminar se restablece la disponibilidad y se contrasta el origen. showBatch() presenta resultados del lote recibido, incluidos registros, aceptados, rechazados y páginas. Un cuerpo de lote con estado fallido es diferente de un error de transporte sin lote válido.

La comprobación de la base al recibir la respuesta impide aplicar en la vista actual un resultado de otro servidor. Cambiar la dirección guardada también invalida las métricas.

### 16.3 Evidencia controlada
Con búsqueda Fase, rol Estudiante y página 2, el mismo UUID pasó de v0 a v1 tras recargar y a v2 al completar el lote. El intento duplicado produjo un solo POST. Se abrió un formulario durante la espera y se conservó su texto. Una segunda operación independiente respondió 503 y retiró las métricas. Una baja externa simulada limpió la selección.

**Alcance** · S11 y S12. Se probó el cliente con HTTP local controlado. No se ejecutó una importación completa en el servidor compartido.
---
## 17. Idiomas y accesibilidad
### 17.1 Una preferencia por sesión
Los recursos messages.properties, messages_eu.properties y messages_en.properties corresponden a castellano, euskara e inglés. El código y las evidencias de la fase 2 describían Texts y LanguagePreference con guardado de idioma y aplicación al reiniciar.

El README y el manual de usuario vigentes indican un cambio inmediato durante la sesión y arranque en castellano. Se documenta ese comportamiento de uso; los detalles internos del cambio y los diagramas C07 y S13 corresponden a la revisión anterior, pendiente de contraste con las fuentes actualizadas.

El nombre y los demás datos del catálogo se conservan. Por ejemplo, una persona llamada Inicio no debe cambiar de nombre al elegir English. TextsTest distingue etiquetas y valores. Los documentos generados conservan las limitaciones de idioma de sus plantillas.

### 17.2 Interacción accesible
|Mecanismo|Aplicación|
|---|---|
|AccessibleText|Nombre comprensible para controles cuyo icono no basta.|
|AccessibleHelp|Ayuda de formato y diagnóstico contextual mediante AccessibilitySupport.|
|LabelFor|Asociación explícita de la etiqueta al campo correspondiente.|
|Foco y contraste|CSS delimita el foco en tabla, botones, campos y acciones de multimedia. Los mensajes acompañan al color.|
|Teclado|KeyboardNavigation resuelve acciones por contexto. KeyTips muestra destinos disponibles al pulsar y soltar Alt. F1 abre la ayuda.|

### 17.3 Evidencia diferenciada
Las pruebas automáticas cubren pares de contraste seleccionados, etiquetas, ayudas, foco y atajos. El usuario comunicó recorridos con NVDA y Narrador en Windows, teclado en Linux y revisión del foco, contraste y KeyTips. No se atribuye a ese recorrido una comprobación posterior de los nuevos selectores de idioma ni una certificación WCAG.

**Referencia** · C07, S13 y ACCESIBILIDAD-DEIN.md. El manual de usuario §20 reúne los atajos principales.
---
## 18. Registro y diagnóstico local
### 18.1 Ciclo de escritura
AppLog.start() crea un registrador privado sin propagación a los manejadores superiores. En desarrollo localiza el POM ascendiendo desde las clases. En distribución toma el directorio del JAR. DiskHandler crea logs/ cuando publica y añade cada entrada UTF-8 a anuario.log. AppLog.stop() registra el cierre y retira el manejador.

El formato contiene fecha, hora con milisegundos y desplazamiento horario, nivel, componente y descripción. Los saltos internos se sustituyen por espacios. Las respuestas HTTP pueden incluir una referencia de petición saneada.

|Nivel|Interpretación habitual|
|---|---|
|DEBUG|Consulta GET completada y duración.|
|INFO|Arranque, cierre o modificación completada.|
|WARN|Respuesta 4xx o incidencia recuperable.|
|ERROR|Excepción, falta de respuesta o estado HTTP de servidor 5xx.|

### 18.2 Retención y privacidad
Antes de superar 5 MiB se desplazan las copias. El archivo .1 es el anterior más reciente y .4 el más antiguo. Se conservan como máximo cinco, incluido el activo. Una entrada individual mayor que el límite se omite.

HttpLog clasifica la ruta por recurso y registra método, estado y milisegundos. AppLog.event() incorpora el tipo de excepción sin copiar su mensaje ni la traza. Los llamadores deben entregar descripciones técnicas, nunca contenidos del formulario o credenciales. La exclusión logs/ en .gitignore evita incorporaciones ordinarias al repositorio.

### 18.3 Fallo de escritura
El manejador emite una advertencia y permite continuar. En la prueba se sustituyó el directorio esperado por un archivo en un entorno desechable. La aplicación abrió el catálogo. En siete sesiones con registro hubo siete inicios y cierres. No aparecieron los marcadores sensibles buscados en la muestra.

**Diagnóstico** · Correlacionar hora, componente y referencia de petición. Facilitar solo líneas revisadas y necesarias para reproducir el incidente.
---
## 19. Pruebas y mantenimiento
|Nivel|Evidencia disponible|Qué permite concluir|
|---|---|---|
|Unitario|TextsTest, StudentFactsTest, SpeciesCatalogTest, MediaFileValidationTest|Reglas de presentación, traducciones y validación.|
|Repositorio y transporte|ApiClientTest, HttpCharacterRepositoryTest, MagicRepositoryTest, LocationRepositoryTest, MediaRepositoryTest y TransfersTest|Contratos, cuerpos, versiones y tratamiento de errores en casos dirigidos.|
|Gráfico|DashboardTest, AccessibilityContrastTest, StudentMediaControllerTest y capturas de fase 2|Interacción, estados, etiquetas y comprobaciones de contraste delimitadas.|
|HTTP controlado|Verifica.java y ES-sync.txt en las evidencias de fase 2|Recarga, selección, filtros, borradores, doble envío y fallo simulado.|
|Integración real|Aula2.java, antes.json, despues.json, retrato.sha256 y baja-api.txt|Ciclo de una ficha autorizada, dos procesos gráficos y verificación final 204/404.|

Los resultados se reutilizan con su alcance original. No se ha ejecutado una suite general para preparar estos documentos. Los programas de evidencia pueden contener escrituras específicas de ensayo. No deben relanzarse sobre el servicio compartido.

### 19.1 Criterio de mantenimiento
1. Localizar la fila de la matriz y el contrato afectado. Revisar la petición y la transformación de respuesta antes de tocar la presentación.
2. Reproducir con datos ficticios. Para errores que puedan dejar una escritura incierta, comprobar el UUID antes de reintentar.
3. Limitar la regresión al comportamiento modificado. Conservar evidencia previa y anotar entorno, origen de datos, resultado esperado y observado.
4. Revisar textos en los tres idiomas, teclado, foco y ayudas. Actualizar diagramas y capturas si cambian las relaciones o controles.

**Límites** · La integración entre clientes, la vigencia, la disponibilidad de retratos externos y la recuperación del origen siguen condicionadas por otros participantes. La defensa pública del código corresponde al equipo DEIN.
---
## 20. Construcción y distribución
### 20.1 Dependencias fijadas en pom.xml
|Tecnología|Versión|Función|
|---|---|---|
|JDK|21|Compilar y ejecutar el cliente.|
|JavaFX|21.0.10|Controles, FXML y reproducción multimedia.|
|Jackson|2.21.7|Lectura y escritura del contrato JSON.|
|JasperReports|7.0.6|Preparación, compilación y exportación de informes.|
|PDFBox|3.0.7|Inspección y renderizado de PDF.|
|JUnit|5.12.1|Casos de prueba.|
|JavaFX Maven Plugin|0.0.8|Lanzamiento en desarrollo.|
|Maven Shade Plugin|3.6.1|Agrupación de aplicación y dependencias.|

### 20.2 Recursos y ejecución
El POM filtra src/main/metadata para resolver 1.0.0 en anuario.properties y conserva src/main/resources. El complemento JavaFX utiliza AnuarioApp. Maven Shade configura Launcher como entrada, combina servicios y extensiones JasperReports y conserva avisos de licencia. El perfil multiplataforma activa los nativos Windows (win) y Linux (linux) de JavaFX Graphics y Media, con clasificador all-multiplataforma.

### 20.3 Fat JAR multiplataforma
Construcción desde la raíz con Java 21 y Maven:

~~~bash
mvn package -Pmultiplataforma -DskipTests
java -jar target/desktop-javafx-1.0.0-all-multiplataforma.jar
~~~

El mismo archivo se distribuye para Windows y Linux x86-64. La JVM Java 21 y las bibliotecas gráficas y multimedia del sistema son requisitos externos. No incluye una instalación del JDK.

**Validación** · El usuario confirmó la compilación del Fat JAR multiplataforma y el funcionamiento del Fat JAR específico de Windows 1.0.0. Falta acreditar el arranque y reproducción del mismo archivo multiplataforma en los dos sistemas. D01 representa el despliegue; consulta la guía de instalación para el procedimiento de aceptación.

**Fuentes** · Pliego §§4.8 y 4.11 y anexo II, propuesta v2.1 §§7–8 y 14, pom.xml, src/main, src/test, README.md, ACCESIBILIDAD-DEIN.md y CUMPLIMIENTO-FINAL-DEIN.md.
