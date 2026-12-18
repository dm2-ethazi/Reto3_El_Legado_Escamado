"""Detección real del tipo MIME y de la duración de un vídeo (R3-25).

Igual que con las imágenes, el `Content-Type` del multipart no se cree: el
formato se deduce de la firma del archivo y la duración se lee de su propia
cabecera, sin depender de ffmpeg ni de librerías nativas.

- **MP4** (ISO BMFF): cajas de nivel superior hasta `moov` y, dentro, `mvhd`, que
  declara `timescale` y `duration`. La duración es `duration / timescale`.
- **WebM** (Matroska sobre EBML): segmento, bloque `Info` y sus campos
  `TimecodeScale` y `Duration`, en unidades de `TimecodeScale` nanosegundos.

Un vídeo cuya duración no se puede leer se rechaza con 415: no se puede
comprobar el límite de 60 s ni guardar el metadato. Un vídeo de más de 60 s
lanza `VideoDuracionException` (422) antes de escribir en el almacén.
"""

from __future__ import annotations

import struct
from collections.abc import Iterator
from dataclasses import dataclass

from app.core.exceptions import ArchivoInvalidoException, VideoDuracionException
from app.models.multimedia import DURACION_MAXIMA_SEGUNDOS

FIRMA_EBML = b"\x1a\x45\xdf\xa3"
_CABECERA_FTYP = slice(4, 8)

_ID_SEGMENTO = 0x18538067
_ID_INFO = 0x1549A966
_ID_ESCALA_TIEMPO = 0x2AD7B1
_ID_DURACION = 0x4489
_ESCALA_POR_DEFECTO = 1_000_000  # nanosegundos por unidad si no hay TimecodeScale


@dataclass(frozen=True, slots=True)
class InspeccionVideo:
    """Resultado de leer el archivo: MIME real, duración y extensión canónica."""

    mime: str
    duracion_segundos: float
    extension: str


def _cajas(contenido: bytes, inicio: int, fin: int) -> Iterator[tuple[bytes, int, int]]:
    """Recorre las cajas ISO BMFF: devuelve tipo, inicio y fin de sus datos."""
    posicion = inicio
    while posicion + 8 <= fin:
        tamano = int.from_bytes(contenido[posicion : posicion + 4], "big")
        tipo = contenido[posicion + 4 : posicion + 8]
        cabecera = 8
        if tamano == 1:
            if posicion + 16 > fin:
                return
            tamano = int.from_bytes(contenido[posicion + 8 : posicion + 16], "big")
            cabecera = 16
        elif tamano == 0:
            tamano = fin - posicion
        if tamano < cabecera or posicion + tamano > fin:
            return
        yield tipo, posicion + cabecera, posicion + tamano
        posicion += tamano


def _duracion_mvhd(contenido: bytes, inicio: int, fin: int) -> float | None:
    """Lee `timescale` y `duration` del bloque `mvhd`."""
    if fin - inicio < 20:
        return None
    if contenido[inicio] == 0:
        escala = int.from_bytes(contenido[inicio + 12 : inicio + 16], "big")
        duracion = int.from_bytes(contenido[inicio + 16 : inicio + 20], "big")
    else:
        if fin - inicio < 32:
            return None
        escala = int.from_bytes(contenido[inicio + 20 : inicio + 24], "big")
        duracion = int.from_bytes(contenido[inicio + 24 : inicio + 32], "big")
    if escala <= 0 or duracion <= 0:
        return None
    return duracion / escala


def _duracion_mp4(contenido: bytes) -> float | None:
    """Busca el `mvhd` dentro de `moov` y devuelve la duración en segundos."""
    for tipo, inicio, fin in _cajas(contenido, 0, len(contenido)):
        if tipo != b"moov":
            continue
        for hijo, inicio_hijo, fin_hijo in _cajas(contenido, inicio, fin):
            if hijo == b"mvhd":
                return _duracion_mvhd(contenido, inicio_hijo, fin_hijo)
    return None


def _longitud_identificador(primero: int) -> int:
    """Devuelve cuántos bytes ocupa un identificador EBML."""
    return 1 + (8 - primero.bit_length())


def _leer_identificador(contenido: bytes, posicion: int, fin: int) -> tuple[int, int] | None:
    """Lee un identificador EBML y devuelve su valor y la posición siguiente."""
    if posicion >= fin or contenido[posicion] == 0:
        return None
    longitud = _longitud_identificador(contenido[posicion])
    if longitud > 4 or posicion + longitud > fin:
        return None
    return int.from_bytes(contenido[posicion : posicion + longitud], "big"), posicion + longitud


def _leer_tamano(contenido: bytes, posicion: int, fin: int) -> tuple[int | None, int] | None:
    """Lee el tamaño EBML; `None` significa «hasta el final del padre»."""
    if posicion >= fin or contenido[posicion] == 0:
        return None
    primero = contenido[posicion]
    longitud = 9 - primero.bit_length()
    if posicion + longitud > fin:
        return None
    valor = primero & ((1 << (8 - longitud)) - 1)
    for byte in contenido[posicion + 1 : posicion + longitud]:
        valor = (valor << 8) | byte
    conocido = valor < (1 << (7 * longitud)) - 1
    return (valor if conocido else None), posicion + longitud


def _elementos(contenido: bytes, inicio: int, fin: int) -> Iterator[tuple[int, int, int]]:
    """Recorre los elementos EBML de un nivel: identificador, datos y fin."""
    posicion = inicio
    while posicion < fin:
        leido = _leer_identificador(contenido, posicion, fin)
        if leido is None:
            return
        identificador, posicion = leido
        tamano = _leer_tamano(contenido, posicion, fin)
        if tamano is None:
            return
        valor, posicion_datos = tamano
        fin_datos = fin if valor is None else min(posicion_datos + valor, fin)
        yield identificador, posicion_datos, fin_datos
        posicion = fin_datos


def _duracion_webm(contenido: bytes) -> float | None:
    """Lee `TimecodeScale` y `Duration` del bloque `Info` del segmento."""
    escala = _ESCALA_POR_DEFECTO
    duracion: float | None = None
    for identificador, inicio, fin in _elementos(contenido, 0, len(contenido)):
        if identificador != _ID_SEGMENTO:
            continue
        for hijo, inicio_info, fin_info in _elementos(contenido, inicio, fin):
            if hijo != _ID_INFO:
                continue
            for campo, inicio_campo, fin_campo in _elementos(contenido, inicio_info, fin_info):
                datos = contenido[inicio_campo:fin_campo]
                if campo == _ID_ESCALA_TIEMPO and datos:
                    escala = int.from_bytes(datos, "big") or escala
                elif campo == _ID_DURACION:
                    if len(datos) == 4:
                        duracion = struct.unpack(">f", datos)[0]
                    elif len(datos) == 8:
                        duracion = struct.unpack(">d", datos)[0]
    if duracion is None or duracion <= 0:
        return None
    return duracion * escala / 1_000_000_000


def inspeccionar_video(contenido: bytes) -> InspeccionVideo:
    """Devuelve el MIME y la duración reales o lanza la excepción del contrato.

    Un formato desconocido o un vídeo sin duración legible → `ArchivoInvalido`
    (415). Una duración mayor de 60 s → `VideoDuracionException` (422).
    """
    if contenido[_CABECERA_FTYP] == b"ftyp":
        mime, extension, duracion = "video/mp4", ".mp4", _duracion_mp4(contenido)
    elif contenido.startswith(FIRMA_EBML):
        mime, extension, duracion = "video/webm", ".webm", _duracion_webm(contenido)
    else:
        raise ArchivoInvalidoException(
            "El archivo no es un vídeo real: solo se admiten MP4 (video/mp4) y WebM (video/webm)."
        )

    if duracion is None:
        raise ArchivoInvalidoException(
            "El vídeo no declara su duración; no se puede comprobar el límite de "
            f"{DURACION_MAXIMA_SEGUNDOS:.0f} s."
        )
    if duracion > DURACION_MAXIMA_SEGUNDOS:
        raise VideoDuracionException(
            f"El vídeo dura {duracion:.1f} s y el máximo son {DURACION_MAXIMA_SEGUNDOS:.0f} s."
        )
    return InspeccionVideo(mime=mime, duracion_segundos=round(duracion, 3), extension=extension)
