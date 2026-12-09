#if UNITY_EDITOR
using UnityEditor;
using UnityEngine;
using System.IO;

public static class RadialGlowGenerator
{
    [MenuItem("Tools/Crear textura de halo radial")]
    static void Generate()
    {
        const int size = 256;
        var tex = new Texture2D(size, size, TextureFormat.RGBA32, false);
        var pixels = new Color32[size * size];
        float center = (size - 1) * 0.5f;

        for (int y = 0; y < size; y++)
        for (int x = 0; x < size; x++)
        {
            float d = Vector2.Distance(new Vector2(x, y), new Vector2(center, center)) / center;
            float a = Mathf.Clamp01(1f - d);
            a = a * a;   // cae suave hacia el borde
            pixels[y * size + x] = new Color(1f, 1f, 1f, a);
        }

        tex.SetPixels32(pixels);
        tex.Apply();

        string path = "Assets/halo_radial.png";
        File.WriteAllBytes(path, tex.EncodeToPNG());
        AssetDatabase.ImportAsset(path);
        Debug.Log("Textura creada en " + path);
    }
}
#endif