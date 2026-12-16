"""Binario versionado del lote en MessagePack, firmado con HMAC-SHA256.

Formato de la versión 3 (big-endian):

| Desplazamiento | Tamaño | Contenido |
| --- | --- | --- |
| 0 | 6 | `ANUBIN` |
| 6 | 1 | versión del formato (`3`) |
| 7 | 16 | UUID del lote |
| 23 | 8 | secuencia monotónica del lote |
| 31 | 4 | recuento de fichas del lote |
| 35 | 8 | longitud del cuerpo en bytes |
| 43 | n | cuerpo: mapa MessagePack con versión, lote, secuencia, fecha y objetos |
| 43 + n | 32 | HMAC-SHA256 de la cabecera y el cuerpo |

La cabecera firmada permite comprobar el lote, la secuencia y el recuento antes
de deserializar el MessagePack. La clave sale de `CLAVE_HMAC`; sin ella la
importación no se confirma.
"""

from __future__ import annotations

import hashlib
import hmac
import struct
from collections.abc import Sequence
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path
from typing import Any
from uuid import UUID

from app.core.exceptions import PersistenciaException
from app.importacion.huellas import escribir_atomico, huella_bytes
from app.importacion.msgpack_lote import MsgPackError, desempaquetar, empaquetar
from app.models.sincronizacion import Lote, PersonajeImportado

MAGIC = b"ANUBIN"
VERSION = 3
TAMANO_FIRMA = hashlib.sha256().digest_size
_FORMATO = struct.Struct(">6sB16sQIQ")
TAMANO_MINIMO = _FORMATO.size + TAMANO_FIRMA


class BinarioLoteError(PersistenciaException):
    """El binario del lote está incompleto, alterado o sin clave de firma."""

    mensaje_por_defecto = "El binario del lote no es válido."


@dataclass(frozen=True, slots=True)
class CabeceraLote:
    """Datos firmados de la cabecera: versión, lote, secuencia y recuento."""

    version: int
    lote: UUID
    secuencia: int
    registros: int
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


def serializar(personajes: Sequence[PersonajeImportado], clave: str, *, lote: Lote) -> bytes:
    """Serializa la instantánea MessagePack del lote con su cabecera y firma."""
    clave_bytes = _clave_bytes(clave)
    if lote.secuencia is None:
        raise BinarioLoteError("El lote no tiene secuencia: no se puede firmar el binario.")
    cuerpo_mapa: dict[str, Any] = {
        "version": VERSION,
        "lote_id": str(lote.id),
        "secuencia": lote.secuencia,
        "fecha": datetime.now(UTC).isoformat(),
        "recuento": len(personajes),
        "personajes": [personaje.a_dict() for personaje in personajes],
    }
    cuerpo = empaquetar(cuerpo_mapa)
    cabecera = _FORMATO.pack(
        MAGIC, VERSION, lote.id.bytes, lote.secuencia, len(personajes), len(cuerpo)
    )
    return cabecera + cuerpo + _firma(clave_bytes, cabecera, cuerpo)


def _verificar_firma(contenido: bytes, clave: str) -> tuple[CabeceraLote, dict[str, Any]]:
    """Comprueba la cabecera y la firma y devuelve la cabecera y el mapa firmado."""
    clave_bytes = _clave_bytes(clave)
    if len(contenido) < TAMANO_MINIMO:
        raise BinarioLoteError("El binario del lote está incompleto.")

    magia, version = struct.unpack_from(">6sB", contenido, 0)
    if magia != MAGIC:
        raise BinarioLoteError("El binario del lote no empieza por la firma esperada.")
    if version != VERSION:
        raise BinarioLoteError(
            f"La versión {version} del binario no está soportada (se esperaba {VERSION})."
        )

    _, _, identificador, secuencia, registros, longitud = _FORMATO.unpack_from(contenido, 0)
    inicio = _FORMATO.size
    fin = inicio + longitud
    if len(contenido) != fin + TAMANO_FIRMA:
        raise BinarioLoteError("La longitud declarada no coincide con el tamaño del fichero.")

    cabecera_bytes = contenido[:inicio]
    cuerpo = contenido[inicio:fin]
    if not hmac.compare_digest(contenido[fin:], _firma(clave_bytes, cabecera_bytes, cuerpo)):
        raise BinarioLoteError("La firma HMAC del binario no coincide: el fichero se alteró.")

    try:
        mapa = desempaquetar(cuerpo)
    except MsgPackError as exc:
        raise BinarioLoteError(f"El cuerpo del binario no es MessagePack válido: {exc}") from exc
    if not isinstance(mapa, dict):
        raise BinarioLoteError("El cuerpo del binario debe ser un mapa MessagePack.")
    cabecera = CabeceraLote(
        version=version,
        lote=UUID(bytes=identificador),
        secuencia=secuencia,
        registros=registros,
        longitud=longitud,
    )
    return cabecera, mapa


def leer_cabecera(contenido: bytes, clave: str) -> CabeceraLote:
    """Verifica el binario y devuelve solo su cabecera firmada."""
    cabecera, _ = _verificar_firma(contenido, clave)
    return cabecera


def verificar(contenido: bytes, clave: str) -> dict[str, Any]:
    """Comprueba cabecera y firma y devuelve el mapa MessagePack del lote."""
    _, mapa = _verificar_firma(contenido, clave)
    return mapa


def _personajes_del_mapa(mapa: dict[str, Any]) -> list[PersonajeImportado]:
    """Reconstruye las fichas normalizadas que viajan en el MessagePack."""
    crudos = mapa.get("personajes")
    if not isinstance(crudos, list):
        raise BinarioLoteError("El binario no incluye la lista de fichas normalizadas.")
    try:
        return [PersonajeImportado.desde_dict(datos) for datos in crudos if isinstance(datos, dict)]
    except (KeyError, TypeError, ValueError) as exc:
        raise BinarioLoteError(f"Una ficha del binario no se puede reconstruir: {exc}.") from exc


def verificar_lote(
    contenido: bytes, clave: str, *, lote: UUID, registros: int | None = None
) -> tuple[list[PersonajeImportado], CabeceraLote]:
    """Verifica firma, lote, secuencia y recuento antes de usar las fichas."""
    cabecera, mapa = _verificar_firma(contenido, clave)
    if cabecera.lote != UUID(str(lote)):
        raise BinarioLoteError(f"El binario pertenece al lote {cabecera.lote} y no al lote {lote}.")
    if registros is not None and cabecera.registros != registros:
        raise BinarioLoteError(
            f"El binario declara {cabecera.registros} fichas y se esperaban {registros}."
        )
    mismo_lote = str(mapa.get("lote_id")) == str(cabecera.lote)
    if not mismo_lote or mapa.get("secuencia") != cabecera.secuencia:
        raise BinarioLoteError(
            "El contenido MessagePack no coincide con el lote y la secuencia firmados."
        )
    if mapa.get("recuento") != cabecera.registros:
        raise BinarioLoteError("El recuento del MessagePack no coincide con la cabecera firmada.")
    personajes = _personajes_del_mapa(mapa)
    if len(personajes) != cabecera.registros:
        raise BinarioLoteError(
            f"El MessagePack trae {len(personajes)} fichas y la cabecera firma "
            f"{cabecera.registros}."
        )
    return personajes, cabecera


def escribir_binario(
    ruta: Path, personajes: Sequence[PersonajeImportado], clave: str, *, lote: Lote
) -> tuple[bytes, str]:
    """Escribe el binario, lo relee y devuelve su contenido y su huella."""
    contenido = serializar(personajes, clave, lote=lote)
    escribir_atomico(ruta, contenido)
    verificar_lote(ruta.read_bytes(), clave, lote=lote.id, registros=len(personajes))
    return contenido, huella_bytes(contenido)


__all__ = [
    "MAGIC",
    "VERSION",
    "BinarioLoteError",
    "CabeceraLote",
    "escribir_binario",
    "leer_cabecera",
    "serializar",
    "verificar",
    "verificar_lote",
]
