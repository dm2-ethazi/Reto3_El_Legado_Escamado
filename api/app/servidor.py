"""Arranque del servidor ASGI con el host y el puerto de la configuración.

Uvicorn no permite elegir la fábrica del bucle de eventos, y en Windows el bucle
Proactor que usa por defecto no sirve para psycopg en modo asíncrono. Este
módulo arranca `uvicorn.Server` sobre un `SelectorEventLoop` y toma `API_HOST` y
`API_PUERTO` de `Configuracion`, de modo que abrir la API al resto de la red no
exige tocar el código:

    python -m app.servidor                      # solo este equipo
    API_HOST=0.0.0.0 python -m app.servidor     # accesible en la red local
"""

from __future__ import annotations

import asyncio
import sys

import uvicorn

from app.core.config import obtener_configuracion

APLICACION = "app.main:aplicacion"


def main() -> None:
    """Sirve la aplicación en el host y el puerto configurados."""
    configuracion = obtener_configuracion()
    servidor = uvicorn.Server(
        uvicorn.Config(
            APLICACION,
            host=configuracion.api_host,
            port=configuracion.api_puerto,
            log_config=None,
        )
    )
    opciones: dict[str, object] = {}
    if sys.platform == "win32":
        opciones["loop_factory"] = asyncio.SelectorEventLoop
    asyncio.run(servidor.serve(), **opciones)


if __name__ == "__main__":
    main()
