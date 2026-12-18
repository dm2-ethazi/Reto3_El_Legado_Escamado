using UnityEngine;
using UnityEngine.SceneManagement;

public class MenuPrincipal : MonoBehaviour
{
    [Header("Referencias UI")]
    [SerializeField] private GameObject panelConfirmacion;

    [Header("Configuración de Escena")]
    [SerializeField] private string nombreEscenaJuego = "Juego";

    public void Jugar()
    {
        SceneManager.LoadScene(nombreEscenaJuego);
    }

    public void AbrirConfirmacionSalir()
    {
        panelConfirmacion.SetActive(true);
    }

    public void CancelarSalir()
    {
        panelConfirmacion.SetActive(false);
    }

    public void ConfirmarSalir()
    {
        Debug.Log("Saliendo del juego...");
        Application.Quit();
    }
}
