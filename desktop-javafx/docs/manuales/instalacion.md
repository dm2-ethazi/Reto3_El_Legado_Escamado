## 1. Modalidades y requisitos
Esta guía permite ejecutar el proyecto desde sus fuentes y utilizar la distribución 1.0.0: un único Fat JAR para Windows y Linux x86-64, con Java 21. La compilación está confirmada; la aceptación del mismo archivo en ambos sistemas debe acreditarse por separado.

|Elemento|Desarrollo con Maven|Distribución 1.0.0|
|---|---|---|
|Java|JDK 21 con java y javac|JVM Java 21 (x86-64)|
|Maven|3.9 o posterior recomendado en README|No se necesita para ejecutar el Fat JAR|
|JavaFX|Maven resuelve controles, FXML y medios 21.0.10|Nativos Windows y Linux x86-64 incluidos|
|Entorno|Sesión gráfica, fuentes legibles y salida de audio para vídeo|Mismos requisitos de escritorio y reproducción|
|Conexión|Repositorio Maven para dependencias no almacenadas. FastAPI para el anuario compartido|Dirección de FastAPI facilitada por el equipo|
|Permisos|Lectura de fuentes y escritura en target, caché local de Maven, preferencias y registros|Lectura del paquete, escritura para preferencias, descargas, cachés y registros|

### 1.1 Punto de partida
La raíz del proyecto contiene pom.xml, src/main/java, src/main/resources y src/main/metadata. Abre esa carpeta en el equipo de destino. No elijas una carpeta histórica de validación. En un entorno de desarrollo, un JDK instalado en el sistema puede ser distinto del que selecciona el IDE.

### 1.2 Qué debe proporcionar el equipo
Solicita la URL base habilitada para el anuario y confirma si las operaciones de escritura están autorizadas. Para practicar una consulta no necesitas acceso directo a los motores de datos. El mapa utiliza la red de forma independiente.

> El objetivo de diseño para la ventana parte de 1000 × 720. Si el espacio útil es escaso, maximiza la aplicación y revisa el escalado del escritorio.
---
## 2. Preparar Windows
### 2.1 Herramientas
1. Instala el JDK 21 y Maven 3.9 o posterior para la arquitectura del equipo. Si hay varias instalaciones, apunta JAVA_HOME a la carpeta del JDK y asegúrate de que sus ejecutables y los de Maven están disponibles en Path.
2. Abre una sesión nueva de PowerShell. Ejecuta las comprobaciones siguientes.

~~~powershell
java -version
javac -version
mvn -v
~~~

Verifica que los dos primeros comandos indiquen la versión principal 21. En la salida de Maven revisa también Java version y Java home. Si Maven usa otro JDK, corrige el entorno o el ejecutor del IDE antes de continuar.

### 2.2 Carpeta del proyecto
En PowerShell conserva las comillas y usa una ruta literal si la carpeta contiene espacios o paréntesis.

~~~powershell
Set-Location -LiteralPath 'C:\ruta\al\proyecto\desktop-javafx'
Test-Path -LiteralPath '.\pom.xml'
~~~

El segundo comando debe devolver True. En otro equipo sustituye la ruta por la carpeta que contiene el POM principal.

### 2.3 IntelliJ IDEA
Abre el pom.xml principal como proyecto Maven. Configura el SDK del proyecto y la JVM del ejecutor Maven con Java 21. Sincroniza las dependencias y localiza el objetivo javafx:run. Revisa el directorio de trabajo si las preferencias guardadas no coinciden con las que muestra la terminal.

**Continuación** · El apartado 3 incluye el arranque común. Para el reproductor, revisa las bibliotecas y la salida de sonido en el apartado 6.
---
## 3. Preparar Linux y ejecutar desde fuentes
### 3.1 Linux
Instala un JDK 21 y una versión de Maven compatible mediante el procedimiento de tu distribución. Comprueba que tienes una sesión gráfica activa y bibliotecas de escritorio para JavaFX, incluidas GTK y fuentes del sistema. Una terminal remota sin pantalla gráfica no basta para abrir la aplicación.

~~~bash
java -version
javac -version
mvn -v
cd "/ruta/al/proyecto/desktop-javafx"
test -f pom.xml && echo "POM localizado"
~~~

Sustituye la ruta de ejemplo por la carpeta real. Si la versión de Maven disponible en la distribución es anterior a la recomendada, utiliza una instalación aprobada por el equipo. No ejecutes el cliente como administrador para resolver permisos de una carpeta.

### 3.2 Arranque común en Windows y Linux
Desde la raíz que contiene pom.xml, ejecuta el objetivo configurado en el proyecto.

~~~bash
mvn javafx:run
~~~

La primera ejecución puede tardar mientras Maven incorpora dependencias a su repositorio local. Espera a que aparezca Inicio. El complemento org.openjfx:javafx-maven-plugin 0.0.8 tiene configurada la clase AnuarioApp.

Si necesitas utilizar la barra del sistema en lugar de la personalizada, el proyecto admite esta variante.

~~~bash
mvn javafx:run "-Djavafx.args=--title-bar=native"
~~~

### 3.3 Comprobación inicial
Comprueba el selector de idioma, abre Configuración y revisa el estado del servicio. Una ventana visible confirma el inicio gráfico, pero todavía debes probar el acceso al catálogo. Si el servidor está en otro equipo, sigue el apartado 4.
---
## 4. Conexión e idioma
### 4.1 Configurar FastAPI
1. En Configuración escribe la dirección base facilitada por el equipo. Incluye el esquema y el prefijo si existe. No incluyas usuario, contraseña, parámetros de consulta ni fragmentos.
2. Pulsa Probar conexión. Revisa el resultado y comprueba que corresponde al servidor deseado.
3. Pulsa Guardar configuración y confirma. Comprueba el lateral y busca una persona conocida sin modificar sus datos.
4. Cierra y abre el cliente desde la misma carpeta. Comprueba que la dirección se mantiene.

El valor predeterminado es `http://127.0.0.1:8000`. Solo sirve cuando el servicio escucha en ese mismo equipo y puerto. La opción de restaurar valores predeterminados vuelve a esa dirección.

### 4.2 Precedencia y aislamiento
La preferencia guardada se lee al iniciar. Para la dirección de respaldo se consulta la propiedad de JVM anuario.api.base-url, después la variable ANUARIO_API_BASE_URL y por último el valor predeterminado. Para aislar la ruta de preferencias se utiliza anuario.api.settings. Estas propiedades deben llegar a la JVM que ejecuta JavaFX.

Para definir una dirección de respaldo en la sesión actual, sustituye el dominio de ejemplo antes de arrancar Maven.

~~~powershell
$env:ANUARIO_API_BASE_URL='https://servidor.example'
~~~

~~~bash
export ANUARIO_API_BASE_URL='https://servidor.example'
~~~

### 4.3 Idioma
La aplicación arranca en castellano. Desde Inicio o Configuración puedes cambiar el idioma de la interfaz durante la sesión. Los datos del catálogo conservan su idioma original.
---
## 5. Directorios y permisos
|Ubicación|Uso|Comprobación|
|---|---|---|
|datos-locales/api-url.txt|URL guardada por el cliente|El directorio admite crear y mover archivos temporales.|
|logs/anuario.log|Inicio, cierre, peticiones y fallos|Junto al POM en desarrollo o al JAR en distribución.|
|.anuario/fotos-api bajo el directorio del usuario|Caché de fotos identificadas por referencia|Comprobar el perfil de usuario que ejecuta Java.|
|datos-locales/map-cache|Teselas y metadatos de OpenStreetMap|Se puede cambiar con la propiedad anuario.map.cache.|
|Directorio temporal del sistema|Preparación de vídeos remotos|Debe disponer de espacio y permitir crear y retirar temporales.|
|Destino elegido|PDF, CSV y descargas|Comprobar permisos de escritura y archivos bloqueados.|

### 5.1 Ubicación relativa
Las rutas relativas de datos-locales se interpretan desde el directorio de trabajo, que puede cambiar entre un acceso directo, el IDE y la terminal. La carpeta de registros se resuelve desde la ubicación de las clases o el JAR. Por eso puede aparecer en un lugar distinto de las preferencias.

### 5.2 Registros
El registro utiliza UTF-8. Se conservan hasta cinco archivos de 5 MiB cada uno, incluido el activo. La copia .1 es la anterior más reciente. Si la carpeta no admite escritura, la aplicación puede seguir funcionando y mostrar una advertencia en la consola.

Para comunicar una incidencia, identifica la hora y el componente, revisa el contenido y comparte únicamente el fragmento necesario. No publiques registros completos, direcciones privadas, datos del anuario ni información de acceso.
---
## 6. Diagnóstico de instalación
### 6.1 Reproducción multimedia
JavaFX Media utiliza componentes nativos. El servicio admite MP4 y WebM, pero la decodificación depende del contenedor, del códec y del equipo. Utiliza un MP4 de control conocido, comprueba la salida de sonido y verifica que se pueda crear un archivo temporal.

**Windows.** Comprueba la arquitectura del JDK, los componentes multimedia del sistema y la disponibilidad de los nativos de JavaFX. Si aparece el visor sin reproducción, revisa el registro de Multimedia. En fase 3 se observó MediaException con dos clips locales. El usuario confirmó posteriormente la reproducción en el Fat JAR específico de Windows 1.0.0; la causa original no quedó aislada.

**Linux.** Comprueba la sesión gráfica, el sonido y las bibliotecas de decodificación. La evidencia anterior en Ubuntu 24.04 LTS utilizó libavcodec60, libavformat60 y libavutil58 con una salida ALSA virtual. Los nombres de paquete dependen de la distribución. Esta referencia histórica no acredita la reproducción del nuevo Fat JAR multiplataforma.

### 6.2 Incidencias frecuentes
|Síntoma|Comprobación recomendada|
|---|---|
|No se encuentra mvn o javac|Revisar Path o PATH, JAVA_HOME y repetir la comprobación en una terminal nueva.|
|Versión de compilación incompatible|Contrastar Java de Maven e IDE con release 21 del POM.|
|No se resuelven dependencias|Comprobar conectividad, configuración autorizada del repositorio y mensajes de Maven.|
|No aparece la ventana|Verificar sesión gráfica, versión de Java y compatibilidad de las bibliotecas nativas.|
|Servidor sin respuesta|Probar la URL base. Distinguir error de red, dirección incorrecta y servicio parcial.|
|No se conserva la configuración|Comprobar directorio de trabajo y permiso para crear temporales y renombrarlos.|
|Error al guardar PDF o CSV|Cerrar el destino si otro programa lo usa y probar una carpeta de usuario.|

**Referencia** · Manual técnico §§5, 11 y 18. Manual de usuario §21.
---
## 7. Distribución multiplataforma 1.0.0
El POM utiliza Maven Shade y la clase de entrada Launcher. El perfil multiplataforma reúne los nativos de JavaFX para Windows y Linux x86-64 en un solo Fat JAR; no incorpora el JDK.

### 7.1 Construcción
Desde la carpeta del pom.xml, con JDK 21 y Maven, ejecuta:

~~~bash
mvn package -Pmultiplataforma -DskipTests
~~~

El resultado se encuentra en `target/desktop-javafx-1.0.0-all-multiplataforma.jar`. No se debe confundir con el JAR normal ni con el Fat JAR sin perfil, que incluye los nativos del sistema de compilación. No es necesario borrar target.

### 7.2 Arranque del mismo paquete en Windows y Linux
Copia el Fat JAR a una carpeta con permisos de escritura y abre una terminal en ella. Con Java 21 instalado, ejecuta:

~~~bash
java -version
java -jar desktop-javafx-1.0.0-all-multiplataforma.jar
~~~

No se necesita Maven en el equipo de destino. Comprueba los requisitos gráficos y multimedia del apartado 6. Para comprobar que se trata del mismo archivo, compara las huellas SHA-256 (PowerShell: `Get-FileHash`; Linux: `sha256sum`).

### 7.3 Acta de aceptación por sistema
1. Registrar sistema, arquitectura, JDK, versión, huella y ruta. Abrir la ventana fuera del IDE.
2. Probar conexión, lectura, cambio de idioma durante la sesión y arranque en castellano; comprobar preferencias de conexión y logs.
3. Validar FXML, textos, iconos, fuentes, navegación, teclado y escala.
4. Probar reproducción, descarga y liberación de recursos con un archivo autorizado.
5. Validar selectores nativos, cancelación, extensión, sobrescritura, integridad y ausencia de temporales.

**Estado** · Compilación multiplataforma comunicada por el usuario. Fat JAR específico de Windows 1.0.0 verificado por el usuario. Pendiente acreditar el mismo Fat JAR multiplataforma en Windows y Linux, incluida la reproducción multimedia. No se han repetido pruebas durante la actualización de esta guía.
