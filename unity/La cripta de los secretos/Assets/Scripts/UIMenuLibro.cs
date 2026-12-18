using System.Collections;
using UnityEngine;
using UnityEngine.Networking;
using TMPro;

public class UIMenuLibro : MonoBehaviour
{
    public static UIMenuLibro Instancia;

    [Header("Configuración API")]
    [Tooltip("Ejemplo: https://tu-api.com")]
    public string urlBaseApi;

    [Header("Referencias UI")]
    public GameObject panelLibro;
    public TextMeshProUGUI textoNombre;
    public TextMeshProUGUI textoDetalles;
    public TextMeshProUGUI textoDescripcion;

    private void Awake()
    {
        Instancia = this;
        if (panelLibro != null) panelLibro.SetActive(false);
    }

    public void AbrirLibroPorId(string idPersonaje)
    {
        panelLibro.SetActive(true);
        textoNombre.text = "Cargando...";
        textoDetalles.text = "";
        textoDescripcion.text = "Consultando registros mágicos...";

        string urlCompleta = urlBaseApi + idPersonaje;
        StartCoroutine(ObtenerDatos(urlCompleta));
    }

    public void CerrarLibro()
    {
        panelLibro.SetActive(false);
    }

    private IEnumerator ObtenerDatos(string url)
    {
        Debug.Log("Llamando a la URL: " + url);

        using (UnityWebRequest request = UnityWebRequest.Get(url))
        {
            request.timeout = 10; // Espera máximo 10 segundos para no quedarse colgado
            yield return request.SendWebRequest();

            if (request.result == UnityWebRequest.Result.Success)
            {
                string json = request.downloadHandler.text;
                Debug.Log("JSON recibido: " + json);

                PersonajeAPI datos = JsonUtility.FromJson<PersonajeAPI>(json);
                MostrarEnUI(datos);
            }
            else
            {
                Debug.LogError($"Error ({request.responseCode}): {request.error}");
                textoNombre.text = "Error " + request.responseCode;
                textoDescripcion.text = request.error;
            }
        }
    }


    private void MostrarEnUI(PersonajeAPI datos)
    {
        textoNombre.text = datos.nombre;

        // Comprobamos campos opcionales o arrays antes de mostrarlos
        string lugar = (datos.ubicacion_muggle != null && !string.IsNullOrEmpty(datos.ubicacion_muggle.nombre_lugar))
            ? datos.ubicacion_muggle.nombre_lugar
            : "Desconocido";

        string nac = (datos.nacionalidad != null && datos.nacionalidad.Length > 0)
            ? string.Join(", ", datos.nacionalidad)
            : "Desconocida";

        textoDetalles.text =
            $"<b>Casa:</b> {datos.casa ?? "Sin casa"}\n" +
            $"<b>Rol:</b> {datos.rol ?? "-"}\n" +
            $"<b>Especie:</b> {datos.especie ?? "-"}\n" +
            $"<b>Nacimiento:</b> {datos.nacimiento ?? "-"}\n" +
            $"<b>Nacionalidad:</b> {nac}\n" +
            $"<b>Ubicación:</b> {lugar}";

        textoDescripcion.text = !string.IsNullOrEmpty(datos.descripcion)
            ? datos.descripcion
            : "Sin descripción registrada en este tomo.";
    }
}
