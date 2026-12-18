"""Comprobación real de disponibilidad de PostgreSQL y BaseX.

Cada comprobador intenta una operación mínima contra su servicio. Los fallos
nunca se propagan: se traducen a un estado `no_disponible` para que el resto de
la API siga funcionando aunque un almacén esté caído.
"""

from __future__ import annotations

import asyncio
import logging
import time
from abc import ABC, abstractmethod
from datetime import UTC, datetime

import httpx
import psycopg

from app.core.config import Configuracion
from app.schemas.health import EstadoComponente, EstadoServicio, RespuestaSalud

logger = logging.getLogger(__name__)


class ComprobadorSalud(ABC):
    """Contrato común de los comprobadores de disponibilidad."""

    nombre: str

    @abstractmethod
    async def comprobar(self) -> EstadoServicio:
        """Comprueba el servicio y devuelve su estado."""

    def _resultado(
        self,
        estado: EstadoComponente,
        inicio: float,
        detalle: str | None = None,
    ) -> EstadoServicio:
        return EstadoServicio(
            nombre=self.nombre,
            estado=estado,
            detalle=detalle,
            latencia_ms=round((time.perf_counter() - inicio) * 1000, 1),
        )


class ComprobadorPostgreSQL(ComprobadorSalud):
    """Abre una conexión real y ejecuta `SELECT 1`."""

    nombre = "postgresql"

    def __init__(self, configuracion: Configuracion) -> None:
        self._parametros = configuracion.parametros_postgres
        self._timeout = configuracion.postgres_timeout

    async def comprobar(self) -> EstadoServicio:
        inicio = time.perf_counter()
        try:
            conexion = await asyncio.wait_for(
                psycopg.AsyncConnection.connect(
                    **self._parametros,
                    connect_timeout=int(self._timeout),
                ),
                timeout=self._timeout,
            )
            async with conexion:
                await conexion.execute("SELECT 1")
        except (psycopg.Error, OSError, TimeoutError) as exc:
            logger.warning("PostgreSQL no disponible: %s", type(exc).__name__)
            return self._resultado("no_disponible", inicio, "No se pudo conectar con PostgreSQL.")
        return self._resultado("disponible", inicio)


class ComprobadorBaseX(ComprobadorSalud):
    """Consulta el endpoint REST de BaseX con las credenciales configuradas."""

    nombre = "basex"

    def __init__(self, configuracion: Configuracion) -> None:
        self._url = configuracion.basex_url
        self._usuario = configuracion.basex_usuario
        self._contrasena = configuracion.basex_contrasena.get_secret_value()
        self._timeout = configuracion.basex_timeout

    async def comprobar(self) -> EstadoServicio:
        inicio = time.perf_counter()
        try:
            async with httpx.AsyncClient(
                timeout=self._timeout,
                auth=httpx.BasicAuth(self._usuario, self._contrasena),
            ) as cliente:
                respuesta = await cliente.get(self._url)
        except httpx.HTTPError as exc:
            logger.warning("BaseX no disponible: %s", type(exc).__name__)
            return self._resultado("no_disponible", inicio, "No se pudo conectar con BaseX.")

        if respuesta.status_code == 401:
            return self._resultado(
                "no_disponible", inicio, "BaseX rechazó las credenciales configuradas."
            )
        if respuesta.status_code >= 400:
            return self._resultado(
                "no_disponible",
                inicio,
                f"BaseX respondió con HTTP {respuesta.status_code}.",
            )
        return self._resultado("disponible", inicio)


class ServicioSalud:
    """Agrega el estado de los comprobadores en una única respuesta."""

    def __init__(
        self,
        comprobadores: tuple[ComprobadorSalud, ...],
        version: str,
        entorno: str,
    ) -> None:
        self._comprobadores = comprobadores
        self._version = version
        self._entorno = entorno

    async def comprobar(self) -> RespuestaSalud:
        """Comprueba todos los servicios en paralelo."""
        servicios = list(
            await asyncio.gather(*(comprobador.comprobar() for comprobador in self._comprobadores))
        )
        disponible = all(servicio.estado == "disponible" for servicio in servicios)
        return RespuestaSalud(
            estado="disponible" if disponible else "degradado",
            version=self._version,
            entorno=self._entorno,
            marca_tiempo=datetime.now(UTC),
            servicios=servicios,
        )


def construir_servicio_salud(configuracion: Configuracion, version: str) -> ServicioSalud:
    """Crea el servicio de salud con los comprobadores de los almacenes."""
    return ServicioSalud(
        comprobadores=(
            ComprobadorPostgreSQL(configuracion),
            ComprobadorBaseX(configuracion),
        ),
        version=version,
        entorno=configuracion.entorno,
    )
