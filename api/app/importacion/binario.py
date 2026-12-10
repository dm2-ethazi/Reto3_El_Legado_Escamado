"""Binario versionado del lote, firmado con HMAC-SHA256.

Formato de la versión 2 (big-endian), pensado para poder leerlo dentro de años
y detectar cualquier manipulación:

| Desplazamiento | Tamaño | Contenido |
| --- | --- | --- |
| 0 | 6 | `ANUBIN` |
| 6 | 1 | versión del formato (2) |
| 7 | 16 | UUID del lote |
| 23 | 4 | número de fichas del lote |
| 27 | 8 | longitud del cuerpo en bytes |
| 35 | n | cuerpo: el XML del lote en UTF-8 |
| 35 + n | 32 | HMAC-SHA256 de la cabecera y el cuerpo |

La versión 2 añade el lote y el recuento a la cabecera firmada: la recuperación
comprueba el lote, el recuento y la firma **antes** de leer el XML, así un
fichero de otro lote o con fichas de menos no llega a deserializarse. La versión
1 sigue leyéndose, pero no se puede recuperar con ella porque no declara esas
dos cosas.

La clave sale de `CLAVE_HMAC`; sin ella la importación no se confirma, porque un
lote sin firma no se puede acreditar.
"""

from __future__ import annotations

import hashlib
import hmac
import struct
from dataclasses import dataclass
from pathlib import Path
from uuid import UUID

from app.core.exceptions import PersistenciaException
from app.importacion.huellas import escribir_atomico, huella_bytes

MAGIC = b"ANUBIN"
VERSION = 2
VERSIONES = (1, 2)
TAMANO_FIRMA = hashlib.sha256().digest_size
_FORMATO_V1 = struct.Struct(">6sBQ")
_FORMATO = struct.Struct(">6sB16sIQ")
TAMANO_MINIMO = _FORMATO_V1.size + TAMANO_FIRMA


class BinarioLoteError(PersistenciaException):
    """El binario del lote está incompleto, alterado o sin clave de firma."""

    mensaje_por_defecto = "El binario del lote no es válido."


@dataclass(frozen=True, slots=True)
class CabeceraLote:
    """Datos firmados de la cabecera: versión, lote y recuento declarados."""

    version: int
    lote: UUID | None
    registros: int | None
    longitud: int


def _clave_bytes(clave: str) -> bytes:
    """Valida que hay clave de firma antes de usarla."""
    if not clave.strip():
        raise BinarioLoteError(
            "Falta CLAVE_HMAC: sin clave de firma no se puede acreditar el lote."
        )
    return clave.encode("utf-8")


def _firma(clave: bytes, cabecera: bytes, cuerpo: bytes) -> bytes:
    """Calcula el HMAC-SHA256 de la cabecera y el cuerpo."""
    return hmac.new(clave, cabecera + cuerpo, hashlib.sha256).digest()


def serializar(documento: str, clave: str, *, lote: UUID, registros: int) -> bytes:
    """Serializa el documento con su cabecera versionada y su firma."""
    clave_bytes = _clave_bytes(clave)
    if registros < 0:
        raise BinarioLoteError("El recuento del lote no puede ser negativo.")
    cuerpo = documento.encode("utf-8")
    cabecera = _FORMATO.pack(MAGIC, VERSION, UUID(str(lote)).bytes, registros, len(cuerpo))
    return cabecera + cuerpo + _firma(clave_bytes, cabecera, cuerpo)


def _verificar_firma(contenido: bytes, clave: str) -> tuple[CabeceraLote, str]:
    """Comprueba la cabecera y la firma, y devuelve la cabecera y el documento."""
    clave_bytes = _clave_bytes(clave)
    if len(contenido) < TAMANO_MINIMO:
        raise BinarioLoteError("El binario del lote está incompleto.")

    magia, version = struct.unpack_from(">6sB", contenido, 0)
    if magia != MAGIC:
        raise BinarioLoteError("El binario del lote no empieza por la firma esperada.")
    if version not in VERSIONES:
        raise BinarioLoteError(
            f"La versión {version} del binario no está soportada (se esperaba {VERSION})."
        )

    if version == 1:
        _, _, longitud = _FORMATO_V1.unpack_from(contenido, 0)
        inicio = _FORMATO_V1.size
        lote: UUID | None = None
        registros: int | None = None
    else:
        _, _, identificador, registros, longitud = _FORMATO.unpack_from(contenido, 0)
        inicio = _FORMATO.size
        lote = UUID(bytes=identificador)

    fin = inicio + longitud
    if len(contenido) != fin + TAMANO_FIRMA:
        raise BinarioLoteError("La longitud declarada no coincide con el tamaño del fichero.")

    cabecera = contenido[:inicio]
    cuerpo = contenido[inicio:fin]
    if not hmac.compare_digest(contenido[fin:], _firma(clave_bytes, cabecera, cuerpo)):
        raise BinarioLoteError("La firma HMAC del binario no coincide: el fichero se alteró.")

    try:
        documento = cuerpo.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise BinarioLoteError("El cuerpo del binario no es texto UTF-8.") from exc
    return CabeceraLote(version, lote, registros, longitud), documento


def leer_cabecera(contenido: bytes, clave: str) -> CabeceraLote:
    """Verifica el binario y devuelve solo su cabecera firmada."""
    cabecera, _ = _verificar_firma(contenido, clave)
    return cabecera


def verificar(contenido: bytes, clave: str) -> str:
    """Comprueba la cabecera y la firma, y devuelve el documento original."""
    _, documento = _verificar_firma(contenido, clave)
    return documento


def verificar_lote(
    contenido: bytes, clave: str, *, lote: UUID, registros: int | None = None
) -> tuple[str, int]:
    """Verifica firma, lote y recuento antes de deserializar el XML.

    Devuelve el documento y el recuento firmado. Un binario de la versión 1 no
    declara el lote ni el recuento, así que no se puede recuperar con él.
    """
    cabecera, documento = _verificar_firma(contenido, clave)
    if cabecera.lote is None or cabecera.registros is None:
        raise BinarioLoteError(
            "La versión 1 del binario no declara el lote ni el recuento: "
            "no se puede recuperar con ella."
        )
    if cabecera.lote != UUID(str(lote)):
        raise BinarioLoteError(f"El binario pertenece al lote {cabecera.lote} y no al lote {lote}.")
    if registros is not None and cabecera.registros != registros:
        raise BinarioLoteError(
            f"El binario declara {cabecera.registros} fichas y se esperaban {registros}."
        )
    return documento, cabecera.registros


def escribir_binario(
    ruta: Path, documento: str, clave: str, *, lote: UUID, registros: int
) -> tuple[bytes, str]:
    """Escribe el binario, lo relee y devuelve su contenido y su huella."""
    contenido = serializar(documento, clave, lote=lote, registros=registros)
    escribir_atomico(ruta, contenido)
    verificar(ruta.read_bytes(), clave)
    return contenido, huella_bytes(contenido)
