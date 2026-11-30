"""Middleware que asigna un identificador a cada petición HTTP.

Se implementa como middleware ASGI puro para no interferir con el ciclo de
respuesta y para que el identificador esté disponible en todas las capas.
"""

from __future__ import annotations

import logging
import time

from starlette.datastructures import Headers, MutableHeaders
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from app.core.contexto import (
    establecer_identificador_peticion,
    normalizar_identificador_peticion,
    restablecer_identificador_peticion,
)

logger = logging.getLogger("app.peticiones")

CABECERA_IDENTIFICADOR_PETICION = "X-Request-ID"


class MiddlewareIdentificadorPeticion:
    """Reutiliza o genera `X-Request-ID` y registra el resultado de la petición."""

    def __init__(self, aplicacion: ASGIApp) -> None:
        self._aplicacion = aplicacion

    async def __call__(self, alcance: Scope, recibir: Receive, enviar: Send) -> None:
        if alcance["type"] != "http":
            await self._aplicacion(alcance, recibir, enviar)
            return

        identificador = normalizar_identificador_peticion(
            Headers(scope=alcance).get(CABECERA_IDENTIFICADOR_PETICION)
        )
        token = establecer_identificador_peticion(identificador)
        alcance.setdefault("state", {})["request_id"] = identificador
        estado = {"http": 500}
        inicio = time.perf_counter()

        async def enviar_con_identificador(mensaje: Message) -> None:
            if mensaje["type"] == "http.response.start":
                estado["http"] = mensaje["status"]
                MutableHeaders(scope=mensaje)[CABECERA_IDENTIFICADOR_PETICION] = identificador
            await enviar(mensaje)

        try:
            await self._aplicacion(alcance, recibir, enviar_con_identificador)
        finally:
            duracion_ms = (time.perf_counter() - inicio) * 1000
            logger.info(
                "%s %s -> %s (%.1f ms)",
                alcance.get("method"),
                alcance.get("path"),
                estado["http"],
                duracion_ms,
            )
            restablecer_identificador_peticion(token)
