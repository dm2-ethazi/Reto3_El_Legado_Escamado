"""Detección real del tipo MIME y de las dimensiones de una imagen.

El cliente declara un `Content-Type` en el multipart, pero no se le cree: el
tipo se deduce de la firma del archivo y las dimensiones de su cabecera. Solo se
admiten JPG y PNG, los mismos formatos que `Imagen` (A-08). Al no depender de
Pillow ni de libmagic, la comprobación es la misma en local, en Docker y en CI.
"""

from __future__ import annotations

from dataclasses import dataclass

from app.core.exceptions import ArchivoInvalidoException

FIRMA_PNG = b"\x89PNG\r\n\x1a\n"
FIRMA_JPEG = b"\xff\xd8\xff"

# Marcadores SOF (inicio de fotograma) que declaran las dimensiones del JPEG.
_MARCADORES_SOF = frozenset(range(0xC0, 0xD0)) - {0xC4, 0xC8, 0xCC}


@dataclass(frozen=True, slots=True)
class InspeccionImagen:
    """Resultado de leer el archivo: MIME real, tamaño y extensión canónica."""

    mime: str
    ancho: int | None
    alto: int | None
    extension: str


def _inspeccionar_png(contenido: bytes) -> InspeccionImagen:
    """Lee el ancho y el alto del bloque IHDR, obligatorio en todo PNG."""
    if len(contenido) < 24 or contenido[12:16] != b"IHDR":
        raise ArchivoInvalidoException("La imagen PNG no declara sus dimensiones (IHDR).")
    ancho = int.from_bytes(contenido[16:20], "big")
    alto = int.from_bytes(contenido[20:24], "big")
    if ancho <= 0 or alto <= 0:
        raise ArchivoInvalidoException("La imagen PNG declara unas dimensiones no válidas.")
    return InspeccionImagen("image/png", ancho, alto, ".png")


def _inspeccionar_jpeg(contenido: bytes) -> InspeccionImagen:
    """Recorre los segmentos del JPEG hasta el SOF que trae las dimensiones.

    Un JPEG válido sin SOF legible sigue siendo una imagen: se acepta con las
    dimensiones a `None`, que es un valor admitido por el dominio.
    """
    posicion = 2
    total = len(contenido)
    while posicion + 4 <= total:
        if contenido[posicion] != 0xFF:
            posicion += 1
            continue
        marcador = contenido[posicion + 1]
        if marcador in (0xD8, 0xD9) or 0xD0 <= marcador <= 0xD7:
            posicion += 2
            continue
        longitud = int.from_bytes(contenido[posicion + 2 : posicion + 4], "big")
        if longitud < 2:
            break
        if marcador in _MARCADORES_SOF and posicion + 9 <= total:
            alto = int.from_bytes(contenido[posicion + 5 : posicion + 7], "big")
            ancho = int.from_bytes(contenido[posicion + 7 : posicion + 9], "big")
            if ancho > 0 and alto > 0:
                return InspeccionImagen("image/jpeg", ancho, alto, ".jpg")
            break
        posicion += 2 + longitud
    return InspeccionImagen("image/jpeg", None, None, ".jpg")


def inspeccionar_imagen(contenido: bytes) -> InspeccionImagen:
    """Devuelve el MIME y las dimensiones reales o lanza `ArchivoInvalidoException`.

    El mensaje nombra los dos formatos admitidos para que el cliente sepa qué
    corregir; el error viaja como 415 (`ARCHIVO_INVALIDO`).
    """
    if contenido.startswith(FIRMA_PNG):
        return _inspeccionar_png(contenido)
    if contenido.startswith(FIRMA_JPEG):
        return _inspeccionar_jpeg(contenido)
    raise ArchivoInvalidoException(
        "El archivo no es una imagen real: solo se admiten JPG (image/jpeg) y PNG (image/png)."
    )
