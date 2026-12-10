"""Endpoints de fichas de personaje.

R3-12 publica el CRUD completo, el bloqueo optimista con `If-Match` y `ETag`, el
filtro por alias y la búsqueda sin tildes; R3-17 añade las imágenes al detalle
de la ficha. El router solo traduce HTTP: valida parámetros con
Pydantic/FastAPI, delega en `ServicioPersonajes` y serializa la respuesta. Los
complementos XML se publican en R3-20.
"""

from __future__ import annotations

from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Body, Depends, Query, Request, Response, status

from app.core.exceptions import DatosInvalidosException
from app.core.urls import url_base
from app.models.casa import NombreCasa
from app.models.personaje import Personaje
from app.repositories.personajes import MAXIMO_TAMANO_PAGINA, FiltrosPersonajes
from app.schemas.error import RespuestaError
from app.schemas.personaje import (
    PaginaPersonajes,
    PersonajeActualizacion,
    PersonajeAlta,
    PersonajeDetalle,
    PersonajeParche,
)
from app.schemas.ubicacion import UbicacionEsquema
from app.services.personajes import ServicioPersonajes

router = APIRouter(prefix="/personajes", tags=["Personajes"])

CABECERA_ETAG = "ETag"

_RESPUESTAS_ESCRITURA: dict[int | str, dict[str, object]] = {
    400: {"model": RespuestaError, "description": "Datos no válidos o If-Match mal formada."},
    404: {"model": RespuestaError, "description": "El personaje no existe."},
    409: {"model": RespuestaError, "description": "Slug duplicado o versión desactualizada."},
    422: {"model": RespuestaError, "description": "Cuerpo o parámetros no válidos."},
    503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
}


def obtener_servicio_personajes(peticion: Request) -> ServicioPersonajes:
    """Recupera el servicio construido en el arranque (inyección de dependencias)."""
    return peticion.app.state.servicio_personajes


def _version_de_if_match(peticion: Request) -> int | None:
    """Lee la versión esperada de `If-Match`; `*` o su ausencia no restringen."""
    valor = peticion.headers.get("If-Match")
    if valor is None:
        return None
    limpio = valor.strip()
    if limpio in {"", "*"}:
        return None
    if limpio.upper().startswith("W/"):
        limpio = limpio[2:].strip()
    limpio = limpio.strip('"')
    try:
        version = int(limpio)
    except ValueError as exc:
        raise DatosInvalidosException(
            "La cabecera If-Match debe contener la versión del personaje, por ejemplo "
            'If-Match: "3".'
        ) from exc
    if version < 1:
        raise DatosInvalidosException("La versión indicada en If-Match debe ser positiva.")
    return version


async def _detalle(
    servicio: ServicioPersonajes, personaje: Personaje, peticion: Request
) -> tuple[PersonajeDetalle, int]:
    """Devuelve la ficha combinada con su complemento y la versión vigente."""
    if personaje.id is None:
        raise DatosInvalidosException("La ficha no tiene identificador interno.")
    actual, complemento = await servicio.obtener(personaje.id)
    imagenes = await servicio.imagenes(personaje.id)
    videos = await servicio.videos(personaje.id)
    return (
        PersonajeDetalle.desde_dominio(
            actual, complemento, imagenes, videos, base=url_base(peticion)
        ),
        actual.version,
    )


@router.get(
    "",
    response_model=PaginaPersonajes,
    summary="Listar personajes",
    description=(
        "Devuelve una página de fichas ordenada alfabéticamente. Los filtros se "
        "combinan con AND y la paginación se resuelve en PostgreSQL. `nombre` y "
        "`alias` buscan coincidencia parcial sin distinguir tildes ni mayúsculas. "
        "`imagen_url` trae el retrato subido (`perfil`) y, si la ficha no tiene, "
        "la imagen del catálogo."
    ),
    responses={
        400: {"model": RespuestaError, "description": "Filtros o paginación no válidos."},
        503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
    },
)
async def listar_personajes(
    peticion: Request,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
    nombre: Annotated[str | None, Query(description="Coincidencia parcial en el nombre.")] = None,
    casa: Annotated[NombreCasa | None, Query(description="Casa concreta.")] = None,
    rol: Annotated[str | None, Query(description="Rol exacto, sin distinguir mayúsculas.")] = None,
    especie: Annotated[
        str | None, Query(description="Especie exacta, sin distinguir mayúsculas.")
    ] = None,
    alias: Annotated[str | None, Query(description="Coincidencia parcial en los alias.")] = None,
    page: Annotated[int, Query(ge=1, description="Página solicitada, desde 1.")] = 1,
    size: Annotated[
        int,
        Query(ge=1, le=MAXIMO_TAMANO_PAGINA, description="Resultados por página."),
    ] = 20,
) -> PaginaPersonajes:
    """Lista las fichas que cumplen los filtros indicados."""
    filtros = FiltrosPersonajes(
        nombre=nombre, casa=casa, rol=rol, especie=especie, alias=alias, pagina=page, tamano=size
    )
    personajes, total = await servicio.listar(filtros)
    retratos = await servicio.retratos(
        [personaje.id for personaje in personajes if personaje.id is not None]
    )
    return PaginaPersonajes.desde_dominio(
        personajes, total, page, size, base=url_base(peticion), retratos=retratos
    )


@router.get(
    "/{identificador}",
    response_model=PersonajeDetalle,
    summary="Consultar la ficha completa",
    description=(
        "Combina la ficha de PostgreSQL con su complemento mágico de BaseX, que "
        "comparte el UUID del personaje. `multimedia` trae el retrato vigente "
        "(`tipo: perfil`), la galería (`tipo: galeria`) y los vídeos con su "
        "duración, cada medio con `url` para mostrarlo. La cabecera `ETag` "
        "devuelve la versión que se puede enviar en `If-Match`."
    ),
    responses={
        404: {"model": RespuestaError, "description": "El personaje no existe."},
        503: {"model": RespuestaError, "description": "Un almacén no está disponible."},
    },
)
async def obtener_personaje(
    identificador: UUID,
    respuesta: Response,
    peticion: Request,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> PersonajeDetalle:
    """Devuelve la ficha completa del personaje consultado."""
    personaje, complemento = await servicio.obtener(identificador)
    imagenes = await servicio.imagenes(identificador)
    videos = await servicio.videos(identificador)
    respuesta.headers[CABECERA_ETAG] = f'"{personaje.version}"'
    return PersonajeDetalle.desde_dominio(
        personaje, complemento, imagenes, videos, base=url_base(peticion)
    )


@router.post(
    "",
    response_model=PersonajeDetalle,
    status_code=status.HTTP_201_CREATED,
    summary="Crear una ficha",
    description=(
        "Crea la ficha con el nombre obligatorio y el resto de campos opcionales; el "
        "slug se genera del nombre cuando no se envía. Devuelve `Location` con la "
        "ruta de la ficha creada y `ETag` con su versión."
    ),
    responses=_RESPUESTAS_ESCRITURA,
)
async def crear_personaje(
    datos: PersonajeAlta,
    respuesta: Response,
    peticion: Request,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> PersonajeDetalle:
    """Crea una ficha nueva y devuelve su representación completa."""
    creado = await servicio.crear(datos)
    detalle, version = await _detalle(servicio, creado, peticion)
    respuesta.headers["Location"] = f"/api/v1/personajes/{detalle.id}"
    respuesta.headers[CABECERA_ETAG] = f'"{version}"'
    return detalle


@router.put(
    "/{identificador}",
    response_model=PersonajeDetalle,
    summary="Reemplazar una ficha",
    description=(
        "Reemplaza la ficha completa: los campos ausentes quedan vacíos y el slug se "
        "regenera si no se envía. Si se envía `If-Match` con la versión, una ficha "
        "modificada desde entonces devuelve 409."
    ),
    responses=_RESPUESTAS_ESCRITURA,
)
async def reemplazar_personaje(
    identificador: UUID,
    datos: PersonajeActualizacion,
    peticion: Request,
    respuesta: Response,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> PersonajeDetalle:
    """Sustituye la ficha y devuelve la representación resultante."""
    version_esperada = _version_de_if_match(peticion)
    personaje = await servicio.reemplazar(identificador, datos, version_esperada=version_esperada)
    detalle, version = await _detalle(servicio, personaje, peticion)
    respuesta.headers[CABECERA_ETAG] = f'"{version}"'
    return detalle


@router.patch(
    "/{identificador}",
    response_model=PersonajeDetalle,
    summary="Modificar campos concretos",
    description=(
        "Cambia solo los campos presentes en el cuerpo: un `null` explícito borra el "
        "valor y un campo omitido se conserva. Admite `If-Match` como `PUT`."
    ),
    responses=_RESPUESTAS_ESCRITURA,
)
async def parchear_personaje(
    identificador: UUID,
    datos: PersonajeParche,
    peticion: Request,
    respuesta: Response,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> PersonajeDetalle:
    """Aplica los cambios enviados y devuelve la ficha actualizada."""
    version_esperada = _version_de_if_match(peticion)
    personaje = await servicio.parchear(identificador, datos, version_esperada=version_esperada)
    detalle, version = await _detalle(servicio, personaje, peticion)
    respuesta.headers[CABECERA_ETAG] = f'"{version}"'
    return detalle


@router.put(
    "/{identificador}/ubicacion",
    response_model=PersonajeDetalle,
    summary="Guardar o borrar la ubicación GPS",
    description=(
        "Reemplaza la ubicación completa de la ficha. Un cuerpo `null` elimina las "
        "coordenadas. Admite `If-Match` como el resto de escrituras."
    ),
    responses=_RESPUESTAS_ESCRITURA,
)
async def guardar_ubicacion(
    identificador: UUID,
    ubicacion: Annotated[
        UbicacionEsquema | None,
        Body(description="Ubicación completa o `null` para eliminarla."),
    ],
    peticion: Request,
    respuesta: Response,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> PersonajeDetalle:
    """Guarda o elimina el GPS y devuelve la ficha resultante."""
    version_esperada = _version_de_if_match(peticion)
    personaje = await servicio.guardar_ubicacion(
        identificador, ubicacion, version_esperada=version_esperada
    )
    detalle, version = await _detalle(servicio, personaje, peticion)
    respuesta.headers[CABECERA_ETAG] = f'"{version}"'
    return detalle


@router.delete(
    "/{identificador}",
    status_code=status.HTTP_204_NO_CONTENT,
    response_class=Response,
    summary="Dar de baja una ficha",
    description=(
        "Borra la ficha y, en cascada, sus nacionalidades y alias. El complemento XML "
        "de BaseX se elimina en R3-20."
    ),
    responses=_RESPUESTAS_ESCRITURA,
)
async def eliminar_personaje(
    identificador: UUID,
    servicio: Annotated[ServicioPersonajes, Depends(obtener_servicio_personajes)],
) -> Response:
    """Elimina la ficha y confirma con un 204 sin cuerpo."""
    await servicio.eliminar(identificador)
    return Response(status_code=status.HTTP_204_NO_CONTENT)
