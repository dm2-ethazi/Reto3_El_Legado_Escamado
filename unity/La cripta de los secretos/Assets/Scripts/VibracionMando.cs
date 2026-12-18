using UnityEngine;
using UnityEngine.InputSystem;

//Vibración del mando. Se llama desde otros scripts así:
//  VibracionMando.Lumos();     //al pulsar L, vibración corta y suave
//  VibracionMando.Hechizo();   //al lanzar el hechizo, vibración más fuerte
public class VibracionMando : MonoBehaviour
{
    public static VibracionMando Instancia { get; private set; }

    [Header("Lumos: pulsar L (botón superior izquierdo)")]
    [Tooltip("Fuerza de 0 a 1. Poca fuerza para una vibración suave.")]
    [SerializeField] private float fuerzaLumos = 0.25f;

    [Tooltip("Duración en segundos.")]
    [SerializeField] private float duracionLumos = 0.12f;

    [Header("Hechizo: gatillo derecho")]
    [Tooltip("Fuerza de 0 a 1. Más que la de Lumos, para que se note.")]
    [SerializeField] private float fuerzaHechizo = 0.7f;

    [Tooltip("Duración en segundos.")]
    [SerializeField] private float duracionHechizo = 0.25f;

    //Momento en que termina la vibración actual.
    private float fin = 0f;
    private float fuerzaBaja = 0f;
    private float fuerzaAlta = 0f;

    private void Awake()
    {
        Instancia = this;
    }

    private void Update()
    {
        if (Time.unscaledTime < fin)
        {
            Gamepad mando = Gamepad.current;
            if (mando != null)
                mando.SetMotorSpeeds(fuerzaBaja, fuerzaAlta);

            return;
        }

        //Se acabó el tiempo: se apagan los motores una sola vez.
        if (fuerzaBaja > 0f || fuerzaAlta > 0f)
        {
            fuerzaBaja = 0f;
            fuerzaAlta = 0f;
            Parar();
        }
    }

    //Vibración suave, al pulsar L.
    public static void Lumos()
    {
        if (Instancia != null)
            Instancia.Vibrar(Instancia.fuerzaLumos, Instancia.duracionLumos);
    }

    //Vibración más fuerte, al lanzar el hechizo.
    public static void Hechizo()
    {
        if (Instancia != null)
            Instancia.Vibrar(Instancia.fuerzaHechizo, Instancia.duracionHechizo);
    }

    private void Vibrar(float fuerza, float duracion)
    {
        //Si dos vibraciones se cruzan, se queda la más fuerte y la más larga.
        fuerzaBaja = Mathf.Max(fuerzaBaja, fuerza);
        fuerzaAlta = Mathf.Max(fuerzaAlta, fuerza);
        fin = Mathf.Max(fin, Time.unscaledTime + duracion);

        Gamepad mando = Gamepad.current;
        if (mando != null)
            mando.SetMotorSpeeds(fuerzaBaja, fuerzaAlta);
    }

    private void Parar()
    {
        Gamepad mando = Gamepad.current;
        if (mando != null)
            mando.SetMotorSpeeds(0f, 0f);
    }

    //Sin esto, el mando puede quedarse vibrando al cerrar el juego.
    private void OnDisable()
    {
        Parar();
    }

    private void OnApplicationQuit()
    {
        Parar();
    }
}
