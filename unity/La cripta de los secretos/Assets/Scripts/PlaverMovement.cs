using UnityEngine;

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

    private float cameraPitch = 0f;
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
            Debug.Log("Anim encontrado. estaCaminando = " + estaCaminando + " | enSuelo = " + controller.isGrounded);
            anim.SetBool("estaCaminando", estaCaminando);
        }

    }

    private void RotatePlayer()
    {
        float mouseX = lookInput.x * mouseSensitivity;
        float mouseY = lookInput.y * mouseSensitivity;

        transform.Rotate(Vector3.up * mouseX);

        cameraPitch -= mouseY;
        cameraPitch = Mathf.Clamp(cameraPitch, -90f, 90f);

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
    
    public void SincronizarPitchCamara()
    {
        float anguloX = playerCamera.transform.localEulerAngles.x;
        if (anguloX > 180f) anguloX -= 360f;
        cameraPitch = Mathf.Clamp(anguloX, -90f, 90f);
    }
}
