using UnityEngine;

public class MirarAlJugador : MonoBehaviour
{
    private Transform camaraJugador;

    void Start()
    {
        // Busca automáticamente la cámara principal de tu jugador
        if (Camera.main != null)
        {
            camaraJugador = Camera.main.transform;
        }
    }

    // Usamos LateUpdate para que rote justo después de que el jugador mueva la cámara
    void LateUpdate()
    {
        if (camaraJugador == null) return;

        // Calculamos la dirección hacia la cámara pero ignoramos la altura (Y)
        Vector3 direccion = camaraJugador.position - transform.position;
        direccion.y = 0;

        if (direccion != Vector3.zero)
        {
            // Rotamos el PNG para que mire hacia el jugador manteniéndose recto
            transform.rotation = Quaternion.LookRotation(-direccion);
        }
    }
}