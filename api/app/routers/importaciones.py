"""Endpoint para lanzar una importación paginada de PotterDB."""

from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, Query, Request, status

from app.importacion.potterdb import TAMANO_PAGINA
from app.schemas.error import RespuestaError
from app.schemas.importacion import LoteEsquema
from app.services.importacion import ServicioImportacion

router = APIRouter(tags=["Importación y exportación"])


def obtener_servicio_importacion(peticion: Request) -> ServicioImportacion:
    """Recupera el servicio de importación construido en el arranque."""
    return peticion.app.state.servicio_importacion


@router.post(
    "/importaciones",
    response_model=LoteEsquema,
    status_code=status.HTTP_201_CREATED,
    summary="Importar el catálogo de PotterDB",
    description=(
        "Lanza un lote sincrónico: descarga paginada, normalización, CSV técnico, "
        "XML validado en BaseX, binario MessagePack firmado con HMAC y upsert en "
        "PostgreSQL. Solo se permite un lote activo a la vez; si ya hay uno en "
        "curso devuelve 409. `CLAVE_HMAC` es obligatoria."
    ),
    responses={
        409: {"model": RespuestaError, "description": "Ya hay un lote de importación activo."},
        422: {"model": RespuestaError, "description": "Parámetros de paginación no válidos."},
        500: {"model": RespuestaError, "description": "Falta CLAVE_HMAC o fallo interno."},
        502: {
            "model": RespuestaError,
            "description": "PotterDB no está disponible o devuelve un error.",
        },
        503: {
            "model": RespuestaError,
            "description": "PostgreSQL o BaseX no están disponibles.",
        },
    },
)
async def importar_potterdb(
    servicio: Annotated[ServicioImportacion, Depends(obtener_servicio_importacion)],
    maximo_paginas: Annotated[
        int | None,
        Query(ge=1, description="Detiene la descarga tras N páginas (útil para pruebas)."),
    ] = None,
    tamano_pagina: Annotated[
        int,
        Query(
            ge=1,
            le=TAMANO_PAGINA,
            description=f"Registros por página, entre 1 y {TAMANO_PAGINA}.",
        ),
    ] = TAMANO_PAGINA,
) -> LoteEsquema:
    """Ejecuta la importación completa y devuelve el resumen del lote."""
    resultado = await servicio.importar(
        maximo_paginas=maximo_paginas,
        tamano_pagina=tamano_pagina,
    )
    return LoteEsquema.desde_dominio(resultado.lote)
