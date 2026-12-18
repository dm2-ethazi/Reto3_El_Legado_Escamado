"""Esquemas Pydantic de los metadatos multimedia.

`ImagenEsquema` es la respuesta de las subidas y de la lectura por UUID de las
imágenes; desde R3-25 `VideoEsquema` publica lo propio de un vídeo (duración y
`url`) y completa `MultimediaEsquema`. Ninguno expone la ruta interna del
almacenamiento.
"""

from __future__ import annotations

from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, Field

from app.models.multimedia import Imagen, Medio, Video

RUTA_CONTENIDO = "/api/v1/multimedia/{identificador}/contenido"


def url_contenido(medio_id: UUID, base: str = "") -> str:
    """URL de descarga del medio, absoluta si se indica la base pública."""
    ruta = RUTA_CONTENIDO.format(identificador=medio_id)
    return f"{base.rstrip('/')}{ruta}" if base else ruta


class MedioEsquema(BaseModel):
    """Metadatos comunes de un archivo multimedia."""

    id: UUID = Field(description="Identificador del archivo.")
    mime: str = Field(description="Tipo MIME real detectado por el servidor.")
    bytes: int = Field(description="Tamaño del archivo en bytes.")
    fecha: datetime = Field(description="Instante de alta del archivo.")
    revision: int = Field(default=1, description="Revisión del medio para If-Match.")


class ImagenEsquema(MedioEsquema):
    """Imagen de perfil o de galería."""

    tipo: Literal["perfil", "galeria"] = Field(description="Uso de la imagen.")
    ancho: int | None = Field(default=None, description="Ancho en píxeles.")
    alto: int | None = Field(default=None, description="Alto en píxeles.")
    url: str = Field(
        description=(
            "URL para descargar y mostrar la imagen. Es absoluta cuando la "
            "respuesta sale por HTTP; los clientes la usan tal cual."
        )
    )

    @classmethod
    def desde_dominio(cls, imagen: Imagen, *, base: str = "") -> ImagenEsquema:
        """Convierte la entidad de dominio en su representación HTTP."""
        if imagen.id is None:
            raise ValueError("La imagen debe tener identificador para serializarse.")
        return cls(
            id=imagen.id,
            mime=imagen.mime,
            bytes=imagen.bytes,
            fecha=imagen.fecha,
            revision=imagen.revision,
            tipo=imagen.tipo,
            ancho=imagen.ancho,
            alto=imagen.alto,
            url=url_contenido(imagen.id, base),
        )


class VideoEsquema(MedioEsquema):
    """Vídeo de la ficha, con su duración real y su URL de descarga."""

    tipo: Literal["video"] = Field(
        default="video", description="Tipo del medio; distingue el vídeo de las imágenes."
    )
    duracion_segundos: float = Field(description="Duración real en segundos.")
    url: str = Field(
        description=(
            "URL para descargar y reproducir el vídeo. Es absoluta cuando la "
            "respuesta sale por HTTP; los clientes la usan tal cual."
        )
    )

    @classmethod
    def desde_dominio(cls, video: Video, *, base: str = "") -> VideoEsquema:
        """Convierte la entidad de dominio en su representación HTTP."""
        if video.id is None:
            raise ValueError("El vídeo debe tener identificador para serializarse.")
        return cls(
            id=video.id,
            mime=video.mime,
            bytes=video.bytes,
            fecha=video.fecha,
            revision=video.revision,
            duracion_segundos=video.duracion_segundos,
            url=url_contenido(video.id, base),
        )


def esquema_de_medio(medio: Medio, *, base: str = "") -> ImagenEsquema | VideoEsquema:
    """Devuelve el esquema que corresponde al tipo real del medio."""
    if isinstance(medio, Video):
        return VideoEsquema.desde_dominio(medio, base=base)
    return ImagenEsquema.desde_dominio(medio, base=base)


class MultimediaEsquema(BaseModel):
    """Colección multimedia de la ficha completa."""

    imagenes: list[ImagenEsquema] = Field(default_factory=list)
    videos: list[VideoEsquema] = Field(default_factory=list)
