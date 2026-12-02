using UnityEngine;
using UnityEngine.InputSystem;

public class LibroInteractivo : MonoBehaviour
{
    [Header("ID en la API")]
    public string idRegistro = "0d989279-ed77-450b-bf0f-097c48a11256";

    [Header("UI de Aviso")]
    public GameObject avisoInteractuarUI;

    private bool jugadorCerca = false;

    void Update()
    {
        if (!jugadorCerca || Keyboard.current == null) return;

        if (Keyboard.current.fKey.wasPressedThisFrame)
        {
            if (avisoInteractuarUI != null) avisoInteractuarUI.SetActive(false);
            UIMenuLibro.Instancia.AbrirLibroPorId(idRegistro);
        }

        if (Keyboard.current.escapeKey.wasPressedThisFrame && UIMenuLibro.Instancia.panelLibro.activeSelf)
        {
            UIMenuLibro.Instancia.CerrarLibro();
        }
    }

    private void OnTriggerEnter(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = true;
            if (avisoInteractuarUI != null) avisoInteractuarUI.SetActive(true);
        }
    }

    private void OnTriggerExit(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = false;
            if (avisoInteractuarUI != null) avisoInteractuarUI.SetActive(false);
            UIMenuLibro.Instancia.CerrarLibro();
        }
    }
}