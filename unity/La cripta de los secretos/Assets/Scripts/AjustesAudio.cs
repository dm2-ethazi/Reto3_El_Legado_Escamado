using UnityEngine;

//Guarda el volumen general en PlayerPrefs y lo aplica al iniciar el juego,
//para que no se pierda al cerrar el juego.
public static class AjustesAudio
{
    private const string ClaveVolumen = "VolumenGeneral";

    //Lee el volumen guardado (de 0 a 1). Si todavía no hay ninguno, devuelve el valor por defecto.
    public static float LeerVolumen(float porDefecto)
    {
        return PlayerPrefs.GetFloat(ClaveVolumen, porDefecto);
    }

    //Cambia el volumen de todo el audio del juego y lo guarda.
    public static void AplicarVolumen(float valor)
    {
        valor = Mathf.Clamp01(valor);
        AudioListener.volume = valor;
        PlayerPrefs.SetFloat(ClaveVolumen, valor);
    }

    //Se aplica al arrancar el juego, sin importar la escena.
    [RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.BeforeSceneLoad)]
    private static void AplicarAlIniciar()
    {
        AudioListener.volume = Mathf.Clamp01(PlayerPrefs.GetFloat(ClaveVolumen, 1f));
    }
}
