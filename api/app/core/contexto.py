"""Contexto compartido durante el ciclo de vida de una petición.

El identificador de petición se guarda en una variable de contexto para que
pueda recuperarse desde cualquier capa sin pasarlo como argumento.
"""

from __future__ import annotations

from contextvars import ContextVar, Token
from uuid import UUID, uuid4

_IDENTIFICADOR_PETICION: ContextVar[str] = ContextVar("request_id", default="-")


def generar_identificador_peticion() -> str:
    """Genera un identificador nuevo en formato UUID."""
    return str(uuid4())


def normalizar_identificador_peticion(valor: str | None) -> str:
    """Reutiliza el identificador recibido si es un UUID válido.

    Si la cabecera no existe o no es un UUID se genera uno nuevo, de modo que
    nunca se registran en el log valores arbitrarios enviados por el cliente.
    """
    if valor:
        try:
            return str(UUID(valor.strip()))
        except (ValueError, AttributeError):
            return generar_identificador_peticion()
    return generar_identificador_peticion()


def establecer_identificador_peticion(valor: str) -> Token[str]:
    """Fija el identificador en el contexto actual y devuelve el token de restauración."""
    return _IDENTIFICADOR_PETICION.set(valor)


def restablecer_identificador_peticion(token: Token[str]) -> None:
    """Restaura el contexto previo al terminar la petición."""
    _IDENTIFICADOR_PETICION.reset(token)


def obtener_identificador_peticion() -> str:
    """Devuelve el identificador de la petición en curso."""
    return _IDENTIFICADOR_PETICION.get()
