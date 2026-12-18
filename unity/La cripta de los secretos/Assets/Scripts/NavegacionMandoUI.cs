using System.Collections.Generic;
using UnityEngine;
using UnityEngine.UI;
using UnityEngine.EventSystems;
using UnityEngine.InputSystem;

//Puntero para los menús con el mando, por saltos.
//Mueve el mouse del ordenador, así se usa el puntero que ya tiene el juego (la varita).
//Al inclinar el stick, el puntero salta al botón o deslizador que hay en esa dirección.
//A pulsa el elemento donde está el puntero.
//Para mover un deslizador: pulsar A encima, mover el stick y volver a pulsar A para soltarlo.
//Con 'soloEnPausa' marcado, actúa cuando el tiempo está parado (pausa).
//Desmarcado, actúa siempre: sirve para menús de otras escenas, como el menú de inicio.
public class NavegacionMandoUI : MonoBehaviour
{
    [Header("Cuándo funciona")]
    [Tooltip("Márcalo en un menú de pausa: el mando solo actúa con el tiempo parado. Desmárcalo en un menú que no para el tiempo, como el menú de inicio.")]
    [SerializeField] private bool soloEnPausa = true;

    [Header("Salto")]
    [Tooltip("Cuánto hay que inclinar el stick para saltar. 0.6 es bastante.")]
    [SerializeField] private float umbralSalto = 0.6f;

    [Header("Deslizadores")]
    [Tooltip("Parte del recorrido que cambia por segundo con el stick o la cruceta. 0.5 es la mitad por segundo.")]
    [SerializeField] private float velocidadDeslizador = 0.5f;

    private Canvas lienzo;

    private Vector2 posicionPantalla;
    private bool posicionPuesta = false;

    //Si es true, hay que soltar el stick antes de saltar otra vez.
    private bool esperandoSuelte = false;

    //Deslizador que se está moviendo: se pulsó A encima y falta pulsar A otra vez para soltarlo.
    private Slider deslizadorEditando;

    //Datos para saber qué hay debajo del puntero y para pulsarlo.
    private PointerEventData datos;
    private readonly List<RaycastResult> resultados = new List<RaycastResult>();

    private void Start()
    {
        lienzo = GetComponentInParent<Canvas>();

        if (lienzo == null)
            lienzo = FindObjectOfType<Canvas>();

        if (lienzo == null)
            Debug.LogWarning("NavegacionMandoUI: no hay ningún Canvas en la escena.");

        QuitarNavegacionDeslizadores();
    }

    //La navegación automática de Unity mueve el deslizador al inclinar el stick.
    //Este script ya lo mueve, así que se quita para que no se mueva dos veces.
    private void QuitarNavegacionDeslizadores()
    {
        if (lienzo == null) return;

        Slider[] deslizadores = lienzo.GetComponentsInChildren<Slider>(true);

        foreach (Slider deslizador in deslizadores)
        {
            Navigation navegacion = deslizador.navigation;
            navegacion.mode = Navigation.Mode.None;
            deslizador.navigation = navegacion;
        }
    }

    private void Update()
    {
        Mouse mouse = Mouse.current;

        if (mouse == null || lienzo == null) return;

        //En un menú de pausa, sin pausa el mando no toca el puntero.
        bool activo = !soloEnPausa || Time.timeScale == 0f;

        if (!activo)
        {
            posicionPuesta = false;
            esperandoSuelte = false;
            deslizadorEditando = null;
            return;
        }

        //La primera vez que se pausa, el puntero va al elemento más cercano al centro.
        if (!posicionPuesta)
        {
            posicionPuesta = true;
            IrAlCentro();
        }

        posicionPantalla = mouse.position.ReadValue();

        if (EventSystem.current == null) return;

        if (datos == null)
            datos = new PointerEventData(EventSystem.current);

        //Primero se mira si hay un deslizador debajo: cambia cómo responde el stick.
        datos.position = posicionPantalla;
        GameObject objetoInicial = ObjetoBajoPuntero();
        Slider deslizador = objetoInicial != null ? objetoInicial.GetComponentInParent<Slider>() : null;

        Navegar(deslizador);

        //El salto cambia la posición: se vuelve a mirar qué hay debajo.
        posicionPantalla = mouse.position.ReadValue();
        datos.position = posicionPantalla;

        GameObject objeto = ObjetoBajoPuntero();
        deslizador = objeto != null ? objeto.GetComponentInParent<Slider>() : null;

        QuitarSeleccion();
        LeerClick(objeto);
    }

    //Lee el stick con más movimiento y la cruceta. Devuelve el vector más grande.
    private Vector2 LeerEntrada()
    {
        Gamepad mando = Gamepad.current;
        if (mando == null) return Vector2.zero;

        Vector2 izquierdo = mando.leftStick.ReadValue();
        Vector2 derecho = mando.rightStick.ReadValue();
        Vector2 cruceta = mando.dpad.ReadValue();

        Vector2 entrada = izquierdo;
        if (derecho.sqrMagnitude > entrada.sqrMagnitude) entrada = derecho;
        if (cruceta.sqrMagnitude > entrada.sqrMagnitude) entrada = cruceta;

        return entrada;
    }

    //Mueve el puntero por saltos. Para cambiar un deslizador: pulsar A encima, mover el stick
    //y volver a pulsar A para soltarlo.
    private void Navegar(Slider deslizador)
    {
        Gamepad mando = Gamepad.current;
        bool pulsadoA = mando != null && mando.buttonSouth.wasPressedThisFrame;

        //Ya está moviendo un deslizador.
        if (deslizadorEditando != null)
        {
            //Si el puntero ya no está encima (por ejemplo, porque se movió el mouse) o se pulsa A,
            //se suelta el deslizador.
            if (deslizador != deslizadorEditando || pulsadoA)
            {
                deslizadorEditando = null;
                esperandoSuelte = true;
                return;
            }

            Vector2 movimiento = LeerEntrada();

            if (Mathf.Abs(movimiento.x) > 0.2f)
            {
                float rango = deslizadorEditando.maxValue - deslizadorEditando.minValue;
                deslizadorEditando.value += movimiento.x * rango * velocidadDeslizador * Time.unscaledDeltaTime;
            }

            return;
        }

        Vector2 entrada = LeerEntrada();

        //Con el puntero encima de un deslizador, A lo agarra. Así no salta ni se mueve solo.
        if (deslizador != null && pulsadoA)
        {
            deslizadorEditando = deslizador;
            esperandoSuelte = true;
            return;
        }

        if (entrada.magnitude < 0.3f)
        {
            esperandoSuelte = false;
            return;
        }

        if (entrada.magnitude < umbralSalto || esperandoSuelte) return;

        Saltar(entrada.normalized);
        esperandoSuelte = true;
    }

    //Salta al elemento más cercano en la dirección del stick.
    private void Saltar(Vector2 direccion)
    {
        List<Selectable> elementos = BuscarElementos();
        if (elementos.Count == 0) return;

        Selectable mejor = null;
        float mejorPuntaje = float.MaxValue;

        foreach (Selectable elemento in elementos)
        {
            RectTransform recto = elemento.GetComponent<RectTransform>();
            if (recto == null) continue;

            Vector2 centro = CentroEnPantalla(recto);
            Vector2 diferencia = centro - posicionPantalla;

            if (diferencia.sqrMagnitude < 400f) continue;   //Es el mismo elemento.

            float alineado = Vector2.Dot(diferencia.normalized, direccion);
            if (alineado < 0.5f) continue;                  //No está en esa dirección.

            //Cuenta la distancia, con castigo si no está bien alineado.
            float puntaje = diferencia.magnitude * (1f + (1f - alineado) * 2f);

            if (puntaje < mejorPuntaje)
            {
                mejorPuntaje = puntaje;
                mejor = elemento;
            }
        }

        if (mejor == null) return;

        MoverPuntero(CentroEnPantalla(mejor.GetComponent<RectTransform>()));
    }

    //Al empezar la pausa, el puntero va al elemento más cercano al centro de la pantalla.
    private void IrAlCentro()
    {
        Vector2 centro = new Vector2(Screen.width * 0.5f, Screen.height * 0.5f);
        Vector2 destino = centro;

        float mejorDistancia = float.MaxValue;

        foreach (Selectable elemento in BuscarElementos())
        {
            RectTransform recto = elemento.GetComponent<RectTransform>();
            if (recto == null) continue;

            Vector2 posicion = CentroEnPantalla(recto);
            float distancia = (posicion - centro).sqrMagnitude;

            if (distancia < mejorDistancia)
            {
                mejorDistancia = distancia;
                destino = posicion;
            }
        }

        MoverPuntero(destino);
    }

    //Mueve el mouse del ordenador: así el juego dibuja su propio puntero ahí.
    private void MoverPuntero(Vector2 destino)
    {
        destino.x = Mathf.Clamp(destino.x, 0f, Screen.width);
        destino.y = Mathf.Clamp(destino.y, 0f, Screen.height);

        posicionPantalla = destino;

        if (Mouse.current != null)
            Mouse.current.WarpCursorPosition(destino);
    }

    //Lista de botones, deslizadores y demás elementos que se pueden usar ahora.
    private List<Selectable> BuscarElementos()
    {
        List<Selectable> lista = new List<Selectable>();

        if (lienzo == null) return lista;

        Selectable[] todos = lienzo.GetComponentsInChildren<Selectable>(false);

        foreach (Selectable elemento in todos)
        {
            if (!elemento.gameObject.activeInHierarchy) continue;
            if (!elemento.IsActive() || !elemento.IsInteractable()) continue;

            lista.Add(elemento);
        }

        return lista;
    }

    //Centro del elemento, en píxeles de la pantalla.
    private Vector2 CentroEnPantalla(RectTransform recto)
    {
        Vector3 mundo = recto.TransformPoint(recto.rect.center);

        if (lienzo == null || lienzo.renderMode == RenderMode.ScreenSpaceOverlay)
            return mundo;

        Camera camara = lienzo.worldCamera != null ? lienzo.worldCamera : Camera.main;

        return RectTransformUtility.WorldToScreenPoint(camara, mundo);
    }

    //Devuelve el primer objeto de la UI que hay debajo del puntero.
    private GameObject ObjetoBajoPuntero()
    {
        resultados.Clear();
        EventSystem.current.RaycastAll(datos, resultados);

        return resultados.Count > 0 ? resultados[0].gameObject : null;
    }

    //El EventSystem de Unity mueve el deslizador seleccionado con el stick.
    //Este script ya mueve el puntero y los deslizadores, así que no se selecciona nada.
    private void QuitarSeleccion()
    {
        if (EventSystem.current == null) return;

        if (EventSystem.current.currentSelectedGameObject != null)
            EventSystem.current.SetSelectedGameObject(null);
    }

    //El botón A pulsa el botón que hay debajo del puntero.
    private void LeerClick(GameObject objeto)
    {
        Gamepad mando = Gamepad.current;
        if (mando == null) return;

        if (!mando.buttonSouth.wasPressedThisFrame) return;

        GameObject objetivo = ExecuteEvents.GetEventHandler<IPointerClickHandler>(objeto);
        if (objetivo == null) return;

        datos.button = PointerEventData.InputButton.Left;
        datos.clickCount = 1;

        ExecuteEvents.Execute(objetivo, datos, ExecuteEvents.pointerClickHandler);
    }
}
