"""Endpoint para descargar el CSV simplificado de las fichas actuales."""

from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, Request, Response

from app.schemas.error import RespuestaError
from app.services.personajes import ServicioPersonajes

router = APIRouter(tags=["Importación y exportación"])


def obtener_servicio_personajes(peticion: Request) -> ServicioPersonajes:
    """Recupera el servicio de personajes construido en el arranque."""
    return peticion.app.state.servicio_personajes


@router.get(
    "/exportaciones/csv",
    response_class=Response,
    summary="Descargar el CSV simplificado",
    description=(
        "Genera bajo demanda el CSV UTF-8 de cinco columnas (`id`, `nombre`, "
        "`casa`, `rol` y `descripcion`) a partir de los datos actuales de "
        "PostgreSQL, incluidos los cambios locales. No guarda una copia "
        "permanente."
    ),
    responses={
        200: {
            "description": "Fichero CSV UTF-8.",
            "content": {"text/csv": {}},
        },
        503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
    },
)
async def exportar_csv(
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> Response:
    """Devuelve el CSV simplificado de todas las fichas."""
    contenido = await servicio.exportar_csv()
    return Response(
        content=contenido,
        media_type="text/csv; charset=utf-8",
        headers={"Content-Disposition": 'attachment; filename="personajes.csv"'},
    )
