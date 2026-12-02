using UnityEngine;
using UnityEngine.InputSystem;
using TMPro;

public class TeletransportePuerta : MonoBehaviour
{
    [Header("Configuración de Teletransporte")]
    public Transform puntoDestino;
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

        if (cc != null) cc.enabled = true;

        jugadorCerca = false;
        jugador = null;
        if (mensajeUI != null)
        {
            mensajeUI.SetActive(false);
            if (textoUI != null) textoUI.text = "Pulsa F para Hablar";
        }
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
