using UnityEngine;
using UnityEngine.UI;
using TMPro;

//Panel de opciones dentro del menú de pausa.
//Cambia la sensibilidad del mouse y del stick derecho, la cantidad de scanlines del filtro CRT y el volumen general.
public class MenuOpciones : MonoBehaviour
{
    [Header("Jugador")]
    [Tooltip("Script del jugador. Si se deja vacío, se busca solo.")]
    [SerializeField] private PlayerMovement jugador;

    [Header("Deslizadores")]
    [Tooltip("Deslizador de la sensibilidad del mouse.")]
    [SerializeField] private Slider sliderMouse;

    [Tooltip("Deslizador de la sensibilidad del stick derecho.")]
    [SerializeField] private Slider sliderMando;

    [Header("Textos")]
    [Tooltip("Texto donde se ve el valor del mouse.")]
    [SerializeField] private TextMeshProUGUI textoMouse;

    [Tooltip("Texto donde se ve el valor del stick derecho.")]
    [SerializeField] private TextMeshProUGUI textoMando;

    [Header("Límites del mouse")]
    [SerializeField] private float mouseMinimo = 0.01f;
    [SerializeField] private float mouseMaximo = 0.5f;

    [Header("Límites del stick derecho")]
    [SerializeField] private float mandoMinimo = 25f;
    [SerializeField] private float mandoMaximo = 500f;

    [Header("Volumen")]
    [Tooltip("Deslizador del volumen general (de 0 a 1).")]
    [SerializeField] private Slider sliderVolumen;

    [Tooltip("Texto donde se ve el valor del volumen en porcentaje. Opcional.")]
    [SerializeField] private TextMeshProUGUI textoVolumen;

    [Header("Filtro CRT")]
    [Tooltip("Objeto con el filtro si es una imagen de UI (RawImage o Image del Canvas).")]
    [SerializeField] private Graphic graficoFiltro;

    [Tooltip("Objeto con el filtro si está en un Quad o similar (tiene Renderer).")]
    [SerializeField] private Renderer pantallaFiltro;

    [Tooltip("Si prefieres arrastrar el material directamente, ponlo aquí. Si no, deja vacío.")]
    [SerializeField] private Material materialFiltroCRT;

    [Tooltip("Deslizador que cambia la Y de 'frecuencia': más Y, más scanlines.")]
    [SerializeField] private Slider sliderScanlines;

    [Tooltip("Texto donde se ve el valor de las scanlines.")]
    [SerializeField] private TextMeshProUGUI textoScanlines;

    [Header("Límites de las scanlines")]
    [SerializeField] private float frecuenciaMinima = 100f;
    [SerializeField] private float frecuenciaMaxima = 2000f;

    [Header("Valores por defecto")]
    [Tooltip("Valor del mouse al que vuelve el botón Restablecer.")]
    [SerializeField] private float mousePorDefecto = 0.1f;

    [Tooltip("Valor del stick derecho al que vuelve el botón Restablecer.")]
    [SerializeField] private float mandoPorDefecto = 150f;

    [Tooltip("Valor de las scanlines al que vuelve el botón Restablecer.")]
    [SerializeField] private float scanlinesPorDefecto = 800f;

    [Tooltip("Valor del volumen al que vuelve el botón Restablecer (de 0 a 1).")]
    [SerializeField] private float volumenPorDefecto = 1f;

    [Tooltip("Botón que vuelve a poner los cuatro valores por defecto. Opcional.")]
    [SerializeField] private Button botonRestablecer;

    //Clave guardada del valor de las scanlines.
    private const string CLAVE_FRECUENCIA = "FrecuenciaCRT";

    private float sensibilidadMouse = 0.1f;
    private float sensibilidadMando = 150f;
    private float volumen = 1f;

    //Material del filtro, nombre real de su valor y valor actual de la Y.
    private Material filtro;
    private string nombrePropiedad = "";
    private float frecuenciaY = 800f;

    //El panel empieza oculto, así que esto corre la primera vez que se abre.
    private void Awake()
    {
        if (jugador == null)
            jugador = FindObjectOfType<PlayerMovement>();

        //Partimos del valor que tiene el jugador (o del guardado, si ya existe).
        if (jugador != null)
        {
            sensibilidadMouse = jugador.SensibilidadMouse;
            sensibilidadMando = jugador.SensibilidadMando;
        }

        sensibilidadMouse = AjustesSensibilidad.LeerMouse(sensibilidadMouse);
        sensibilidadMando = AjustesSensibilidad.LeerMando(sensibilidadMando);

        //Los límites del deslizador los pone el script, no importa cómo esté en el inspector.
        if (sliderMouse != null)
        {
            sliderMouse.minValue = mouseMinimo;
            sliderMouse.maxValue = mouseMaximo;
            sliderMouse.wholeNumbers = false;
            sliderMouse.SetValueWithoutNotify(Mathf.Clamp(sensibilidadMouse, mouseMinimo, mouseMaximo));
            sliderMouse.onValueChanged.AddListener(CambiarMouse);
        }

        if (sliderMando != null)
        {
            sliderMando.minValue = mandoMinimo;
            sliderMando.maxValue = mandoMaximo;
            sliderMando.wholeNumbers = false;
            sliderMando.SetValueWithoutNotify(Mathf.Clamp(sensibilidadMando, mandoMinimo, mandoMaximo));
            sliderMando.onValueChanged.AddListener(CambiarMando);
        }

        volumen = AjustesAudio.LeerVolumen(volumenPorDefecto);

        if (sliderVolumen != null)
        {
            sliderVolumen.minValue = 0f;
            sliderVolumen.maxValue = 1f;
            sliderVolumen.wholeNumbers = false;
            sliderVolumen.SetValueWithoutNotify(Mathf.Clamp01(volumen));
            sliderVolumen.onValueChanged.AddListener(CambiarVolumen);
        }

        PrepararFiltroCRT();

        if (botonRestablecer != null)
            botonRestablecer.onClick.AddListener(Restablecer);

        Aplicar();
    }

    //Vuelve a poner los cuatro deslizadores en su valor por defecto.
    public void Restablecer()
    {
        sensibilidadMouse = mousePorDefecto;
        sensibilidadMando = mandoPorDefecto;
        frecuenciaY = scanlinesPorDefecto;
        volumen = volumenPorDefecto;

        if (sliderMouse != null)
            sliderMouse.SetValueWithoutNotify(Mathf.Clamp(sensibilidadMouse, sliderMouse.minValue, sliderMouse.maxValue));

        if (sliderMando != null)
            sliderMando.SetValueWithoutNotify(Mathf.Clamp(sensibilidadMando, sliderMando.minValue, sliderMando.maxValue));

        if (sliderScanlines != null)
        {
            //Si el valor por defecto es mayor que el máximo, se sube el máximo.
            sliderScanlines.maxValue = Mathf.Max(frecuenciaMaxima, frecuenciaY);
            sliderScanlines.SetValueWithoutNotify(
                Mathf.Clamp(frecuenciaY, sliderScanlines.minValue, sliderScanlines.maxValue));
        }

        if (sliderVolumen != null)
            sliderVolumen.SetValueWithoutNotify(Mathf.Clamp01(volumen));

        Aplicar();
        AplicarScanlines();
    }

    //Se llama cada vez que el jugador mueve el deslizador del mouse.
    private void CambiarMouse(float valor)
    {
        sensibilidadMouse = valor;
        Aplicar();
    }

    //Se llama cada vez que el jugador mueve el deslizador del stick derecho.
    private void CambiarMando(float valor)
    {
        sensibilidadMando = valor;
        Aplicar();
    }

    //Se llama cada vez que el jugador mueve el deslizador del volumen.
    private void CambiarVolumen(float valor)
    {
        volumen = valor;
        Aplicar();
    }

    //Busca el material del filtro, busca su valor y pone el deslizador de las scanlines.
    private void PrepararFiltroCRT()
    {
        filtro = BuscarMaterial();

        if (filtro == null)
        {
            Debug.LogWarning("MenuOpciones: no hay material del filtro. Arrastra el objeto del filtro_crt en 'Grafico Filtro' o en 'Pantalla Filtro'.");
            return;
        }

        nombrePropiedad = BuscarPropiedad();

        if (string.IsNullOrEmpty(nombrePropiedad))
        {
            Debug.LogWarning("MenuOpciones: el material " + filtro.name + " no tiene ninguna propiedad con 'frecuencia'. Estas son sus propiedades:");
            MostrarPropiedades();
            return;
        }

        Debug.Log("MenuOpciones: filtro " + filtro.name + ", uso la propiedad '" + nombrePropiedad + "'.");

        //Partimos de la Y que ya tiene el filtro, o de la guardada.
        frecuenciaY = filtro.GetVector(nombrePropiedad).y;
        frecuenciaY = PlayerPrefs.GetFloat(CLAVE_FRECUENCIA, frecuenciaY);

        if (sliderScanlines != null)
        {
            sliderScanlines.minValue = frecuenciaMinima;
            sliderScanlines.maxValue = Mathf.Max(frecuenciaMaxima, frecuenciaY);
            sliderScanlines.wholeNumbers = false;
            sliderScanlines.SetValueWithoutNotify(
                Mathf.Clamp(frecuenciaY, sliderScanlines.minValue, sliderScanlines.maxValue));
            sliderScanlines.onValueChanged.AddListener(CambiarScanlines);
        }

        AplicarScanlines();
    }

    //Se llama cada vez que el jugador mueve el deslizador de scanlines.
    private void CambiarScanlines(float valor)
    {
        frecuenciaY = valor;
        AplicarScanlines();
    }

    //Busca el material del filtro en los tres campos, en orden.
    private Material BuscarMaterial()
    {
        //Con un objeto de UI se hace una copia, para no cambiar el material del proyecto.
        if (graficoFiltro != null)
        {
            filtro = new Material(graficoFiltro.material);
            graficoFiltro.material = filtro;
            return filtro;
        }

        //Renderer.material ya devuelve una copia.
        if (pantallaFiltro != null)
            return pantallaFiltro.material;

        return materialFiltroCRT;
    }

    //Busca el nombre real del valor en el shader.
    //Puede ser "frecuencia", "_frecuencia" u otro nombre parecido.
    private string BuscarPropiedad()
    {
        string[] nombres = { "frecuencia", "_frecuencia", "_Frecuencia", "Frecuencia", "_Frequency", "frequency" };

        foreach (string nombre in nombres)
        {
            if (filtro.HasProperty(nombre))
                return nombre;
        }

        Shader shader = filtro.shader;
        if (shader == null) return null;

        for (int i = 0; i < shader.GetPropertyCount(); i++)
        {
            string nombre = shader.GetPropertyName(i);
            if (nombre.ToLower().Contains("frecuencia"))
                return nombre;
        }

        return null;
    }

    //Escribe en la consola todas las propiedades del shader, para ver los nombres reales.
    private void MostrarPropiedades()
    {
        if (filtro == null || filtro.shader == null) return;

        Shader shader = filtro.shader;

        for (int i = 0; i < shader.GetPropertyCount(); i++)
        {
            Debug.Log("  propiedad: " + shader.GetPropertyName(i) + " | tipo: " + shader.GetPropertyType(i));
        }
    }

    //Cambia solo la Y del vector. La X se queda igual siempre.
    private void AplicarScanlines()
    {
        if (filtro != null && !string.IsNullOrEmpty(nombrePropiedad))
        {
            Vector4 actual = filtro.GetVector(nombrePropiedad);
            actual.y = frecuenciaY;
            filtro.SetVector(nombrePropiedad, actual);
        }

        PlayerPrefs.SetFloat(CLAVE_FRECUENCIA, frecuenciaY);

        if (textoScanlines != null)
            textoScanlines.text = "Scanlines: " + frecuenciaY.ToString("0");
    }

    //Cambia la sensibilidad del jugador y el volumen, los guarda y actualiza los textos.
    private void Aplicar()
    {
        if (jugador == null)
            jugador = FindObjectOfType<PlayerMovement>();

        if (jugador != null)
        {
            jugador.SensibilidadMouse = sensibilidadMouse;
            jugador.SensibilidadMando = sensibilidadMando;
        }

        AjustesSensibilidad.GuardarMouse(sensibilidadMouse);
        AjustesSensibilidad.GuardarMando(sensibilidadMando);
        AjustesAudio.AplicarVolumen(volumen);

        if (textoVolumen != null)
            textoVolumen.text = "Volumen: " + (volumen * 100f).ToString("0") + "%";

        if (textoMouse != null)
            textoMouse.text = "Mouse: " + sensibilidadMouse.ToString("0.00");

        if (textoMando != null)
            textoMando.text = "Mando: " + sensibilidadMando.ToString("0");
    }

    //Se guarda al cerrar el panel, no en cada movimiento del deslizador.
    private void OnDisable()
    {
        PlayerPrefs.Save();
    }
}
