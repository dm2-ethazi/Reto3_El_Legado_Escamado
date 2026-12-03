"""Manejadores globales de excepciones con formato de error homogéneo."""

from __future__ import annotations

import logging
from http import HTTPStatus

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as HTTPExceptionStarlette

from app.core.contexto import (
    establecer_identificador_peticion,
    normalizar_identificador_peticion,
    obtener_identificador_peticion,
    restablecer_identificador_peticion,
)
from app.core.exceptions import AnuarioException

logger = logging.getLogger(__name__)

CABECERA_IDENTIFICADOR_PETICION = "X-Request-ID"

_CODIGOS_POR_ESTADO: dict[int, str] = {
    400: "PETICION_INVALIDA",
    401: "NO_AUTENTICADO",
    403: "ACCESO_DENEGADO",
    404: "RECURSO_NO_ENCONTRADO",
    405: "METODO_NO_PERMITIDO",
    409: "CONFLICTO_DATOS",
    413: "ARCHIVO_DEMASIADO_GRANDE",
    415: "TIPO_NO_SOPORTADO",
    422: "ERROR_VALIDACION",
    429: "DEMASIADAS_PETICIONES",
    500: "ERROR_INTERNO",
    502: "API_EXTERNA_NO_DISPONIBLE",
    503: "SERVICIO_NO_DISPONIBLE",
}

_MENSAJES_POR_ESTADO: dict[int, str] = {
    400: "La petición no es válida.",
    401: "Es necesario autenticarse para acceder al recurso.",
    403: "No hay permisos para realizar esta operación.",
    404: "El recurso solicitado no existe.",
    405: "El método HTTP no está permitido para esta ruta.",
    409: "La operación entra en conflicto con el estado actual de los datos.",
    413: "El contenido enviado supera el tamaño permitido.",
    415: "El formato del contenido no está soportado.",
    422: "Los datos enviados no se pueden procesar.",
    429: "Se han realizado demasiadas peticiones.",
    500: "Se ha producido un error interno.",
    502: "Un servicio externo no está disponible.",
    503: "El servicio no está disponible temporalmente.",
}


def _respuesta_error(
    estado: int,
    codigo: str,
    mensaje: str,
    cabeceras: dict[str, str] | None = None,
) -> JSONResponse:
    """Construye la respuesta de error común a todos los endpoints."""
    contenido = {
        "status": estado,
        "error": codigo,
        "message": mensaje,
        "request_id": obtener_identificador_peticion(),
    }
    return JSONResponse(status_code=estado, content=contenido, headers=cabeceras)


def _describir_validacion(errores: list[dict[str, object]]) -> str:
    """Resume los errores de Pydantic en un mensaje legible."""
    descripciones: list[str] = []
    for error in errores[:3]:
        ubicacion = [
            str(parte) for parte in error.get("loc", ()) if parte not in {"body", "query", "path"}
        ]
        detalle = str(error.get("msg", "valor no válido"))
        descripciones.append(f"{'.'.join(ubicacion)}: {detalle}" if ubicacion else detalle)
    return "Petición inválida. " + "; ".join(descripciones)


def _mensaje_http(estado: int, detalle: object) -> str:
    """Usa el mensaje propio de la excepción si aporta información."""
    try:
        frase_estandar = HTTPStatus(estado).phrase
    except ValueError:
        frase_estandar = ""
    if isinstance(detalle, str) and detalle and detalle != frase_estandar:
        return detalle
    return _MENSAJES_POR_ESTADO.get(estado, "La petición no pudo completarse.")


async def manejar_anuario(_: Request, exc: AnuarioException) -> JSONResponse:
    """Traduce las excepciones del dominio al contrato de error."""
    nivel = logging.WARNING if exc.estado_http < 500 else logging.ERROR
    logger.log(nivel, "%s: %s", exc.codigo, exc.mensaje)
    return _respuesta_error(exc.estado_http, exc.codigo, exc.mensaje, exc.cabeceras)


async def manejar_validacion(_: Request, exc: RequestValidationError) -> JSONResponse:
    """Devuelve 422 con un resumen de los campos inválidos."""
    logger.warning("Petición inválida: %s", exc.errors())
    return _respuesta_error(422, "ERROR_VALIDACION", _describir_validacion(exc.errors()))


async def manejar_http(_: Request, exc: HTTPExceptionStarlette) -> JSONResponse:
    """Normaliza las HTTPException de Starlette y FastAPI."""
    estado = exc.status_code
    logger.warning("HTTP %s: %s", estado, exc.detail)
    return _respuesta_error(
        estado,
        _CODIGOS_POR_ESTADO.get(estado, f"ERROR_HTTP_{estado}"),
        _mensaje_http(estado, exc.detail),
        exc.headers,
    )


async def manejar_inesperada(peticion: Request, exc: Exception) -> JSONResponse:
    """Oculta los detalles técnicos y conserva la trazabilidad."""

    identificador = getattr(peticion.state, "request_id", None)

    if identificador is None:
        identificador = normalizar_identificador_peticion(
            peticion.headers.get(CABECERA_IDENTIFICADOR_PETICION)
        )

    token = establecer_identificador_peticion(identificador)

    try:
        logger.exception("Error no controlado: %s", type(exc).__name__)

        return _respuesta_error(
            500,
            "ERROR_INTERNO",
            _MENSAJES_POR_ESTADO[500],
            cabeceras={
                CABECERA_IDENTIFICADOR_PETICION: identificador,
            },
        )
    finally:
        restablecer_identificador_peticion(token)


def registrar_manejadores_excepciones(aplicacion: FastAPI) -> None:
    """Asocia los manejadores globales a la aplicación."""
    aplicacion.add_exception_handler(AnuarioException, manejar_anuario)
    aplicacion.add_exception_handler(RequestValidationError, manejar_validacion)
    aplicacion.add_exception_handler(HTTPExceptionStarlette, manejar_http)
    aplicacion.add_exception_handler(Exception, manejar_inesperada)
