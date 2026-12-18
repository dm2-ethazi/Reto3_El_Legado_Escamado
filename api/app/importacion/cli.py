"""Punto de entrada de la importación: `python -m app.importacion.cli`.

No hay endpoint HTTP en este issue: el lote se lanza a mano o desde una tarea
programada, igual que las migraciones (`python -m app.db.migrador`). Antes de
empezar exige `CLAVE_HMAC`, porque un lote sin firma no se puede acreditar.
"""

from __future__ import annotations

import argparse
import asyncio
import logging
from collections.abc import Coroutine
from typing import Any

from app.core.config import obtener_configuracion
from app.core.exceptions import AnuarioException
from app.importacion.potterdb import TAMANO_PAGINA
from app.services.importacion import ResultadoImportacion, construir_servicio_importacion

logger = logging.getLogger(__name__)


def _ejecutar(tarea: Coroutine[Any, Any, ResultadoImportacion]) -> ResultadoImportacion:
    """Ejecuta la importación en un bucle compatible con psycopg asíncrono.

    En Windows `asyncio.run` usa el ProactorEventLoop, que psycopg no admite; es
    el mismo motivo por el que `app/servidor.py` arranca Uvicorn con un
    `SelectorEventLoop`.
    """
    return asyncio.run(tarea, loop_factory=asyncio.SelectorEventLoop)


def _analizador() -> argparse.ArgumentParser:
    """Define las opciones de la orden de importación."""
    analizador = argparse.ArgumentParser(
        prog="python -m app.importacion.cli",
        description=(
            "Importa personajes de PotterDB y deja el lote en el CSV técnico, el CSV "
            "público, BaseX, el binario firmado y PostgreSQL."
        ),
    )
    analizador.add_argument(
        "--maximo-paginas",
        dest="maximo_paginas",
        type=int,
        default=None,
        help="Detiene la descarga tras N páginas (útil para pruebas manuales).",
    )
    analizador.add_argument(
        "--tamano-pagina",
        dest="tamano_pagina",
        type=int,
        default=TAMANO_PAGINA,
        help=f"Registros por página, entre 1 y {TAMANO_PAGINA} (por defecto {TAMANO_PAGINA}).",
    )
    return analizador


def main(argv: list[str] | None = None) -> int:
    """Ejecuta la importación y devuelve el código de salida del proceso."""
    argumentos = _analizador().parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")

    servicio = construir_servicio_importacion(obtener_configuracion())
    try:
        resultado = _ejecutar(
            servicio.importar(
                maximo_paginas=argumentos.maximo_paginas,
                tamano_pagina=argumentos.tamano_pagina,
            )
        )
    except AnuarioException as exc:
        logger.error("Importación fallida: %s", exc.mensaje)
        return 1

    recuento = resultado.lote.recuento
    logger.info(
        "Lote %s completado: %s páginas, %s registros, %s aceptados y %s rechazados. Binario: %s",
        resultado.lote.id,
        recuento.paginas,
        recuento.registros,
        recuento.aceptados,
        recuento.rechazados,
        resultado.lote.ruta_binario,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
