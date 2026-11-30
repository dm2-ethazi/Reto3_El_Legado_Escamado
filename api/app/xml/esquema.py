"""Carga del esquema XSD que valida los complementos guardados en BaseX."""

from __future__ import annotations

from pathlib import Path

from app.core.config import DIRECTORIO_API
from app.core.exceptions import PersistenciaException

DIRECTORIO_XSD = DIRECTORIO_API / "xsd"
ARCHIVO_ESQUEMA = DIRECTORIO_XSD / "complemento_personaje.xsd"


def leer_esquema(ruta: Path = ARCHIVO_ESQUEMA) -> str:
    """Devuelve el texto del XSD que se envía a BaseX en cada validación.

    El esquema viaja como variable externa de la consulta, así que el servidor
    no necesita tener copiado el archivo.
    """
    try:
        return ruta.read_text(encoding="utf-8")
    except OSError as exc:
        raise PersistenciaException(
            f"No se pudo leer el esquema XSD de los complementos: {ruta}."
        ) from exc
