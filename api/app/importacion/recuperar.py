"""Reanuda un lote desde sus artefactos: `python -m app.importacion.recuperar`.

No consulta PotterDB: usa el JSON de las páginas, el CSV técnico, el XML y el
binario firmado que dejó el lote. Sirve tanto para completar un lote que quedó
`en_curso` como para conciliar por UUID lo que hay en PostgreSQL y en BaseX.

    python -m app.importacion.recuperar <uuid-del-lote>
    python -m app.importacion.recuperar <uuid-del-lote> --solo-comprobar
"""

from __future__ import annotations

import argparse
import asyncio
import logging
from collections.abc import Coroutine
from typing import Any
from uuid import UUID

from app.core.config import obtener_configuracion
from app.core.exceptions import AnuarioException
from app.importacion.recuperacion import (
    InformeConciliacion,
    InformeRecuperacion,
    construir_servicio_recuperacion,
)

logger = logging.getLogger(__name__)


def _ejecutar(tarea: Coroutine[Any, Any, Any]) -> Any:
    """Ejecuta la tarea con un bucle compatible con psycopg asíncrono."""
    return asyncio.run(tarea, loop_factory=asyncio.SelectorEventLoop)


def _analizador() -> argparse.ArgumentParser:
    """Define las opciones de la orden de recuperación."""
    analizador = argparse.ArgumentParser(
        prog="python -m app.importacion.recuperar",
        description=(
            "Reanuda un lote en curso con sus artefactos o, con --solo-comprobar, "
            "coteja por UUID las fichas del CSV con PostgreSQL y BaseX."
        ),
    )
    analizador.add_argument("lote", type=UUID, help="UUID del lote que se quiere recuperar.")
    analizador.add_argument(
        "--solo-comprobar",
        dest="solo_comprobar",
        action="store_true",
        help="No escribe nada: solo informa de la conciliación de los almacenes.",
    )
    return analizador


def main(argv: list[str] | None = None) -> int:
    """Ejecuta la recuperación y devuelve el código de salida del proceso."""
    argumentos = _analizador().parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")

    configuracion = obtener_configuracion()
    if not configuracion.clave_hmac.get_secret_value().strip():
        logger.error("Falta CLAVE_HMAC: sin clave no se puede verificar el binario del lote.")
        return 1

    servicio = construir_servicio_recuperacion(configuracion)
    try:
        if argumentos.solo_comprobar:
            conciliacion: InformeConciliacion = _ejecutar(servicio.reconciliar(argumentos.lote))
            logger.info(
                "Lote %s: %s fichas, BaseX %s, faltan en PostgreSQL %s y sobran %s",
                conciliacion.lote_id,
                conciliacion.fichas,
                "sí" if conciliacion.xml_en_basex else "no",
                len(conciliacion.faltan_en_postgresql),
                len(conciliacion.sobran_en_postgresql),
            )
            return 0 if conciliacion.conciliado else 1

        resultado: InformeRecuperacion = _ejecutar(servicio.reanudar(argumentos.lote))
    except AnuarioException as exc:
        logger.error("Recuperación fallida: %s", exc.mensaje)
        return 1

    logger.info(
        "Lote %s %s con %s fichas",
        resultado.lote.id,
        "reanudado" if resultado.reanudado else "ya completado",
        len(resultado.personajes),
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
