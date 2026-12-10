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

    void Update()
    {
        if (!jugadorCerca || Keyboard.current == null) return;

        // Solo permite entrar con F si el candado ya está desbloqueado
        if (candadoDesbloqueado && Keyboard.current.fKey.wasPressedThisFrame && jugador != null)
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
            if (textoUI != null) textoUI.text = "Pulsa F para Hablar";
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
                textoUI.text = "Puerta cerrada (Lanza el hechizo con K)";
            else
                textoUI.text = "Puerta cerrada";
        }
        else
        {
            if (tieneCandado)
                textoUI.text = "Candado abierto. Pulsa F para entrar";
            else
                textoUI.text = "Pulsa F para entrar";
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
                if (textoUI != null) textoUI.text = "Pulsa F para Hablar";
            }
        }
    }
}
