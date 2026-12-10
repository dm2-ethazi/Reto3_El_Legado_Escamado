using UnityEngine;
using UnityEngine.InputSystem;
using UnityEngine.SceneManagement;

// Menú de pausa: ESC muestra u oculta el panel.
// "Continuar" vuelve al juego y "Salir" carga la escena del menú principal.
public class MenuPausa : MonoBehaviour
{
    [Header("UI")]
    [Tooltip("Panel con los botones Continuar y Salir. Se oculta al iniciar.")]
    [SerializeField] private GameObject panelPausa;

    [Tooltip("Panel que pregunta si el jugador quiere salir. Se oculta al iniciar.")]
    [SerializeField] private GameObject panelConfirmacion;

    [Tooltip("Si este panel está abierto, ESC no abre la pausa (por ejemplo, el menú del libro). Opcional.")]
    [SerializeField] private GameObject panelQueBloqueaPausa;

    [Header("Escena")]
    [Tooltip("Nombre exacto de la escena del menú principal.")]
    [SerializeField] private string escenaMenuPrincipal = "Inicio";

    [Header("Jugador")]
    [Tooltip("Script del jugador. Se desactiva durante la pausa. Si se deja vacío, se busca solo.")]
    [SerializeField] private PlayerMovement jugador;

    private bool enPausa = false;

    private void Awake()
    {
        if (jugador == null)
            jugador = FindObjectOfType<PlayerMovement>();

        if (panelPausa != null)
            panelPausa.SetActive(false);

        if (panelConfirmacion != null)
            panelConfirmacion.SetActive(false);
    }

    private void Update()
    {
        if (Keyboard.current == null) return;
        if (!Keyboard.current.escapeKey.wasPressedThisFrame) return;

        //Si la confirmación está abierta, ESC la cierra y vuelve al menú de pausa.
        if (panelConfirmacion != null && panelConfirmacion.activeSelf)
        {
            CancelarSalir();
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

        Time.timeScale = 1f;

        if (jugador != null)
        {
            jugador.enabled = true;
            jugador.ReiniciarEntrada();
        }

        Cursor.lockState = CursorLockMode.Locked;
        Cursor.visible = false;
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

        Time.timeScale = 0f;

        if (jugador != null) jugador.enabled = false;

        Cursor.lockState = CursorLockMode.None;
        Cursor.visible = true;
    }

    //Si la escena cambia o el objeto se destruye en pausa, el juego debe seguir corriendo.
    private void OnDestroy()
    {
        if (enPausa) Time.timeScale = 1f;
    }
}
