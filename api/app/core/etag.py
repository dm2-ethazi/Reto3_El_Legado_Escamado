"""Lectura de la cabecera `If-Match` y nombre de la cabecera `ETag`."""

from __future__ import annotations

from fastapi import Request

from app.core.exceptions import DatosInvalidosException

CABECERA_ETAG = "ETag"


def leer_if_match(peticion: Request) -> int | None:
    """Lee la revisión esperada de `If-Match`; `*` o su ausencia no restringen."""
    valor = peticion.headers.get("If-Match")
    if valor is None:
        return None
    limpio = valor.strip()
    if limpio in {"", "*"}:
        return None
    if limpio.upper().startswith("W/"):
        limpio = limpio[2:].strip()
    limpio = limpio.strip('"')
    try:
        version = int(limpio)
    except ValueError as exc:
        raise DatosInvalidosException(
            'La cabecera If-Match debe contener la revisión, por ejemplo If-Match: "1".'
        ) from exc
    if version < 1:
        raise DatosInvalidosException("La revisión indicada en If-Match debe ser positiva.")
    return version


__all__ = ["CABECERA_ETAG", "leer_if_match"]
