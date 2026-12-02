using UnityEngine;

public class PatrullaNPC : MonoBehaviour
{
    public Transform puntoA;
    public Transform puntoB;
    public float velocidad = 2f;
    public float tiempoEspera = 2f;

    private Animator anim;
    private Transform objetivoActual;
    private float contadorEspera;

    // Variables para cuando habla contigo
    private bool estaHablando = false;
    private Transform objetivoMirada;

    void Start()
    {
        anim = GetComponentInChildren<Animator>();
        objetivoActual = puntoB;
    }

    void Update()
    {
        // 1. MODO CONVERSACIÓN: Se detiene, pone Idle y gira hacia ti
        if (estaHablando)
        {
            if (anim != null) anim.SetBool("estaCaminando", false);

            if (objetivoMirada != null)
            {
                Vector3 direccionJugador = new Vector3(
                    objetivoMirada.position.x - transform.position.x,
                    0f,
                    objetivoMirada.position.z - transform.position.z
                );

                if (direccionJugador != Vector3.zero)
                {
                    Quaternion rotacionObjetivo = Quaternion.LookRotation(direccionJugador);
                    transform.rotation = Quaternion.Slerp(transform.rotation, rotacionObjetivo, 8f * Time.deltaTime);
                }
            }
            return; // Detiene el resto del Update para que no patrulle mientras habla
        }

        // 2. MODO PATRULLA NORMAL
        if (puntoA == null || puntoB == null) return;

        if (contadorEspera > 0f)
        {
            contadorEspera -= Time.deltaTime;
            if (anim != null) anim.SetBool("estaCaminando", false);
            return;
        }

        if (anim != null) anim.SetBool("estaCaminando", true);

        Vector3 destinoPlano = new Vector3(objetivoActual.position.x, transform.position.y, objetivoActual.position.z);
        transform.position = Vector3.MoveTowards(transform.position, destinoPlano, velocidad * Time.deltaTime);

        Vector3 direccion = (destinoPlano - transform.position).normalized;
        if (direccion != Vector3.zero)
        {
            transform.rotation = Quaternion.Slerp(transform.rotation, Quaternion.LookRotation(direccion), 5f * Time.deltaTime);
        }

        if (Vector3.Distance(transform.position, destinoPlano) < 0.15f)
        {
            objetivoActual = (objetivoActual == puntoA) ? puntoB : puntoA;
            contadorEspera = tiempoEspera;
        }
    }

    // Llama a este método cuando empieces a hablar con el NPC
    public void EmpezarAHablar(Transform jugador)
    {
        estaHablando = true;
        objetivoMirada = jugador;
    }

    // Llama a este método cuando termine el diálogo para que vuelva a caminar
    public void TerminarDeHablar()
    {
        estaHablando = false;
        objetivoMirada = null;
    }
}
