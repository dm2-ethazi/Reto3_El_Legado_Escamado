using UnityEngine;
using TMPro;

public class ScoreManager : MonoBehaviour
{
    public static ScoreManager instance;

    [SerializeField] private TextMeshProUGUI scoreText;
    public static int score = 0;

    void Awake()
    {
        instance = this;
    }

    void Start()
    {
        ActualizarTexto();
    }

    public void SumarPunto(int cantidad)
    {
        score += cantidad;
        ActualizarTexto();
    }

    private void ActualizarTexto()
    {
        scoreText.text = ""+score;
    }
}