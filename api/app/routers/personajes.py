"""Endpoints de lectura de fichas de personaje.

El router solo traduce HTTP: valida parámetros con Pydantic/FastAPI, delega en
`ServicioPersonajes` y serializa la respuesta. Las mutaciones y los filtros
avanzados (alias, búsqueda sin tildes) se completan en R3-12; los complementos
XML se publican en R3-20.
"""

from __future__ import annotations

from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, Query, Request

from app.models.casa import NombreCasa
from app.repositories.personajes import MAXIMO_TAMANO_PAGINA, FiltrosPersonajes
from app.schemas.error import RespuestaError
from app.schemas.personaje import PaginaPersonajes, PersonajeDetalle
from app.services.personajes import ServicioPersonajes

router = APIRouter(prefix="/personajes", tags=["Personajes"])


def obtener_servicio_personajes(peticion: Request) -> ServicioPersonajes:
    """Recupera el servicio construido en el arranque (inyección de dependencias)."""
    return peticion.app.state.servicio_personajes


@router.get(
    "",
    response_model=PaginaPersonajes,
    summary="Listar personajes",
    description=(
        "Devuelve una página de fichas ordenada alfabéticamente. Los filtros se "
        "combinan con AND y la paginación se resuelve en PostgreSQL."
    ),
    responses={
        400: {"model": RespuestaError, "description": "Filtros o paginación no válidos."},
        503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
    },
)
async def listar_personajes(
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
    q: Annotated[str | None, Query(description="Coincidencia parcial en el nombre.")] = None,
    casa: Annotated[NombreCasa | None, Query(description="Casa concreta.")] = None,
    rol: Annotated[str | None, Query(description="Rol exacto, sin distinguir mayúsculas.")] = None,
    especie: Annotated[
        str | None, Query(description="Especie exacta, sin distinguir mayúsculas.")
    ] = None,
    page: Annotated[int, Query(ge=1, description="Página solicitada, desde 1.")] = 1,
    size: Annotated[
        int,
        Query(ge=1, le=MAXIMO_TAMANO_PAGINA, description="Resultados por página."),
    ] = 20,
) -> PaginaPersonajes:
    """Lista las fichas que cumplen los filtros indicados."""
    filtros = FiltrosPersonajes(q=q, casa=casa, rol=rol, especie=especie, pagina=page, tamano=size)
    personajes, total = await servicio.listar(filtros)
    return PaginaPersonajes.desde_dominio(personajes, total, page, size)


@router.get(
    "/{identificador}",
    response_model=PersonajeDetalle,
    summary="Consultar la ficha completa",
    description=(
        "Combina la ficha de PostgreSQL con su complemento mágico de BaseX, que "
        "comparte el UUID del personaje. La colección multimedia queda vacía "
        "hasta R3-17."
    ),
    responses={
        404: {"model": RespuestaError, "description": "El personaje no existe."},
        503: {"model": RespuestaError, "description": "Un almacén no está disponible."},
    },
)
async def obtener_personaje(
    identificador: UUID,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> PersonajeDetalle:
    """Devuelve la ficha completa del personaje consultado."""
    personaje, complemento = await servicio.obtener(identificador)
    return PersonajeDetalle.desde_dominio(personaje, complemento)
