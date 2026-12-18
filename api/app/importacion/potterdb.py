"""Descarga paginada de PotterDB con HTTPX.

Cada página se pide con `page[number]` y `page[size]`, se reintenta ante 429 y
5xx (respetando `Retry-After`) y se guarda en disco el JSON original junto a su
huella SHA-256, que es lo que permite cotejar después el lote. El recorrido
detecta ciclos: si la paginación vuelve a una página ya descargada, se aborta en
lugar de repetir registros.
"""

from __future__ import annotations

import asyncio
import json
import logging
from collections.abc import Mapping
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlsplit

import httpx

from app.core.config import Configuracion
from app.core.exceptions import APIExternaException
from app.importacion.huellas import escribir_atomico, huella_bytes
from app.models.sincronizacion import PaginaDescargada

logger = logging.getLogger(__name__)

ESPERA_BASE = 0.1
ESPERA_MAXIMA = 2.0
TAMANO_PAGINA = 100
MAXIMO_TAMANO_PAGINA = 100
ESTADOS_REINTENTABLES = frozenset({429, 500, 502, 503, 504})


def _espera(respuesta: httpx.Response | None, intento: int) -> float:
    """Segundos de espera antes del siguiente intento.

    Si PotterDB envía `Retry-After` se respeta, con un máximo para que una
    cabecera desproporcionada no bloquee la importación.
    """
    if respuesta is not None:
        cabecera = respuesta.headers.get("Retry-After")
        if cabecera is not None:
            try:
                return min(max(float(cabecera), 0.0), ESPERA_MAXIMA)
            except ValueError:
                logger.warning("Retry-After no numérico: %r", cabecera)
    return min(ESPERA_BASE * (intento + 1), ESPERA_MAXIMA)


def _numero_de_enlace(enlace: object) -> int | None:
    """Extrae el número de página de un enlace de paginación."""
    if not isinstance(enlace, str) or not enlace:
        return None
    consulta = parse_qs(urlsplit(enlace).query)
    for clave in ("page[number]", "page"):
        valores = consulta.get(clave)
        if valores and valores[0].isdigit():
            return int(valores[0])
    return None


def _siguiente(contenido: Mapping[str, Any]) -> int | None:
    """Devuelve el número de la página siguiente, o `None` si no hay más."""
    meta = contenido.get("meta")
    paginacion = meta.get("pagination") if isinstance(meta, Mapping) else None
    if isinstance(paginacion, Mapping):
        siguiente = paginacion.get("next")
        if isinstance(siguiente, int) and not isinstance(siguiente, bool):
            return siguiente
        if isinstance(siguiente, str) and siguiente.isdigit():
            return int(siguiente)
    enlaces = contenido.get("links")
    if isinstance(enlaces, Mapping):
        return _numero_de_enlace(enlaces.get("next"))
    return None


class ClientePotterDB:
    """Descarga las páginas de PotterDB y guarda el JSON original de cada una."""

    def __init__(
        self,
        configuracion: Configuracion,
        *,
        transporte: httpx.AsyncBaseTransport | None = None,
    ) -> None:
        self._url = configuracion.potterdb_url
        self._timeout = configuracion.potterdb_timeout
        self._reintentos = configuracion.potterdb_reintentos
        self._transporte = transporte

    async def _pagina(self, cliente: httpx.AsyncClient, numero: int, tamano: int) -> httpx.Response:
        """Descarga una página con reintentos ante 429, 5xx y fallos de red."""
        parametros = {"page[number]": numero, "page[size]": tamano}
        for intento in range(self._reintentos + 1):
            respuesta: httpx.Response | None = None
            try:
                respuesta = await cliente.get(self._url, params=parametros)
            except httpx.TransportError as exc:
                logger.warning(
                    "Fallo de transporte con PotterDB (página %s, intento %s de %s): %s",
                    numero,
                    intento + 1,
                    self._reintentos + 1,
                    type(exc).__name__,
                )
                if intento >= self._reintentos:
                    raise APIExternaException(
                        f"No se pudo conectar con PotterDB en la página {numero}."
                    ) from exc
            else:
                if respuesta.is_success:
                    return respuesta
                if respuesta.status_code not in ESTADOS_REINTENTABLES:
                    raise APIExternaException(
                        f"PotterDB respondió HTTP {respuesta.status_code} en la página {numero}."
                    )
                logger.warning(
                    "PotterDB respondió HTTP %s en la página %s (intento %s de %s)",
                    respuesta.status_code,
                    numero,
                    intento + 1,
                    self._reintentos + 1,
                )
                if intento >= self._reintentos:
                    raise APIExternaException(
                        f"PotterDB sigue respondiendo HTTP {respuesta.status_code} en la "
                        f"página {numero} tras {self._reintentos + 1} intentos."
                    )
            await asyncio.sleep(_espera(respuesta, intento))

        raise APIExternaException(f"No se pudo descargar la página {numero} de PotterDB.")

    @staticmethod
    def _contenido(respuesta: httpx.Response, numero: int) -> dict[str, Any]:
        """Valida que la respuesta es un documento JSON:API con una lista `data`."""
        try:
            contenido = json.loads(respuesta.content)
        except ValueError as exc:
            raise APIExternaException(
                f"PotterDB devolvió un cuerpo que no es JSON en la página {numero}."
            ) from exc
        if not isinstance(contenido, dict) or not isinstance(contenido.get("data"), list):
            raise APIExternaException(
                f"PotterDB devolvió una estructura inesperada en la página {numero}."
            )
        return contenido

    async def descargar(
        self,
        directorio: Path,
        *,
        maximo_paginas: int | None = None,
        tamano_pagina: int = TAMANO_PAGINA,
    ) -> list[PaginaDescargada]:
        """Recorre todas las páginas y devuelve su JSON con la huella de cada una."""
        if not 1 <= tamano_pagina <= MAXIMO_TAMANO_PAGINA:
            raise APIExternaException(
                f"El tamaño de página debe estar entre 1 y {MAXIMO_TAMANO_PAGINA}."
            )
        if maximo_paginas is not None and maximo_paginas < 1:
            raise APIExternaException("El máximo de páginas debe ser al menos 1.")

        paginas: list[PaginaDescargada] = []
        visitadas: set[int] = set()
        siguiente: int | None = 1

        async with httpx.AsyncClient(
            timeout=httpx.Timeout(self._timeout), transport=self._transporte
        ) as cliente:
            while siguiente is not None:
                if siguiente in visitadas:
                    raise APIExternaException(
                        f"PotterDB repitió la página {siguiente}: ciclo de paginación detectado."
                    )
                if maximo_paginas is not None and len(paginas) >= maximo_paginas:
                    break
                visitadas.add(siguiente)
                respuesta = await self._pagina(cliente, siguiente, tamano_pagina)
                contenido = self._contenido(respuesta, siguiente)
                escribir_atomico(directorio / f"pagina-{siguiente:03d}.json", respuesta.content)
                datos = contenido["data"]
                paginas.append(
                    PaginaDescargada(
                        numero=siguiente,
                        url=str(respuesta.url),
                        registros=len(datos),
                        huella=huella_bytes(respuesta.content),
                        contenido=contenido,
                    )
                )
                siguiente = _siguiente(contenido)

        if not paginas:
            raise APIExternaException("PotterDB no devolvió ninguna página.")
        return paginas
