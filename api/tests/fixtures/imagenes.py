"""Bytes mínimos de PNG y JPEG reales para las pruebas de subida.

No son imágenes completas con píxeles: llevan la firma y la cabecera que la API
inspecciona (IHDR en PNG y SOF0 en JPEG), que es justo lo que decide el MIME y
las dimensiones. Así las pruebas no dependen de archivos binarios del repo.
"""

from __future__ import annotations


def png_minimo(ancho: int = 3, alto: int = 2) -> bytes:
    """PNG con firma e IHDR de las dimensiones indicadas."""
    ihdr = (
        b"IHDR"
        + ancho.to_bytes(4, "big")
        + alto.to_bytes(4, "big")
        + bytes((8, 2, 0, 0, 0))
        + b"\x00\x00\x00\x00"
    )
    return b"\x89PNG\r\n\x1a\n" + (13).to_bytes(4, "big") + ihdr


def jpeg_minimo(ancho: int = 4, alto: int = 5) -> bytes:
    """JPEG con SOI, un SOF0 con las dimensiones y EOI."""
    sof = (
        b"\xff\xc0"
        + (17).to_bytes(2, "big")
        + bytes((8,))
        + alto.to_bytes(2, "big")
        + ancho.to_bytes(2, "big")
        + bytes((3,))
        + b"\x01\x11\x00\x02\x11\x00\x03\x11\x00"
    )
    return b"\xff\xd8" + sof + b"\xff\xd9"
