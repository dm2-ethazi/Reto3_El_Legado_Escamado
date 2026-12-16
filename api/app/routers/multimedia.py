"""Endpoints multipart y de lectura de los medios (R3-17 y R3-25).

El retrato y la galería son operaciones distintas: `POST .../multimedia/perfil`
sustituye el retrato vigente de la ficha y `POST .../multimedia/imagenes` añade
una imagen adicional sin tocar las existentes. R3-25 añade
`POST .../multimedia/videos`, que valida el MIME y la duración reales (60 s como
máximo) y registra el vídeo en la galería de la ficha.

La lectura se resuelve por UUID del medio: `GET /multimedia/{id}` devuelve los
metadatos y `GET /multimedia/{id}/contenido` entrega los bytes con el MIME real
detectado al subirlos. `DELETE /multimedia/{id}` borra la imagen o el vídeo
con ese UUID y retira su archivo.

Todas las subidas esperan un único campo multipart llamado `archivo`; el
`Content-Type` que envíe el cliente se ignora a propósito. La ficha inexistente
se rechaza con 404 antes de escribir en disco o en PostgreSQL.
"""

from __future__ import annotations

from pathlib import PurePosixPath
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, File, Request, Response, UploadFile, status

from app.core.etag import CABECERA_ETAG, leer_if_match
from app.core.urls import url_base
from app.models.multimedia import Imagen
from app.schemas.error import RespuestaError
from app.schemas.multimedia import (
    ImagenEsquema,
    MultimediaEsquema,
    VideoEsquema,
    esquema_de_medio,
)
from app.services.multimedia import ServicioMultimedia

router = APIRouter(tags=["Multimedia"])

_RESPUESTAS_SUBIDA: dict[int | str, dict[str, object]] = {
    400: {
        "model": RespuestaError,
        "description": "El archivo está vacío o la petición no es multipart.",
    },
    404: {"model": RespuestaError, "description": "La ficha del personaje no existe."},
    413: {
        "model": RespuestaError,
        "description": (
            "El archivo supera su límite: 25 MiB en imágenes "
            "(MAXIMO_SUBIDA_BYTES) y 50 MiB en vídeos "
            "(MAXIMO_SUBIDA_VIDEO_BYTES)."
        ),
    },
    415: {
        "model": RespuestaError,
        "description": "El contenido real no es una imagen JPG o PNG, ni un vídeo MP4 o WebM.",
    },
    422: {
        "model": RespuestaError,
        "description": "El vídeo supera la duración máxima de 60 segundos.",
    },
    503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
}

_RESPUESTAS_LECTURA: dict[int | str, dict[str, object]] = {
    404: {"model": RespuestaError, "description": "El medio o la ficha no existen."},
    500: {"model": RespuestaError, "description": "El archivo no está en el almacenamiento."},
    503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
}


def obtener_servicio_multimedia(peticion: Request) -> ServicioMultimedia:
    """Recupera el servicio construido en el arranque (inyección de dependencias)."""
    return peticion.app.state.servicio_multimedia


@router.get(
    "/personajes/{identificador}/multimedia",
    response_model=MultimediaEsquema,
    summary="Consultar los medios de una ficha",
    description=(
        "Devuelve los medios de la ficha: el retrato vigente (`tipo: perfil`, "
        "como mucho uno), las imágenes adicionales de la galería (`tipo: "
        "galeria`) y los vídeos con su duración real. Cada medio trae `url`, la "
        "dirección absoluta para descargarlo y mostrarlo."
    ),
    responses=_RESPUESTAS_LECTURA,
)
async def listar_multimedia(
    identificador: UUID,
    peticion: Request,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> MultimediaEsquema:
    """Lista los medios de la ficha indicada, separando imágenes y vídeos."""
    medios = await servicio.listar(identificador)
    base = url_base(peticion)
    return MultimediaEsquema(
        imagenes=[
            ImagenEsquema.desde_dominio(medio, base=base)
            for medio in medios
            if isinstance(medio, Imagen)
        ],
        videos=[
            VideoEsquema.desde_dominio(medio, base=base)
            for medio in medios
            if not isinstance(medio, Imagen)
        ],
    )


@router.post(
    "/personajes/{identificador}/multimedia/perfil",
    response_model=ImagenEsquema,
    status_code=status.HTTP_201_CREATED,
    summary="Subir o reemplazar el retrato",
    description=(
        "Sube la foto de perfil con `multipart/form-data` en el campo `archivo`. "
        "El tipo MIME se detecta leyendo el archivo: solo JPG y PNG. Si la ficha "
        "ya tenía retrato, la nueva imagen lo sustituye y el anterior se elimina; "
        "nunca hay dos retratos vigentes. Devuelve `Location` con los metadatos "
        "del medio creado."
    ),
    responses=_RESPUESTAS_SUBIDA,
)
async def subir_retrato(
    identificador: UUID,
    respuesta: Response,
    archivo: Annotated[UploadFile, File(description="Imagen JPG o PNG del retrato.")],
    peticion: Request,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> ImagenEsquema:
    """Guarda la imagen como retrato vigente de la ficha."""
    imagen = await servicio.subir_imagen(identificador, await archivo.read(), tipo="perfil")
    respuesta.headers["Location"] = f"/api/v1/multimedia/{imagen.id}"
    respuesta.headers[CABECERA_ETAG] = f'"{imagen.revision}"'
    return ImagenEsquema.desde_dominio(imagen, base=url_base(peticion))


@router.post(
    "/personajes/{identificador}/multimedia/imagenes",
    response_model=ImagenEsquema,
    status_code=status.HTTP_201_CREATED,
    summary="Añadir una imagen a la galería",
    description=(
        "Añade una imagen adicional a la galería de la ficha con "
        "`multipart/form-data` en el campo `archivo`. No modifica el retrato ni "
        "las imágenes anteriores. Mismas validaciones de formato y tamaño que el "
        "perfil y `Location` con los metadatos del medio creado."
    ),
    responses=_RESPUESTAS_SUBIDA,
)
async def subir_imagen_galeria(
    identificador: UUID,
    respuesta: Response,
    archivo: Annotated[UploadFile, File(description="Imagen JPG o PNG de la galería.")],
    peticion: Request,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> ImagenEsquema:
    """Añade la imagen a la galería de la ficha."""
    imagen = await servicio.subir_imagen(identificador, await archivo.read(), tipo="galeria")
    respuesta.headers["Location"] = f"/api/v1/multimedia/{imagen.id}"
    respuesta.headers[CABECERA_ETAG] = f'"{imagen.revision}"'
    return ImagenEsquema.desde_dominio(imagen, base=url_base(peticion))


@router.post(
    "/personajes/{identificador}/multimedia/videos",
    response_model=VideoEsquema,
    status_code=status.HTTP_201_CREATED,
    summary="Añadir un vídeo a la ficha",
    description=(
        "Sube un vídeo de la ficha con `multipart/form-data` en el campo "
        "`archivo`. El tipo se detecta leyendo el archivo (MP4 o WebM) y la "
        "duración de su propia cabecera: más de 60 s devuelve 422 y el archivo "
        "no se publica. Devuelve `Location` con los metadatos del medio creado."
    ),
    responses=_RESPUESTAS_SUBIDA,
)
async def subir_video(
    identificador: UUID,
    respuesta: Response,
    archivo: Annotated[UploadFile, File(description="Vídeo MP4 o WebM de la ficha.")],
    peticion: Request,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> VideoEsquema:
    """Guarda el vídeo en la galería de la ficha."""
    video = await servicio.subir_video(identificador, await archivo.read())
    respuesta.headers["Location"] = f"/api/v1/multimedia/{video.id}"
    respuesta.headers[CABECERA_ETAG] = f'"{video.revision}"'
    return VideoEsquema.desde_dominio(video, base=url_base(peticion))


@router.delete(
    "/personajes/{identificador}/multimedia/perfil",
    status_code=status.HTTP_204_NO_CONTENT,
    response_class=Response,
    summary="Eliminar el retrato vigente de la ficha",
    description=(
        "Elimina el retrato vigente de la ficha indicada. Admite `If-Match` con "
        "la revisión del medio, igual que el borrado por UUID. Si la ficha no "
        "tiene retrato devuelve 404 `MEDIO_NO_ENCONTRADO`."
    ),
    responses={
        204: {"description": "Retrato eliminado."},
        400: {"model": RespuestaError, "description": "If-Match mal formada."},
        404: {
            "model": RespuestaError,
            "description": "La ficha o su retrato no existen.",
        },
        409: {
            "model": RespuestaError,
            "description": "La revisión indicada en If-Match no es la actual.",
        },
        503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
    },
)
async def eliminar_retrato(
    identificador: UUID,
    peticion: Request,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> Response:
    """Borra el retrato vigente de la ficha y confirma con un 204 sin cuerpo."""
    await servicio.eliminar_retrato(identificador, revision_esperada=leer_if_match(peticion))
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get(
    "/multimedia/{identificador}",
    response_model=ImagenEsquema | VideoEsquema,
    summary="Consultar los metadatos de un medio",
    description=(
        "Devuelve el MIME real, el tamaño, la fecha y `url`, la dirección de "
        "descarga. En una imagen añade el tipo (`perfil` o `galeria`) y las "
        "dimensiones; en un vídeo, `tipo: video` y la duración. No expone la "
        "ruta interna del almacenamiento."
    ),
    responses=_RESPUESTAS_LECTURA,
)
async def consultar_medio(
    identificador: UUID,
    peticion: Request,
    respuesta: Response,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> ImagenEsquema | VideoEsquema:
    """Devuelve los metadatos del medio consultado, con su ETag de revisión."""
    medio = await servicio.obtener(identificador)
    respuesta.headers[CABECERA_ETAG] = f'"{medio.revision}"'
    return esquema_de_medio(medio, base=url_base(peticion))


@router.get(
    "/multimedia/{identificador}/contenido",
    response_class=Response,
    summary="Descargar el contenido de un medio",
    description=(
        "Entrega los bytes del archivo con el `Content-Type` que se detectó al "
        "subirlo (image/jpeg, image/png, video/mp4 o video/webm), no con el que "
        "declaró el cliente."
    ),
    responses={
        200: {
            "description": "Contenido binario del medio.",
            "content": {
                "image/jpeg": {},
                "image/png": {},
                "video/mp4": {},
                "video/webm": {},
            },
        },
        **_RESPUESTAS_LECTURA,
    },
)
async def descargar_medio(
    identificador: UUID,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> Response:
    """Devuelve el archivo con su MIME real y un nombre generado."""
    medio, contenido = await servicio.contenido(identificador)
    nombre = f"{medio.id}{PurePosixPath(medio.ruta).suffix}"
    return Response(
        content=contenido,
        media_type=medio.mime,
        headers={
            "Content-Disposition": f'inline; filename="{nombre}"',
            "Cache-Control": "private, max-age=300",
        },
    )


@router.delete(
    "/multimedia/{identificador}",
    status_code=status.HTTP_204_NO_CONTENT,
    response_class=Response,
    summary="Eliminar un medio",
    description=(
        "Elimina una imagen o un vídeo por su UUID de multimedia: borra la fila "
        "y su archivo. Sirve para cualquier medio (retrato, galería o vídeo). "
        "Con `If-Match` se comprueba la revisión del medio y una revisión antigua "
        "devuelve 409 sin borrar nada. Después, sus metadatos y su descarga "
        "devuelven 404."
    ),
    responses={
        204: {"description": "Medio eliminado."},
        400: {"model": RespuestaError, "description": "If-Match mal formada."},
        404: {"model": RespuestaError, "description": "El medio no existe."},
        409: {
            "model": RespuestaError,
            "description": "La revisión indicada en If-Match no es la actual.",
        },
        503: {"model": RespuestaError, "description": "PostgreSQL no está disponible."},
    },
)
async def eliminar_medio(
    identificador: UUID,
    peticion: Request,
    servicio: Annotated[ServicioMultimedia, Depends(obtener_servicio_multimedia)],
) -> Response:
    """Borra la imagen o el vídeo indicado y confirma con un 204 sin cuerpo."""
    await servicio.eliminar(identificador, revision_esperada=leer_if_match(peticion))
    return Response(status_code=status.HTTP_204_NO_CONTENT)
