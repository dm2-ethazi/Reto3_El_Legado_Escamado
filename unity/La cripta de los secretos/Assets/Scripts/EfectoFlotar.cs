using UnityEngine;

public class EfectoFlotar : MonoBehaviour
{
    [Header("Flotación Vertical")]
    public float amplitud = 0.15f;     // Qué tanto sube y baja (en metros)
    public float frecuencia = 1.5f;    // Qué tan rápido sube y baja

    [Header("Balanceo Mágico")]
    public float anguloBalanceo = 5f;  // Inclinación suave a los lados (en grados)
    public float velocidadGiro = 0f;   // Ponlo en 15 o 20 si quieres que dé vueltas sobre sí mismo

    [Header("Luz Mágica (Opcional)")]
    public Light luzMagica;            // Arrastra aquí la Point Light hija del libro
    public float intensidadMinima = 1.5f;
    public float intensidadMaxima = 3.5f;

    private Vector3 posicionInicial;
    private Quaternion rotacionInicial;

    void Start()
    {
        posicionInicial = transform.localPosition;
        rotacionInicial = transform.localRotation;

        // Si no la arrastraste en el Inspector, la busca automáticamente en los hijos
        if (luzMagica == null)
        {
            luzMagica = GetComponentInChildren<Light>();
        }
    }

    void Update()
    {
        // Onda entre -1 y 1
        float onda = Mathf.Sin(Time.time * frecuencia);

        // 1. Movimiento suave hacia arriba y hacia abajo
        float nuevoY = posicionInicial.y + onda * amplitud;
        transform.localPosition = new Vector3(posicionInicial.x, nuevoY, posicionInicial.z);

        // 2. Pequeño balanceo en los ejes X y Z
        float inclinacionX = Mathf.Sin(Time.time * frecuencia * 0.8f) * anguloBalanceo;
        float inclinacionZ = Mathf.Cos(Time.time * frecuencia * 0.7f) * anguloBalanceo;

        // 3. Rotación continua opcional
        rotacionInicial *= Quaternion.Euler(0f, velocidadGiro * Time.deltaTime, 0f);
        transform.localRotation = rotacionInicial * Quaternion.Euler(inclinacionX, 0f, inclinacionZ);

        // 4. Latido suave de la intensidad de la luz sincronizado con el flotado
        if (luzMagica != null)
        {
            // Convierte la onda (-1 a 1) en un valor entre 0 y 1
            float factor = (onda + 1f) * 0.5f;
            luzMagica.intensity = Mathf.Lerp(intensidadMinima, intensidadMaxima, factor);
        }
    }
}
