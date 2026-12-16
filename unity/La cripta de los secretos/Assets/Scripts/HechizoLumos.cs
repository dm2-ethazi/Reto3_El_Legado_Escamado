using System.Collections;
using UnityEngine;
using UnityEngine.InputSystem;

public class HechizoLumos : MonoBehaviour
{
    [Header("Configuración de Luz")]
    public Light luzLumos;
    public float intensidadMaxima = 3f; // Súbelo a 15-20 si usas URP
    public float duracionLuz = 10f;     // Segundos que dura encendida
    public float velocidadTransicion = 5f;

    [Header("Opcional: PNG o Partículas en pantalla")]
    public GameObject efectoVisualLumos; // Si quieres activar un brillo o varita

    //Acción del Input System nuevo: tecla L y botón Y del mando (North).
    private InputAction accionLumos;
    private Coroutine corrutinaActiva;

    private void Awake()
    {
        accionLumos = new InputAction("Lumos", InputActionType.Button);
        accionLumos.AddBinding("<Keyboard>/l");
        accionLumos.AddBinding("<Gamepad>/buttonNorth");

        accionLumos.performed += ctx => ActivarLumos();
    }

    private void Start()
    {
        if (luzLumos != null)
        {
            luzLumos.intensity = 0f;
            luzLumos.enabled = false;
        }

        if (efectoVisualLumos != null)
            efectoVisualLumos.SetActive(false);
            
    }

    private void OnEnable()
    {
        accionLumos.Enable();
    }

    private void OnDisable()
    {
        accionLumos.Disable();
    }

    private void OnDestroy()
    {
        accionLumos.Dispose();
    }

    public void ActivarLumos()
    {
        VibracionMando.Lumos();
        if (luzLumos == null) return;

        // Si ya estaba encendido y vuelves a pulsar L o Y, reinicia el tiempo
        if (corrutinaActiva != null)
        {
            StopCoroutine(corrutinaActiva);
        }

        corrutinaActiva = StartCoroutine(CicloLumos());
    }

    IEnumerator CicloLumos()
    {
        luzLumos.enabled = true;
        if (efectoVisualLumos != null) efectoVisualLumos.SetActive(true);

        // 1. Encendido suave (destello inicial)
        while (luzLumos.intensity < intensidadMaxima - 0.05f)
        {
            luzLumos.intensity = Mathf.Lerp(luzLumos.intensity, intensidadMaxima, Time.deltaTime * velocidadTransicion);
            yield return null;
        }
        luzLumos.intensity = intensidadMaxima;

        // 2. Espera el tiempo configurado
        yield return new WaitForSeconds(duracionLuz);

        // 3. Apagado gradual cuando se agota el hechizo
        while (luzLumos.intensity > 0.05f)
        {
            luzLumos.intensity = Mathf.Lerp(luzLumos.intensity, 0f, Time.deltaTime * (velocidadTransicion * 0.5f));
            yield return null;
        }

        luzLumos.intensity = 0f;
        luzLumos.enabled = false;
        if (efectoVisualLumos != null) efectoVisualLumos.SetActive(false);
        corrutinaActiva = null;
    }
}
