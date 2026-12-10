using UnityEngine;
using UnityEngine.InputSystem;

public class LibroInteractivo : MonoBehaviour
{
    [Header("ID en la API")]
    public string idRegistro = "0d989279-ed77-450b-bf0f-097c48a11256";

    [Header("UI de Aviso")]
    //Ya no hace falta el aviso de "Pulsa F": el menú se abre al acercarse.
    public GameObject avisoInteractuarUI;

    private bool jugadorCerca = false;

    void Update()
    {
        if (!jugadorCerca || Keyboard.current == null) return;

        //El menú se abre al acercarse, así que F ya no se usa para abrirlo.
        if (Keyboard.current.escapeKey.wasPressedThisFrame &&
            UIMenuLibro.Instancia != null &&
            UIMenuLibro.Instancia.panelLibro.activeSelf)
        {
            UIMenuLibro.Instancia.CerrarLibro();
        }
    }

    private void OnTriggerEnter(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = true;

            if (avisoInteractuarUI != null) avisoInteractuarUI.SetActive(false);

            if (UIMenuLibro.Instancia != null)
                UIMenuLibro.Instancia.AbrirLibroPorId(idRegistro);
        }
    }

    private void OnTriggerExit(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            jugadorCerca = false;

            if (avisoInteractuarUI != null) avisoInteractuarUI.SetActive(false);

            if (UIMenuLibro.Instancia != null)
                UIMenuLibro.Instancia.CerrarLibro();
        }
    }
}
