using UnityEngine;

public class Gragea : MonoBehaviour
{
    [SerializeField] private float velocidadGiro = 90f;

    void Update()
    {
        // Opcional: hace que la gragea gire sobre sí misma para llamar la atención
        transform.Rotate(0f, velocidadGiro * Time.deltaTime, 0f);
    }

    private void OnTriggerEnter(Collider other)
    {
        if (other.CompareTag("Player"))
        {
            ScoreManager.instance.SumarPunto(1);
            Destroy(gameObject);
        }
    }
}