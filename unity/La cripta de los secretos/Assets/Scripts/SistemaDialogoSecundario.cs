using System.Collections;
using UnityEngine;
using UnityEngine.InputSystem;
using TMPro;

public class DialogoSecundario : MonoBehaviour
{
    [Header("Elementos de UI")]
    public GameObject avisoInteractuar; // "Pulsa F o X para Hablar"
    public GameObject barraSuperior;
    public GameObject barraInferior;
    public TextMeshProUGUI textoDialogo;

    [Header("Diálogos según estado de misión")]
    [TextArea(3, 5)]
    public string mensajeAntesDeMision = "Ahora mismo estoy ocupado, habla primero con el otro aldeano.";

    [TextArea(3, 5)]
    public string mensajeDespuesDeMision = "¡Me he enterado de que encontraste las grageas! Toma este hechizo, pulsa K frente al candado para abrirlo.";

    public float velocidadEscritura = 0.04f;

    [Header("Mirada Cinematográfica")]
    public Transform puntoAlQueMirar;
    public float velocidadGiro = 6f;

    public static bool hechizoAprendido = false;

    private PlayerMovement movimientoJugador;
    private Transform jugadorTransform;
    private Transform camaraJugador;
    private PatrullaNPC patrullaNPC; // <-- NUEVO: Referencia al script de patrulla del NPC

    private bool jugadorCerca = false;
    private bool hablando = false;
    private bool escribiendo = false;
    private string mensajeActual = "";
    private Coroutine corrutinaEscritura;

    //Acción del Input System nuevo: tecla F y botón X del mando (West).
    //Si prefieres tenerla en Player_input.inputactions, añade la acción "Hablar"
    //allí y cambia esto por "controles.Player.Hablar".
    private InputAction accionHablar;

    private void Awake()
    {
        // <-- NUEVO: Busca el script PatrullaNPC en este mismo objeto o en su padre
        patrullaNPC = GetComponentInParent<PatrullaNPC>();

        accionHablar = new InputAction("Hablar", InputActionType.Button);
        accionHablar.AddBinding("<Keyboard>/f");
        accionHablar.AddBinding("<Gamepad>/buttonWest");
        accionHablar.performed += _ => GestionarPulsacionHablar();
    }

    private void OnEnable()
    {
        accionHablar.Enable();
    }

    private void OnDisable()
    {
        accionHablar.Disable();
    }

    private void OnDestroy()
    {
        accionHablar.Dispose();
    }

    //"performed" se dispara una vez por pulsación, con teclado o con mando.
    void GestionarPulsacionHablar()
    {
        // Solo exige estar cerca para EMPEZAR a hablar, pero nunca para continuar o cerrar
        if (!hablando && !jugadorCerca) return;

        if (!hablando)
        {
            corrutinaEscritura = StartCoroutine(IniciarDialogo());
        }
        else if (escribiendo)
        {
            // Salta la animación y muestra el texto completo al instante
            if (corrutinaEscritura != null) StopCoroutine(corrutinaEscritura);
            textoDialogo.text = mensajeActual;
            escribiendo = false;
        }
        else
        {
            // Cierra el diálogo
            CerrarDialogo();
        }
    }


    void Update()
    {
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
        escribiendo = true;
        avisoInteractuar.SetActive(false);

        // <-- NUEVO: Detiene al NPC, lo pone en Idle y hace que mire al jugador
        if (patrullaNPC != null)
        {
            patrullaNPC.EmpezarAHablar(jugadorTransform);
        }

        if (movimientoJugador != null)
            movimientoJugador.enabled = false;

        if (SistemaDialogo.misionCompletada)
        {
            mensajeActual = mensajeDespuesDeMision;
            hechizoAprendido = true;
        }
        else
        {
            mensajeActual = mensajeAntesDeMision;
        }

        barraSuperior.SetActive(true);
        barraInferior.SetActive(true);
        textoDialogo.gameObject.SetActive(true);
        textoDialogo.text = "";

        // Esperamos 1 frame para que la pulsación de inicio no se confunda con un salto
        yield return null;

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

        // <-- NUEVO: El NPC vuelve a caminar entre sus puntos
        if (patrullaNPC != null)
        {
            patrullaNPC.TerminarDeHablar();
        }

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
