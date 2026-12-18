# Atlas UML de JavaFX

[Atlas paginado](../pdf/uml.pdf) · PlantUML 1.2025.4, UTF-8 y motor Smetana. Para regenerar desde la raíz con PlantUML disponible, ejecutar `java -jar "<ruta-plantuml.jar>" -charset UTF-8 -tsvg -o ../svg "docs/uml/fuentes/*.puml"`.

Los diagramas son vistas parciales. Los círculos C e I identifican clases e interfaces. En U02 se especializa el caso general de generación de PDF para ficha y listado. La exportación es opcional, mientras que la importación requiere confirmación. Las flechas discontinuas con triángulo indican realización, las continuas con triángulo herencia. Las dependencias apuntan al tipo utilizado. Los registros Java se muestran como clases de datos. En las secuencias se omiten algunos retornos intermedios y se abrevia el prefijo /api/v1. Las flechas representan el orden lógico y no implican bloqueo del hilo gráfico.

|N.º|Diagrama|Fuente|Imagen|
|---|---|---|---|
|U01|Comunidad educativa|[PlantUML](fuentes/U01.puml)|[SVG](svg/U01.svg)|
|U02|Documentos y preferencias|[PlantUML](fuentes/U02.puml)|[SVG](svg/U02.svg)|
|C01|Arquitectura de escritorio|[PlantUML](fuentes/C01.puml)|[SVG](svg/C01.svg)|
|C02|Perfiles y contratos de acceso|[PlantUML](fuentes/C02.puml)|[SVG](svg/C02.svg)|
|C03|Navegación y edición|[PlantUML](fuentes/C03.puml)|[SVG](svg/C03.svg)|
|C04|Multimedia y reproducción|[PlantUML](fuentes/C04.puml)|[SVG](svg/C04.svg)|
|C05|Preparación y exportación|[PlantUML](fuentes/C05.puml)|[SVG](svg/C05.svg)|
|C06|Comunicación y sincronización|[PlantUML](fuentes/C06.puml)|[SVG](svg/C06.svg)|
|C07|Configuración, idiomas y registros|[PlantUML](fuentes/C07.puml)|[SVG](svg/C07.svg)|
|S01|Inicio y conexión|[PlantUML](fuentes/S01.puml)|[SVG](svg/S01.svg)|
|S02|Consulta y filtros|[PlantUML](fuentes/S02.puml)|[SVG](svg/S02.svg)|
|S03|Alta de un miembro|[PlantUML](fuentes/S03.puml)|[SVG](svg/S03.svg)|
|S04|Edición parcial|[PlantUML](fuentes/S04.puml)|[SVG](svg/S04.svg)|
|S05|Conflicto al editar|[PlantUML](fuentes/S05.puml)|[SVG](svg/S05.svg)|
|S06|Carga multimedia|[PlantUML](fuentes/S06.puml)|[SVG](svg/S06.svg)|
|S07|Magia y revisión XML|[PlantUML](fuentes/S07.puml)|[SVG](svg/S07.svg)|
|S08|Guardar ubicación|[PlantUML](fuentes/S08.puml)|[SVG](svg/S08.svg)|
|S09|Informe de listado|[PlantUML](fuentes/S09.puml)|[SVG](svg/S09.svg)|
|S10|Exportación completa|[PlantUML](fuentes/S10.puml)|[SVG](svg/S10.svg)|
|S11|Actualizar el anuario|[PlantUML](fuentes/S11.puml)|[SVG](svg/S11.svg)|
|S12|Sincronizar con PotterDB|[PlantUML](fuentes/S12.puml)|[SVG](svg/S12.svg)|
|S13|Idioma compartido|[PlantUML](fuentes/S13.puml)|[SVG](svg/S13.svg)|
|K01|Componentes del cliente|[PlantUML](fuentes/K01.puml)|[SVG](svg/K01.svg)|
|D01|Despliegue multiplataforma|[PlantUML](fuentes/D01.puml)|[SVG](svg/D01.svg)|

D01 representa la distribución 1.0.0 con un único Fat JAR. C07 y S13 conservan el diseño y la evidencia de idioma de fase 2; consulta el manual vigente para el comportamiento de usuario actualizado.
