using UnityEngine;
using UnityEngine.InputSystem;

public class LanzadorHechizo : MonoBehaviour
{
    public GameObject prefabHechizo; // Arrastra aquí el prefab ProyectilHechizo
    public Transform puntoDisparo;   // Arrastra aquí tu Main Camera

    //Acción del Input System nuevo: tecla K y gatillo derecho del mando.
    private InputAction accionHechizo;

    private void Awake()
    {
        accionHechizo = new InputAction("Hechizo", InputActionType.Button);
        accionHechizo.AddBinding("<Keyboard>/k");
        accionHechizo.AddBinding("<Gamepad>/rightTrigger");

        //"performed" se dispara una vez por pulsación, con teclado o con mando.
        accionHechizo.performed += ctx => IntentarDisparar();
    }

    private void OnEnable()
    {
        accionHechizo.Enable();
    }

    private void OnDisable()
    {
        accionHechizo.Disable();
    }

    private void OnDestroy()
    {
        accionHechizo.Dispose();
    }

    void IntentarDisparar()
    {
        // Comprobación para ver en consola si detecta la tecla o el gatillo
        Debug.Log("Hechizo pulsado (K o gatillo derecho). Hechizo aprendido: " + DialogoSecundario.hechizoAprendido);

        if (DialogoSecundario.hechizoAprendido)
        {
            Disparar();
        }
    }

    void Disparar()
    {
        VibracionMando.Hechizo();
        if (prefabHechizo == null || puntoDisparo == null)
        {
            Debug.LogWarning("Falta asignar el Prefab o el Punto de Disparo en LanzadorHechizo.");
            return;
        }

        Vector3 posicionSalida = puntoDisparo.position + puntoDisparo.forward * 1f;
        Instantiate(prefabHechizo, posicionSalida, puntoDisparo.rotation);
    }
}
