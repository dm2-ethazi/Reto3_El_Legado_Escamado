using UnityEngine;
using UnityEngine.InputSystem;
using UnityEngine.SceneManagement;

// Menú de pausa: ESC o Start muestra u oculta el panel.
// "Continuar" vuelve al juego y "Salir" carga la escena del menú principal.
public class MenuPausa : MonoBehaviour
{
    [Header("UI")]
    [Tooltip("Panel con los botones Continuar y Salir. Se oculta al iniciar.")]
    [SerializeField] private GameObject panelPausa;

    [Tooltip("Panel que pregunta si el jugador quiere salir. Se oculta al iniciar.")]
    [SerializeField] private GameObject panelConfirmacion;

    [Tooltip("Panel de opciones (sensibilidad). Se abre desde el botón Opciones y se oculta al iniciar.")]
    [SerializeField] private GameObject panelOpciones;

    [Tooltip("Si este panel está abierto, ESC no abre la pausa (por ejemplo, el menú del libro). Opcional.")]
    [SerializeField] private GameObject panelQueBloqueaPausa;

    [Header("Escena")]
    [Tooltip("Nombre exacto de la escena del menú principal.")]
    [SerializeField] private string escenaMenuPrincipal = "Inicio";

    [Header("Jugador")]
    [Tooltip("Script del jugador. Se desactiva durante la pausa. Si se deja vacío, se busca solo.")]
    [SerializeField] private PlayerMovement jugador;

    [Header("Música")]
    [Tooltip("AudioSource de la música del juego. Se pausa al abrir el menú y sigue al cerrarlo.")]
    [SerializeField] private AudioSource musicaJuego;

    private bool enPausa = false;

    //Acción del Input System nuevo: tecla ESC y botón Start del mando.
    //Si prefieres tenerla en Player_input.inputactions, añade la acción "Pausa"
    //allí y cambia esto por "controles.Player.Pausa".
    private InputAction accionPausa;
    private bool pausaPulsada;

    private void Awake()
    {
        if (jugador == null)
            jugador = FindObjectOfType<PlayerMovement>();

        if (panelPausa != null)
            panelPausa.SetActive(false);

        if (panelConfirmacion != null)
            panelConfirmacion.SetActive(false);

        if (panelOpciones != null)
            panelOpciones.SetActive(false);

        accionPausa = new InputAction("Pausa", InputActionType.Button);
        accionPausa.AddBinding("<Keyboard>/escape");
        //Ojo: en la binding se usa el nombre del control, "start".
        //"startButton" es la propiedad de C#, no el nombre del control.
        accionPausa.AddBinding("<Gamepad>/start");

        //"performed" se dispara una vez por pulsación, con teclado o con mando.
        accionPausa.performed += _ => pausaPulsada = true;
    }

    private void OnEnable()
    {
        if (accionPausa != null) accionPausa.Enable();
    }

    private void OnDisable()
    {
        if (accionPausa != null) accionPausa.Disable();
    }

    private void Update()
    {
        //Se lee y se borra cada fotograma, para no repetir la entrada.
        bool pulsada = pausaPulsada;
        pausaPulsada = false;

        if (!pulsada) return;

        //Si la confirmación está abierta, ESC la cierra y vuelve al menú de pausa.
        if (panelConfirmacion != null && panelConfirmacion.activeSelf)
        {
            CancelarSalir();
            return;
        }

        //Con las opciones abiertas, ESC vuelve al panel de pausa.
        if (panelOpciones != null && panelOpciones.activeSelf)
        {
            CerrarOpciones();
            return;
        }

        //Otro panel usa ESC para cerrarse: no abrimos la pausa encima.
        if (panelQueBloqueaPausa != null && panelQueBloqueaPausa.activeSelf) return;

        if (enPausa)
            Continuar();
        else
            Pausar();
    }

    //Botón "Continuar" del panel
    public void Continuar()
    {
        enPausa = false;

        if (panelPausa != null) panelPausa.SetActive(false);

        if (panelOpciones != null) panelOpciones.SetActive(false);

        Time.timeScale = 1f;

        if (musicaJuego != null) musicaJuego.UnPause();

        if (jugador != null)
        {
            jugador.enabled = true;
            jugador.ReiniciarEntrada();
        }

        Cursor.lockState = CursorLockMode.Locked;
        Cursor.visible = false;
    }

    //Botón "Opciones" del panel de pausa: abre el panel de opciones.
    public void AbrirOpciones()
    {
        if (panelOpciones == null) return;

        if (panelPausa != null) panelPausa.SetActive(false);

        panelOpciones.SetActive(true);
    }

    //Botón "Volver" del panel de opciones: regresa al panel de pausa.
    public void CerrarOpciones()
    {
        if (panelOpciones != null) panelOpciones.SetActive(false);

        if (panelPausa != null) panelPausa.SetActive(true);
    }

    //Botón "Salir" del panel de pausa: abre la confirmación.
    public void Salir()
    {
        //Sin panel de confirmación configurado, sale directo.
        if (panelConfirmacion == null)
        {
            ConfirmarSalir();
            return;
        }

        panelConfirmacion.SetActive(true);
    }

    //Botón "Sí, salir" del panel de confirmación
    public void ConfirmarSalir()
    {
        enPausa = false;
        Time.timeScale = 1f;

        SceneManager.LoadScene(escenaMenuPrincipal);
    }

    //Botón "Cancelar" del panel de confirmación
    public void CancelarSalir()
    {
        if (panelConfirmacion != null)
            panelConfirmacion.SetActive(false);
    }

    private void Pausar()
    {
        enPausa = true;

        if (panelPausa != null) panelPausa.SetActive(true);

        //La pausa siempre empieza en el panel principal, no en opciones.
        if (panelOpciones != null) panelOpciones.SetActive(false);

        Time.timeScale = 0f;

        if (musicaJuego != null) musicaJuego.Pause();

        if (jugador != null) jugador.enabled = false;

        Cursor.lockState = CursorLockMode.None;
        Cursor.visible = true;
    }

    //Si la escena cambia o el objeto se destruye en pausa, el juego debe seguir corriendo.
    private void OnDestroy()
    {
        if (accionPausa != null) accionPausa.Dispose();
        if (enPausa) Time.timeScale = 1f;
    }
}
