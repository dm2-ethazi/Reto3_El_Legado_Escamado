using UnityEngine;

public class ControladorCursor : MonoBehaviour
{
    [Header("Configuración del Puntero")]
    [SerializeField] private Texture2D texturaCursor;
    [SerializeField] private Vector2 puntoDeClic = Vector2.zero; // (0,0) es la esquina superior izquierda

    private void Start()
    {
        // Asegura que el ratón sea visible y libre en el menú
        Cursor.visible = true;
        Cursor.lockState = CursorLockMode.None;

        // Cambia el aspecto del cursor
        Cursor.SetCursor(texturaCursor, puntoDeClic, CursorMode.Auto);
    }
}