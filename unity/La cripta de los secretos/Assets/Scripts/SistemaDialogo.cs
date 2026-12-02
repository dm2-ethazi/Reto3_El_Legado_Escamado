using System.Collections;
using UnityEngine;
using UnityEngine.InputSystem;
using TMPro;

public class SistemaDialogo : MonoBehaviour
{
    [Header("Elementos de UI")]
    public GameObject avisoInteractuar; // "Pulsa F para Hablar"
    public GameObject barraSuperior;
    public GameObject barraInferior;
    public TextMeshProUGUI textoDialogo;

    [Header("Configuración de Misión y Diálogos")]
    public int grageasNecesarias = 20;

    [TextArea(3, 5)]
    public string mensajeMisionPendiente = "He perdido mis 20 grageas, tráelas por favor.";

    [TextArea(3, 5)]
    public string mensajeEntregarGrageas = "¡Gracias por traer mis grageas!";

    [TextArea(3, 5)]
    public string mensajeDespuesDeCompletar = "Habla con X persona para continuar.";

    public float velocidadEscritura = 0.04f;

    [Header("Mirada Cinematográfica")]
    public Transform puntoAlQueMirar;
    public float velocidadGiro = 6f;

    // Variable global para que el segundo NPC sepa si ya entregaste las grageas
    public static bool misionCompletada = false;

    private PlayerMovement movimientoJugador;
    private Transform jugadorTransform;
    private Transform camaraJugador;

    private bool jugadorCerca = false;
    private bool hablando = false;
    private bool escribiendo = false;
    private string mensajeActual = "";
    private Coroutine corrutinaEscritura;
    
    [SerializeField] private TextMeshProUGUI scoreText;

    void Update()
    {
        bool pulsoF = Keyboard.current != null && Keyboard.current.fKey.wasPressedThisFrame;

        if (jugadorCerca && pulsoF && !hablando)
        {
            corrutinaEscritura = StartCoroutine(IniciarDialogo());
        }
        else if (hablando && pulsoF)
        {
            if (escribiendo)
            {
                // Completa todo el texto al instante si pulsas F mientras escribe
                if (corrutinaEscritura != null) StopCoroutine(corrutinaEscritura);
                textoDialogo.text = mensajeActual;
                escribiendo = false;
            }
            else
            {
                // Cierra el diálogo si el texto ya estaba completo
                CerrarDialogo();
            }
        }

        if (hablando && jugadorTransform != null && puntoAlQueMirar != null)
        {
            MirarHaciaPunto();
        }
    }

    void MirarHaciaPunto()
    {
        Vector3 direccionCuerpo = puntoAlQueMirar.position - jugadorTransform.position;
        direccionCuerpo.y = 0;

        if (direccionCuerpo != Vector3.zero)
        {
            Quaternion rotacionCuerpo = Quaternion.LookRotation(direccionCuerpo);
            jugadorTransform.rotation = Quaternion.Slerp(
                jugadorTransform.rotation,
                rotacionCuerpo,
                Time.deltaTime * velocidadGiro
            );
        }

        if (camaraJugador != null)
        {
            Vector3 direccionCamara = puntoAlQueMirar.position - camaraJugador.position;
            Quaternion rotacionObjetivo = Quaternion.LookRotation(direccionCamara);
            
            float anguloVertical = rotacionObjetivo.eulerAngles.x;
            Quaternion rotacionLocalCamara = Quaternion.Euler(anguloVertical, 0f, 0f);

            camaraJugador.localRotation = Quaternion.Slerp(
                camaraJugador.localRotation,
                rotacionLocalCamara,
                Time.deltaTime * velocidadGiro
            );
        }
    }

    IEnumerator IniciarDialogo()
    {
        hablando = true;
        avisoInteractuar.SetActive(false);

        if (movimientoJugador != null)
            movimientoJugador.enabled = false;

        // Lógica de los 3 estados de la misión
        if (misionCompletada)
        {
            mensajeActual = mensajeDespuesDeCompletar;
        }
        else if (ScoreManager.score >= grageasNecesarias)
        {
            mensajeActual = mensajeEntregarGrageas;
            ScoreManager.score -= grageasNecesarias;
            scoreText.text = ScoreManager.score.ToString();
            misionCompletada = true;
        }
        else
        {
            mensajeActual = mensajeMisionPendiente;
        }

        barraSuperior.SetActive(true);
        barraInferior.SetActive(true);
        textoDialogo.gameObject.SetActive(true);
        textoDialogo.text = "";

        escribiendo = true;
        foreach (char letra in mensajeActual.ToCharArray())
        {
            textoDialogo.text += letra;
            yield return new WaitForSeconds(velocidadEscritura);
        }
        escribiendo = false;
    }

    void CerrarDialogo()
    {
        hablando = false;
        escribiendo = false;
        barraSuperior.SetActive(false);
        barraInferior.SetActive(false);
        textoDialogo.gameObject.SetActive(false);

        if (movimientoJugador != null)
        {
            movimientoJugador.SincronizarPitchCamara();
            movimientoJugador.enabled = true;
        }

        if (jugadorCerca)
        {
            avisoInteractuar.SetActive(true);
        }
    }

    private void OnTriggerEnter(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = true;
            jugadorTransform = other.transform;
            movimientoJugador = other.GetComponent<PlayerMovement>();
            
            Camera cam = other.GetComponentInChildren<Camera>();
            if (cam != null) camaraJugador = cam.transform;

            if (!hablando)
            {
                avisoInteractuar.SetActive(true);
            }
        }
    }

    private void OnTriggerExit(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = false;
            avisoInteractuar.SetActive(false);
        }
    }
}
