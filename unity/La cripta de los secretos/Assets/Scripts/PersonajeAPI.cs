[System.Serializable]
public class PersonajeAPI
{
    public string id;
    public string nombre;
    public string slug;
    public string casa;
    public string rol;
    public string especie;
    public string imagen_url;
    public int version;
    public string descripcion;
    public string nacimiento;
    public string nacimiento_provisional;
    public string[] nacionalidad;
    public string nacionalidad_provisional;
    public string[] alias;
    public string genero;
    public UbicacionMuggle ubicacion_muggle;
    public string magia;
    public Multimedia multimedia;
    public string creado_en;
    public string actualizado_en;
}

[System.Serializable]
public class UbicacionMuggle
{
    public string latitud;
    public string longitud;
    public string nombre_lugar;
}

[System.Serializable]
public class Multimedia
{
    public string[] imagenes;
    public string[] videos;
}