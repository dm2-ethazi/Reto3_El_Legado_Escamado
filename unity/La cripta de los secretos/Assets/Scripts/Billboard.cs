using UnityEngine;

public class BillboardHalo : MonoBehaviour
{
    void LateUpdate()
    {
        var cam = Camera.main;
        if (!cam) return;
        // rotation (mundo), no localRotation: anula el giro del padre
        transform.rotation = cam.transform.rotation;
    }
}