"""Binario versionado del lote, firmado con HMAC-SHA256.

Formato (big-endian), pensado para poder leerlo dentro de años y detectar
cualquier manipulación:

| Desplazamiento | Tamaño | Contenido |
| --- | --- | --- |
| 0 | 6 | `ANUBIN` |
| 6 | 1 | versión del formato (1) |
| 7 | 8 | longitud del cuerpo en bytes |
| 15 | n | cuerpo: el XML del lote en UTF-8 |
| 15 + n | 32 | HMAC-SHA256 de la cabecera y el cuerpo |

La clave sale de `CLAVE_HMAC`; sin ella la importación no se confirma, porque un
lote sin firma no se puede acreditar.
"""

from __future__ import annotations

import hashlib
import hmac
import struct
from pathlib import Path

from app.core.exceptions import PersistenciaException
from app.importacion.huellas import escribir_atomico, huella_bytes

MAGIC = b"ANUBIN"
VERSION = 1
TAMANO_FIRMA = hashlib.sha256().digest_size
_FORMATO = struct.Struct(">6sBQ")


class BinarioLoteError(PersistenciaException):
    """El binario del lote está incompleto, alterado o sin clave de firma."""

    mensaje_por_defecto = "El binario del lote no es válido."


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


def serializar(documento: str, clave: str) -> bytes:
    """Serializa el documento con su cabecera versionada y su firma."""
    clave_bytes = _clave_bytes(clave)
    cuerpo = documento.encode("utf-8")
    cabecera = _FORMATO.pack(MAGIC, VERSION, len(cuerpo))
    return cabecera + cuerpo + _firma(clave_bytes, cabecera, cuerpo)


def verificar(contenido: bytes, clave: str) -> str:
    """Comprueba la cabecera y la firma, y devuelve el documento original."""
    clave_bytes = _clave_bytes(clave)
    if len(contenido) < _FORMATO.size + TAMANO_FIRMA:
        raise BinarioLoteError("El binario del lote está incompleto.")

    magia, version, longitud = _FORMATO.unpack_from(contenido, 0)
    if magia != MAGIC:
        raise BinarioLoteError("El binario del lote no empieza por la firma esperada.")
    if version != VERSION:
        raise BinarioLoteError(
            f"La versión {version} del binario no está soportada (se esperaba {VERSION})."
        )

    inicio = _FORMATO.size
    fin = inicio + longitud
    if len(contenido) != fin + TAMANO_FIRMA:
        raise BinarioLoteError("La longitud declarada no coincide con el tamaño del fichero.")

    cabecera = contenido[:inicio]
    cuerpo = contenido[inicio:fin]
    if not hmac.compare_digest(contenido[fin:], _firma(clave_bytes, cabecera, cuerpo)):
        raise BinarioLoteError("La firma HMAC del binario no coincide: el fichero se alteró.")

    try:
        return cuerpo.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise BinarioLoteError("El cuerpo del binario no es texto UTF-8.") from exc


def escribir_binario(ruta: Path, documento: str, clave: str) -> tuple[bytes, str]:
    """Escribe el binario, lo relee y devuelve su contenido y su huella."""
    contenido = serializar(documento, clave)
    escribir_atomico(ruta, contenido)
    verificar(ruta.read_bytes(), clave)
    return contenido, huella_bytes(contenido)
