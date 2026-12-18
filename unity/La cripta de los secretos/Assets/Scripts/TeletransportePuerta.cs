using UnityEngine;
using UnityEngine.InputSystem;
using TMPro;

public class TeletransportePuerta : MonoBehaviour
{
    [Header("Configuración de Teletransporte")]
    public Transform puntoDestino;
    //Objeto vacío al que el jugador mirará al aparecer (opcional)
    public Transform puntoMira;
    public GameObject mensajeUI;

    [Header("Configuración de Candado")]
    public bool tieneCandado = false;
    public GameObject candadoCerrado;
    public GameObject candadoAbierto;

    private bool candadoDesbloqueado = false;
    private bool jugadorCerca = false;
    private GameObject jugador;
    private TextMeshProUGUI textoUI;

    //Acción del Input System nuevo: tecla F y botón A del mando.
    //Si prefieres tenerla en Player_input.inputactions, añade la acción "Interactuar"
    //allí y cambia esto por "controles.Player.Interactuar".
    private InputAction accionInteractuar;
    private bool interactuarPulsado;

    private void Awake()
    {
        accionInteractuar = new InputAction("Interactuar", InputActionType.Button);
        accionInteractuar.AddBinding("<Keyboard>/f");
        accionInteractuar.AddBinding("<Gamepad>/buttonWest");

        //"performed" se dispara una vez por pulsación, con teclado o con mando.
        accionInteractuar.performed += _ => interactuarPulsado = true;
    }

    private void Start()
    {
        if (mensajeUI != null)
            textoUI = mensajeUI.GetComponent<TextMeshProUGUI>();

        if (!tieneCandado)
        {
            candadoDesbloqueado = true;
        }
        else
        {
            if (candadoCerrado != null) candadoCerrado.SetActive(true);
            if (candadoAbierto != null) candadoAbierto.SetActive(false);
        }
    }

    private void OnEnable()
    {
        if (accionInteractuar != null) accionInteractuar.Enable();
    }

    private void OnDisable()
    {
        if (accionInteractuar != null) accionInteractuar.Disable();
    }

    private void OnDestroy()
    {
        if (accionInteractuar != null) accionInteractuar.Dispose();
    }

    void Update()
    {
        //Se lee y se borra cada fotograma, para no repetir la entrada.
        bool pulsado = interactuarPulsado;
        interactuarPulsado = false;

        if (!jugadorCerca || !pulsado || jugador == null) return;

        // Solo permite entrar si el candado ya está desbloqueado
        if (candadoDesbloqueado)
        {
            TeletransportarJugador();
        }
    }

    // Este método lo llama automáticamente el proyectil PNG al chocar con la puerta o el candado
    public void RecibirImpactoHechizo()
    {
        if (candadoDesbloqueado) return;

        candadoDesbloqueado = true;

        if (candadoCerrado != null) candadoCerrado.SetActive(false);
        if (candadoAbierto != null) candadoAbierto.SetActive(true);

        if (jugadorCerca && mensajeUI != null)
        {
            ActualizarTextoUI();
        }
    }

    void TeletransportarJugador()
    {
        CharacterController cc = jugador.GetComponent<CharacterController>();
        if (cc != null) cc.enabled = false;

        jugador.transform.position = puntoDestino.position;

        OrientarJugador();

        if (cc != null) cc.enabled = true;

        jugadorCerca = false;
        jugador = null;
        if (mensajeUI != null)
        {
            mensajeUI.SetActive(false);
            if (textoUI != null) textoUI.text = "Pulsa F o boton izq. para Hablar";
        }
    }

    // Coloca la orientación del jugador al llegar al destino
    void OrientarJugador()
    {
        if (puntoDestino == null || jugador == null)
            return;

        //Opción 1: mirar siempre a un punto de mira
        if (puntoMira != null)
        {
            PlayerMovement movimiento = jugador.GetComponent<PlayerMovement>();
            if (movimiento != null)
            {
                movimiento.MirarA(puntoMira.position);
            }
            else
            {
                //Sin PlayerMovement solo gira en horizontal
                Vector3 direccion = puntoMira.position - jugador.transform.position;
                direccion.y = 0f;
                if (direccion.sqrMagnitude > 0.0001f)
                    jugador.transform.rotation = Quaternion.LookRotation(direccion, Vector3.up);
            }
            return;
        }

        //Opción 2: usar la rotación del punto de destino
        jugador.transform.rotation = puntoDestino.rotation;
    }

    void ActualizarTextoUI()
    {
        if (textoUI == null) return;

        if (!candadoDesbloqueado)
        {
            if (DialogoSecundario.hechizoAprendido)
                textoUI.text = "Puerta cerrada (Lanza el hechizo con K o R2)";
            else
                textoUI.text = "Puerta cerrada";
        }
        else
        {
            if (tieneCandado)
                textoUI.text = "Candado abierto. Pulsa F o boton izq. para entrar";
            else
                textoUI.text = "Pulsa F o boton izq. para entrar";
        }
    }

    private void OnTriggerEnter(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = true;
            jugador = other.gameObject;
            if (mensajeUI != null)
            {
                mensajeUI.SetActive(true);
                ActualizarTextoUI();
            }
        }
    }

    private void OnTriggerExit(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = false;
            jugador = null;
            if (mensajeUI != null)
            {
                mensajeUI.SetActive(false);
                if (textoUI != null) textoUI.text = "Pulsa F o boton izq. para Hablar";
            }
        }
    }
}
