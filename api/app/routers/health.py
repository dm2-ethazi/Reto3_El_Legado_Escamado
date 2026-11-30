"""Endpoint de estado de los servicios."""

from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, Request, Response, status

from app.schemas.health import RespuestaSalud
from app.services.health import ServicioSalud

router = APIRouter(tags=["Salud"])


def obtener_servicio_salud(peticion: Request) -> ServicioSalud:
    """Recupera el servicio de salud construido en el arranque (inyección de dependencias)."""
    return peticion.app.state.servicio_salud


@router.get(
    "/health",
    response_model=RespuestaSalud,
    summary="Estado de los servicios",
    description=(
        "Comprueba realmente la conexión con PostgreSQL y BaseX. "
        "Devuelve 200 si todos responden y 503 si alguno no está disponible."
    ),
    responses={
        200: {"description": "Todos los servicios están disponibles."},
        503: {
            "model": RespuestaSalud,
            "description": "Al menos un servicio no responde; el cuerpo detalla cuál.",
        },
    },
)
async def consultar_salud(
    respuesta: Response,
    servicio: Annotated[ServicioSalud, Depends(obtener_servicio_salud)],
) -> RespuestaSalud:
    """Devuelve el estado agregado de la API y sus almacenes."""
    resultado = await servicio.comprobar()
    if resultado.estado != "disponible":
        respuesta.status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    return resultado
