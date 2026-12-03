"""Carga del esquema XSD que valida los complementos guardados en BaseX."""

from __future__ import annotations

from pathlib import Path

from app.core.config import DIRECTORIO_API
from app.core.exceptions import PersistenciaException

DIRECTORIO_XSD = DIRECTORIO_API / "xsd"
ARCHIVO_ESQUEMA = DIRECTORIO_XSD / "complemento_personaje.xsd"
ARCHIVO_ESQUEMA_LOTE = DIRECTORIO_XSD / "lote_importacion.xsd"


def _leer(ruta: Path, descripcion: str) -> str:
    """Lee un esquema del disco y traduce el fallo de E/S."""
    try:
        return ruta.read_text(encoding="utf-8")
    except OSError as exc:
        raise PersistenciaException(
            f"No se pudo leer el esquema XSD {descripcion}: {ruta}."
        ) from exc


def leer_esquema(ruta: Path = ARCHIVO_ESQUEMA) -> str:
    """Devuelve el texto del XSD que se envía a BaseX en cada validación.

    El esquema viaja como variable externa de la consulta, así que el servidor
    no necesita tener copiado el archivo.
    """
    return _leer(ruta, "de los complementos")


def leer_esquema_lote(ruta: Path = ARCHIVO_ESQUEMA_LOTE) -> str:
    """Devuelve el XSD que valida el documento XML de un lote de importación."""
    return _leer(ruta, "de los lotes de importación")
