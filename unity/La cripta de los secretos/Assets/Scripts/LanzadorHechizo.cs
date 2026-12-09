using UnityEngine;
using UnityEngine.InputSystem;

public class LanzadorHechizo : MonoBehaviour
{
    public GameObject prefabHechizo; // Arrastra aquí el prefab ProyectilHechizo
    public Transform puntoDisparo;   // Arrastra aquí tu Main Camera

    private InputAction accionHechizo;

    private void Awake()
    {
        // Creamos la acción vinculada directamente a la tecla K del nuevo Input System
        accionHechizo = new InputAction(type: InputActionType.Button, binding: "<Keyboard>/k");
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

    void IntentarDisparar()
    {
        // Comprobación para ver en consola si detecta la tecla
        Debug.Log("Tecla K pulsada. Hechizo aprendido: " + DialogoSecundario.hechizoAprendido);

        if (DialogoSecundario.hechizoAprendido)
        {
            Disparar();
        }
    }

    void Disparar()
    {
        if (prefabHechizo == null || puntoDisparo == null)
        {
            Debug.LogWarning("Falta asignar el Prefab o el Punto de Disparo en LanzadorHechizo.");
            return;
        }

        Vector3 posicionSalida = puntoDisparo.position + puntoDisparo.forward * 1f;
        Instantiate(prefabHechizo, posicionSalida, puntoDisparo.rotation);
    }
}