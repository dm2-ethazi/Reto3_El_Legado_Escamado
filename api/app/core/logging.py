"""Configuración de logs con fecha UTC y contexto de petición."""

from __future__ import annotations

import logging
from datetime import UTC, datetime
from logging.handlers import RotatingFileHandler
from pathlib import Path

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


def configurar_logging(
    nivel: str = "INFO",
    archivo: Path | None = None,
    tamano_maximo_bytes: int = 5 * 1024 * 1024,
    copias: int = 5,
) -> None:
    """Configura el log raíz de forma idempotente.

    Escribe siempre en la terminal y, si se indica `archivo`, también en un
    archivo UTF-8 con rotación. Los loggers de Uvicorn se dejan propagar para
    que todas las líneas usen el mismo formato y el mismo identificador de
    petición.
    """
    formato = FormateadorContextual()
    manejadores: list[logging.Handler] = []

    manejador_consola = logging.StreamHandler()
    manejador_consola.setFormatter(formato)
    manejadores.append(manejador_consola)

    if archivo is not None:
        ruta = Path(archivo)
        ruta.parent.mkdir(parents=True, exist_ok=True)
        manejador_archivo = RotatingFileHandler(
            ruta,
            maxBytes=tamano_maximo_bytes,
            backupCount=copias,
            encoding="utf-8",
        )
        manejador_archivo.setFormatter(formato)
        manejadores.append(manejador_archivo)

    raiz = logging.getLogger()
    for anterior in raiz.handlers:
        anterior.close()
    raiz.handlers.clear()
    for manejador in manejadores:
        raiz.addHandler(manejador)
    raiz.setLevel(nivel.upper())

    for nombre in ("uvicorn", "uvicorn.error"):
        logger_uvicorn = logging.getLogger(nombre)
        logger_uvicorn.handlers.clear()
        logger_uvicorn.propagate = True

    # El middleware ya registra cada petición con su duración e identificador.
    logging.getLogger("uvicorn.access").disabled = True
