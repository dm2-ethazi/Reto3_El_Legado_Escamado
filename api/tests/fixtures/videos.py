"""Bytes mínimos de MP4 y WebM reales para las pruebas de vídeo (R3-25).

No son vídeos con imagen: llevan las cajas y elementos que la API inspecciona
(`ftyp` y `moov/mvhd` en MP4; segmento, `Info`, `TimecodeScale` y `Duration` en
WebM), que es justo lo que decide el MIME y la duración. Así las pruebas no
dependen de archivos binarios del repositorio.
"""

from __future__ import annotations

import struct


def _caja(tipo: bytes, datos: bytes) -> bytes:
    """Caja ISO BMFF con su tamaño en la cabecera."""
    return (8 + len(datos)).to_bytes(4, "big") + tipo + datos


def mp4_minimo(*, duracion_segundos: float = 3.0, escala: int = 1000) -> bytes:
    """MP4 con `ftyp` y un `moov/mvhd` que declara la duración indicada."""
    mvhd = _caja(
        b"mvhd",
        bytes((0, 0, 0, 0))
        + b"\x00" * 8
        + escala.to_bytes(4, "big")
        + int(round(duracion_segundos * escala)).to_bytes(4, "big")
        + b"\x00" * 80,
    )
    ftyp = _caja(b"ftyp", b"isom" + b"\x00\x00\x02\x00" + b"isomiso2")
    return ftyp + _caja(b"moov", mvhd)


def mp4_sin_duracion() -> bytes:
    """MP4 con `ftyp` pero sin `moov`, así que no declara duración."""
    return _caja(b"ftyp", b"isom" + b"\x00\x00\x02\x00" + b"isomiso2")


def _tamano(valor: int) -> bytes:
    """Tamaño EBML de un byte para contenidos cortos."""
    if valor >= 127:
        raise ValueError("El fixture solo codifica tamaños de un byte.")
    return bytes((0x80 | valor,))


def _elemento(identificador: bytes, datos: bytes) -> bytes:
    """Elemento EBML con identificador, tamaño y datos."""
    return identificador + _tamano(len(datos)) + datos


def webm_minimo(*, duracion_segundos: float = 3.0, escala_ns: int = 1_000_000) -> bytes:
    """WebM con la cabecera EBML y un segmento cuyo `Info` declara la duración."""
    info = _elemento(b"\x2a\xd7\xb1", escala_ns.to_bytes(3, "big"))
    info += _elemento(b"\x44\x89", struct.pack(">d", duracion_segundos * 1e9 / escala_ns))
    segmento = _elemento(b"\x18\x53\x80\x67", _elemento(b"\x15\x49\xa9\x66", info))
    return _elemento(b"\x1a\x45\xdf\xa3", b"") + segmento
