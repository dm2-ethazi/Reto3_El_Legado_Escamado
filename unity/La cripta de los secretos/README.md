# La cripta de los secretos

Juego 3D en primera persona hecho en Unity. El jugador explora un castillo de estilo PS1, recoge grageas, habla con aldeanos, aprende un hechizo para abrir una puerta cerrada y teletransporta entre zonas. Al acercarse a ciertos libros, el juego consulta una API externa para mostrar la ficha de un personaje.

## Requisitos

- Unity **6000.3.24f1** (Unity 6) con el módulo de compilación que quieras usar.
- Paquetes del proyecto (se instalan solos desde `Packages/manifest.json`):
  - Universal Render Pipeline (URP) 17.3.0
  - Input System 1.20.0
  - TextMesh Pro / uGUI
- Editor de C# (Rider).


## Controles

| Acción | Teclado y mouse | Mando (Xbox) |
| --- | --- | --- |
| Moverse | W, A, S, D | Stick izquierdo |
| Mirar | Mouse | Stick derecho |
| Saltar | Espacio | A (South) |
| Hablar / interactuar | F | X (West) |
| Lanzar hechizo | K | Gatillo derecho (RT) |
| Hechizo Lumos (luz) | L | Y (North) |
| Pausa / menú | Esc | Start |
| Menús | Mouse | Stick o cruceta + A |

Los menús también se pueden usar con mando. El puntero salta entre botones y deslizadores.

## Cómo se juega

1. Recoge **20 grageas** repartidas por el mapa. Cada una suma un punto.
2. Habla con el primer Hagrid. Cuando tengas las 20 grageas, se las entregas y la misión se completa.
3. Habla con el segundo Dumbledore. Te enseña el hechizo para abrir el candado.
4. Lanza el hechizo (`K` o RT/R2) contra el candado de la puerta para abrirla.
5. Acércate a la puerta y pulsa `F` o X para entrar. El jugador aparece en el punto de destino.
6. Puedes activar **Lumos** (`L` o Y) para encender una luz durante unos segundos.

## Escenas

- `Assets/Scenes/Inicio.unity`: menú principal (Jugar, Opciones, Salir con confirmación).
- `Assets/Scenes/Castillo.unity`: escena de juego.

## Scripts principales

Los scripts están en `Assets/Scripts/` y en la raíz de `Assets/`.

| Script | Qué hace |
| --- | --- |
| `PlayerMovement.cs` | Movimiento en primera persona con `CharacterController`, salto, gravedad, cámara y sensibilidad de mouse y mando. |
| `EmpujarObjetos.cs` | El jugador empuja objetos con `Rigidbody`. |
| `LanzadorHechizo.cs` | Dispara el proyectil del hechizo cuando el jugador ya lo aprendió. |
| `ProyectilHechizo.cs` | Mueve el proyectil y abre el candado de la puerta al chocar. |
| `HechizoLumos.cs` | Enciende y apaga la luz Lumos con una transición suave. |
| `TeletransportePuerta.cs` | Gestiona el candado, muestra avisos y teletransporta al jugador. |
| `SistemaDialogo.cs` | Diálogo del primer NPC y entrega de las grageas. |
| `SistemaDialogoSecundario.cs` | Diálogo del segundo NPC y aprendizaje del hechizo. |
| `PatrullaNPC.cs` | El NPC camina entre dos puntos y se detiene para hablar. |
| `ScoreManager.cs` | Cuenta y muestra las grageas. |
| `gragea.cs` | Gira la gragea y suma un punto al recogerla. |
| `LibroInteractivo.cs` | Abre el menú del libro al acercarse y lo cierra al alejarse o con Esc. |
| `UIMenuLibro.cs` | Pide los datos a la API y muestra la ficha del personaje. |
| `PersonajeAPI.cs` | Clases de datos que recibe la API. |
| `PlatformMove.cs` | Plataforma que se mueve entre dos puntos y lleva al jugador encima. |
| `MenuPrincipal.cs` | Botones del menú de inicio. |
| `MenuPausa.cs` | Pausa con Esc o Start, confirmación de salida y vuelta al menú. |
| `MenuOpciones.cs` | Sensibilidad, volumen y scanlines del filtro CRT. |
| `AjustesAudio.cs` / `AjustesSensibilidad.cs` | Guardan los ajustes en `PlayerPrefs`. |
| `NavegacionMandoUI.cs` | Navegación de menús con mando. |
| `VibracionMando.cs` | Vibración del mando en acciones del juego. |
| `ControladorCursor.cs` | Cursor personalizado en el menú. |
| `EfectoFlotar.cs`, `Billboard.cs`, `MirarAlJugador.cs` | Efectos visuales para objetos y NPCs. |
| `Player_input.cs` | Clase generada por el paquete Input System. |
| `RadialGlowGenerator.cs` | Editor: genera la textura del halo radial. |

## API del libro

El menú del libro usa `UnityWebRequest` para pedir un personaje al servidor. La URL base se configura en el campo `urlBaseApi` del componente `UIMenuLibro` en la escena `Castillo`. El juego añade el ID del personaje al final de la URL y espera un JSON con los campos de `PersonajeAPI`. Si la petición falla, el menú muestra el error.

## Recursos

- `Assets/Models/`: modelos `.OBJ` de estilo PS1, con sus texturas y materiales.
- `Assets/Prefabs/`: jugador, NPCs, grageas y otros objetos.
- `Assets/Textures/`, `Assets/Materials/`: texturas y materiales, incluidos los halos.
- `Assets/Audio/`: música del juego y del menú.
- `Assets/filtro_crt.shadergraph`: efecto CRT aplicado en pantalla.
- `Assets/Settings/`: ajustes del renderizado URP.

## Notas

- Todos los ajustes (volumen, sensibilidad y scanlines) se guardan con `PlayerPrefs` y se mantienen entre sesiones.
- El proyecto ya incluye `Library/`, `Temp/`, `Logs/` y `UserSettings/`. No hace falta versionarlos si subes el proyecto a un repositorio.
