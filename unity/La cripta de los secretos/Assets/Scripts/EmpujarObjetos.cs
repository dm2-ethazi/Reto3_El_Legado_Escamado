using UnityEngine;

public class EmpujarObjetos : MonoBehaviour
{
    public float fuerzaEmpuje = 2.0f;

    // Se ejecuta automáticamente cuando el CharacterController choca con algo
    void OnControllerColliderHit(ControllerColliderHit hit)
    {
        Rigidbody cuerpo = hit.collider.attachedRigidbody;

        // Si el objeto no tiene Rigidbody o es estático (Kinematic), no hace nada
        if (cuerpo == null || cuerpo.isKinematic)
        {
            return;
        }

        // Evita empujar objetos hacia abajo si el jugador salta encima de ellos
        if (hit.moveDirection.y < -0.3f)
        {
            return;
        }

        // Calcula la dirección horizontal del empuje y aplica velocidad
        Vector3 direccionEmpuje = new Vector3(hit.moveDirection.x, 0, hit.moveDirection.z);
        cuerpo.linearVelocity = direccionEmpuje * fuerzaEmpuje;
    }
}
