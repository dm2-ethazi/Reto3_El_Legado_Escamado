using UnityEngine;

//Guarda la sensibilidad del mouse y del mando en PlayerPrefs,
//para que no se pierda al cerrar el juego.
public static class AjustesSensibilidad
{
    private const string ClaveMouse = "SensibilidadMouse";
    private const string ClaveMando = "SensibilidadMando";

    //Lee el valor guardado. Si todavía no hay ninguno, devuelve el valor por defecto.
    public static float LeerMouse(float porDefecto)
    {
        return PlayerPrefs.GetFloat(ClaveMouse, porDefecto);
    }

    public static float LeerMando(float porDefecto)
    {
        return PlayerPrefs.GetFloat(ClaveMando, porDefecto);
    }

    //Solo se escribe el valor aquí. Escribir en disco se hace una vez, al cerrar el panel.
    public static void GuardarMouse(float valor)
    {
        PlayerPrefs.SetFloat(ClaveMouse, valor);
    }

    public static void GuardarMando(float valor)
    {
        PlayerPrefs.SetFloat(ClaveMando, valor);
    }
}
