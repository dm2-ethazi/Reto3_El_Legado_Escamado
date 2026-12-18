"""Informe y limpieza de las referencias huérfanas de medios (R3-25).

Compara los archivos que hay en `DIRECTORIO_ALMACENAMIENTO/medios/` con las
filas de la tabla `medios`:

- **Archivo sin fila**: una subida que se cortó antes de registrarse.
- **Fila sin archivo**: un borrado del disco que no llegó a la base.

Por defecto solo informa. Con `--eliminar` borra los archivos sin fila, que son
los que ocupan espacio y no pueden publicarse. Las filas sin archivo no se
borran: decidir qué pasa con el retrato de una ficha es una operación aparte.

    python -m app.medios.limpieza
    python -m app.medios.limpieza --eliminar
"""

from __future__ import annotations

import argparse
import asyncio
import logging
from collections.abc import Coroutine
from typing import Any

from app.core.config import obtener_configuracion
from app.core.exceptions import AnuarioException
from app.services.multimedia import InformeHuerfanos, construir_servicio_multimedia

logger = logging.getLogger(__name__)


def _ejecutar(tarea: Coroutine[Any, Any, InformeHuerfanos]) -> InformeHuerfanos:
    """Ejecuta la tarea con un bucle compatible con psycopg asíncrono."""
    return asyncio.run(tarea, loop_factory=asyncio.SelectorEventLoop)


def _analizador() -> argparse.ArgumentParser:
    """Define las opciones de la orden de limpieza."""
    analizador = argparse.ArgumentParser(
        prog="python -m app.medios.limpieza",
        description="Coteja los archivos de medios con la tabla medios y limpia los huérfanos.",
    )
    analizador.add_argument(
        "--eliminar",
        action="store_true",
        help="Borra los archivos que no tienen fila en la base (sin --eliminar solo informa).",
    )
    return analizador


def main(argv: list[str] | None = None) -> int:
    """Informa de los huérfanos y devuelve el código de salida del proceso."""
    argumentos = _analizador().parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")

    try:
        informe = _ejecutar(
            construir_servicio_multimedia(obtener_configuracion()).huerfanos(
                eliminar=argumentos.eliminar
            )
        )
    except AnuarioException as exc:
        logger.error("No se pudo revisar los medios: %s", exc.mensaje)
        return 1

    for ruta in informe.archivos_sin_fila:
        estado = "eliminado" if ruta in informe.eliminados else "sin fila"
        logger.warning("Archivo %s: %s", estado, ruta)
    for ruta in informe.filas_sin_archivo:
        logger.warning("Fila sin archivo: %s", ruta)

    if informe.limpio:
        logger.info("Los medios están conciliados: ningún archivo ni fila huérfanos")
        return 0
    if informe.archivos_sin_fila and not argumentos.eliminar:
        logger.info("Repite con --eliminar para borrar los archivos sin fila")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
