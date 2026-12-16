using UnityEngine;
using UnityEngine.InputSystem;

public class PlayerMovement : MonoBehaviour
{
    private Player_input controls;
    private Vector2 moveInput;
    private CharacterController controller;
    private Vector2 lookInput;
    //Animator para la animacion
    [SerializeField]
    private Animator anim;

    //Camara del jugador
    [SerializeField]
    private Camera playerCamera;
    //Sensibilidad del mouse
    [SerializeField]
    private float mouseSensitivity = 0.1f;

    //Sensibilidad del stick derecho del mando, en grados por segundo con el stick al máximo
    [SerializeField]
    private float sensibilidadMando = 150f;

    //True si el último giro vino de un mando
    private bool mirandoConMando = false;

    private float cameraPitch = 0f;

    //Limite para mirar hacia arriba (valor negativo, por ejemplo -70)
    [SerializeField]
    [Range(-89f, 0f)]
    private float limiteArriba = -70f;
    //Limite para mirar hacia abajo (valor positivo, por ejemplo 70)
    [SerializeField]
    [Range(0f, 89f)]
    private float limiteAbajo = 70f;

    //velocidad del jugador
    [SerializeField]
    private float speed = 5f;
    //Gravedad del Jugador
    [SerializeField]
    private float gravity = -20f;
    //Altura de salto
    [SerializeField]
    private float jumpHeight = 1.5f;

    private float verticalVelocity;
    
    private void Start()
    {
        Cursor.lockState = CursorLockMode.Locked;
        Cursor.visible = false;
    }

    private void Awake()
    {
        controller = GetComponent<CharacterController>();

        controls = new Player_input();

        controls.Player.Move.performed += ctx =>
        {
            moveInput = ctx.ReadValue<Vector2>();
        };

        controls.Player.Move.canceled += ctx =>
        {
            moveInput = Vector2.zero;
        };
        
        controls.Player.Look.performed += ctx =>
        {
            lookInput = ctx.ReadValue<Vector2>();

            //El mouse manda píxeles y el stick del mando manda 0..1. Se tratan distinto.
            mirandoConMando = ctx.control != null && ctx.control.device is Gamepad;
        };

        controls.Player.Look.canceled += ctx =>
        {
            lookInput = Vector2.zero;
        };
        
        controls.Player.Jump.performed += ctx =>
        {
            Jump();
        };
    }

    private void OnEnable()
    {
        controls.Enable();
    }

    private void OnDisable()
    {
        controls.Disable();
    }

    private void Update()
    {
        //Si hay animacion de movimento, la activa cuando esta caminando
        if (anim != null)
        {
            bool estaCaminando = moveInput.sqrMagnitude > 0.01f && controller.isGrounded;
            anim.SetBool("estaCaminando", estaCaminando);
        }

        Vector3 horizontalMovement =
            transform.right * moveInput.x +
            transform.forward * moveInput.y;

        controller.Move(
            horizontalMovement * speed * Time.deltaTime
        );

        if (controller.isGrounded && verticalVelocity < 0)
        {
            verticalVelocity = -2f;
        }

        verticalVelocity += gravity * Time.deltaTime;

        controller.Move(
            Vector3.up * verticalVelocity * Time.deltaTime
        );

        RotatePlayer();
        
        if (anim != null)
        {
            bool estaCaminando = moveInput.sqrMagnitude > 0.01f && controller.isGrounded;
            anim.SetBool("estaCaminando", estaCaminando);
        }

    }

    private void RotatePlayer()
    {
        float mouseX;
        float mouseY;

        if (mirandoConMando)
        {
            //El stick mantiene su posición, así que el giro va por segundo
            mouseX = lookInput.x * sensibilidadMando * Time.deltaTime;
            mouseY = lookInput.y * sensibilidadMando * Time.deltaTime;
        }
        else
        {
            mouseX = lookInput.x * mouseSensitivity;
            mouseY = lookInput.y * mouseSensitivity;
        }

        transform.Rotate(Vector3.up * mouseX);

        cameraPitch -= mouseY;
        cameraPitch = Mathf.Clamp(cameraPitch, limiteArriba, limiteAbajo);

        playerCamera.transform.localRotation =
            Quaternion.Euler(cameraPitch, 0f, 0f);
    }
    
    private void Jump()
    {
        if (!controller.isGrounded)
            return;

        verticalVelocity =
            Mathf.Sqrt(jumpHeight * -2f * gravity);
    }
    
    //Orienta al jugador (yaw) y a la camara (pitch) hacia un punto del mundo.
    //Lo usa el teletransporte para que el jugador siempre mire a su punto de mira.
    public void MirarA(Vector3 puntoMundo)
    {
        Vector3 direccion = puntoMundo - playerCamera.transform.position;
        Vector3 direccionPlana = new Vector3(direccion.x, 0f, direccion.z);

        //Giro horizontal del jugador
        if (direccionPlana.sqrMagnitude > 0.0001f)
        {
            transform.rotation = Quaternion.LookRotation(direccionPlana, Vector3.up);
        }

        //Inclinacion vertical de la camara, respetando los limites
        if (direccion.sqrMagnitude < 0.0001f)
            return;

        float anguloVertical = Mathf.Atan2(-direccion.y, direccionPlana.magnitude) * Mathf.Rad2Deg;
        cameraPitch = Mathf.Clamp(anguloVertical, limiteArriba, limiteAbajo);

        playerCamera.transform.localRotation =
            Quaternion.Euler(cameraPitch, 0f, 0f);
    }

    //Borra la entrada guardada al reactivar el script (por ejemplo, al cerrar el menú de pausa).
    public void ReiniciarEntrada()
    {
        moveInput = Vector2.zero;
        lookInput = Vector2.zero;
    }

    public void SincronizarPitchCamara()
    {
        float anguloX = playerCamera.transform.localEulerAngles.x;
        if (anguloX > 180f) anguloX -= 360f;
        cameraPitch = Mathf.Clamp(anguloX, limiteArriba, limiteAbajo);
    }
    
    public float SensibilidadMouse
    {
        get { return mouseSensitivity; }
        set { mouseSensitivity = Mathf.Max(0.001f, value); }
    }

    public float SensibilidadMando
    {
        get { return sensibilidadMando; }
        set { sensibilidadMando = Mathf.Max(1f, value); }
    }
}
