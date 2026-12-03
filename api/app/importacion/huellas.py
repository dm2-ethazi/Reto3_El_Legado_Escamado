"""Huellas SHA-256 y escritura atómica de los artefactos de importación.

Cada fichero de un lote (el JSON de cada página, el CSV técnico, el CSV público,
el XML, el CSV de rechazos y el binario) se escribe con `escribir_atomico`: se
vuelca a un temporal en el mismo directorio, se sincroniza a disco y se renombra
con `os.replace`. Así nunca queda un fichero a medias y una escritura fallida no
puede confirmar un lote parcial.
"""

from __future__ import annotations

import contextlib
import hashlib
import os
import tempfile
from collections.abc import Iterable
from pathlib import Path


def huella_bytes(contenido: bytes) -> str:
    """Devuelve el SHA-256 en hexadecimal del contenido."""
    return hashlib.sha256(contenido).hexdigest()


def huella_texto(texto: str) -> str:
    """Devuelve el SHA-256 del texto codificado en UTF-8."""
    return huella_bytes(texto.encode("utf-8"))


def huella_paginas(huellas: Iterable[tuple[int, str]]) -> str:
    """Resume en una huella la lista ordenada de `(página, huella)`."""
    lineas = [f"{numero}:{huella}\n" for numero, huella in sorted(huellas)]
    return huella_texto("".join(lineas))


def escribir_atomico(ruta: Path, contenido: bytes) -> Path:
    """Escribe el contenido de forma atómica y devuelve la ruta final."""
    ruta.parent.mkdir(parents=True, exist_ok=True)
    descriptor, temporal = tempfile.mkstemp(dir=ruta.parent, prefix=f".{ruta.name}.", suffix=".tmp")
    try:
        with os.fdopen(descriptor, "wb") as fichero:
            fichero.write(contenido)
            fichero.flush()
            os.fsync(fichero.fileno())
        os.replace(temporal, ruta)
    except BaseException:
        with contextlib.suppress(OSError):
            os.unlink(temporal)
        raise
    return ruta
