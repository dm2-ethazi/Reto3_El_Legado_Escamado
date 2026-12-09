using UnityEngine;

public class ProyectilHechizo : MonoBehaviour
{
    public float velocidad = 18f;
    public float tiempoVidaMaximo = 3f; // Por si disparas al cielo y no choca con nada

    private Transform camaraTransform;

    void Start()
    {
        if (Camera.main != null)
            camaraTransform = Camera.main.transform;

        // Se destruye solo tras unos segundos si no choca con nada
        Destroy(gameObject, tiempoVidaMaximo);
    }

    void Update()
    {
        // Avanza hacia adelante en línea recta
        transform.position += transform.forward * velocidad * Time.deltaTime;

        // Efecto Billboard: el PNG siempre mira hacia la cámara para no verse plano
        if (camaraTransform != null)
        {
            transform.LookAt(transform.position + camaraTransform.forward);
        }
    }

    private void OnTriggerEnter(Collider other)
    {
        // Ignoramos al propio jugador para que no explote al salir de tu mano
        if (other.CompareTag("Player")) return;

        // Si toca la puerta o el candado cerrado, lo abre
        TeletransportePuerta puerta = other.GetComponentInParent<TeletransportePuerta>();
        if (puerta != null)
        {
            puerta.RecibirImpactoHechizo();
        }

        // En cuanto toque cualquier cosa (puerta, pared, suelo...), desaparece
        Destroy(gameObject);
    }
}