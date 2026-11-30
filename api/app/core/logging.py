"""Configuración de logs con fecha UTC y contexto de petición."""

from __future__ import annotations

import logging
from datetime import UTC, datetime

from app.core.contexto import obtener_identificador_peticion


class FormateadorContextual(logging.Formatter):
    """Añade fecha UTC, petición, operación y lote a cada línea de log."""

    def format(self, registro: logging.LogRecord) -> str:
        marca = datetime.fromtimestamp(registro.created, tz=UTC).isoformat(timespec="milliseconds")
        linea = (
            f"{marca.replace('+00:00', 'Z')} {registro.levelname:<8} [{registro.name}] "
            f"request_id={obtener_identificador_peticion()} "
            f"operacion={getattr(registro, 'operacion_id', '-')} "
            f"lote={getattr(registro, 'lote_id', '-')} | {registro.getMessage()}"
        )
        if registro.exc_info:
            linea = f"{linea}\n{self.formatException(registro.exc_info)}"
        return linea


def configurar_logging(nivel: str = "INFO") -> None:
    """Configura el log raíz de forma idempotente.

    Los loggers de Uvicorn se dejan propagar para que todas las líneas usen el
    mismo formato y el mismo identificador de petición.
    """
    manejador = logging.StreamHandler()
    manejador.setFormatter(FormateadorContextual())

    raiz = logging.getLogger()
    raiz.handlers.clear()
    raiz.addHandler(manejador)
    raiz.setLevel(nivel.upper())

    for nombre in ("uvicorn", "uvicorn.error"):
        logger_uvicorn = logging.getLogger(nombre)
        logger_uvicorn.handlers.clear()
        logger_uvicorn.propagate = True

    # El middleware ya registra cada petición con su duración e identificador.
    logging.getLogger("uvicorn.access").disabled = True
