"""Conexión y traducción de errores comunes a los repositorios PostgreSQL.

Todas las consultas usan marcadores `%s`: los valores nunca se interpolan en el
SQL. Los errores de psycopg se traducen a excepciones del dominio para que la
API no exponga detalles internos y los servicios puedan decidir el estado HTTP.
"""

from __future__ import annotations

import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

import psycopg
from psycopg import errors

from app.core.config import Configuracion
from app.core.exceptions import (
    ConflictoDatosException,
    DatosInvalidosException,
    PersistenciaException,
    ServicioNoDisponibleException,
)

logger = logging.getLogger(__name__)


def traducir_error(exc: psycopg.Error) -> Exception:
    """Convierte un error de psycopg en la excepción de dominio equivalente."""
    if isinstance(exc, errors.UniqueViolation):
        return ConflictoDatosException(
            "Ya existe un personaje con ese slug o con ese identificador de origen."
        )
    if isinstance(exc, (errors.ForeignKeyViolation, errors.CheckViolation)):
        return DatosInvalidosException("Los datos no cumplen las restricciones de PostgreSQL.")
    if isinstance(exc, psycopg.OperationalError):
        return ServicioNoDisponibleException("No se pudo conectar con PostgreSQL.")
    return PersistenciaException("PostgreSQL no pudo completar la operación solicitada.")


class RepositorioPostgreSQL:
    """Abre conexiones asíncronas configuradas y traduce sus fallos."""

    def __init__(self, configuracion: Configuracion) -> None:
        self._parametros = configuracion.parametros_postgres
        self._timeout = configuracion.postgres_timeout

    @asynccontextmanager
    async def _conexion(self) -> AsyncIterator[psycopg.AsyncConnection]:
        """Abre una conexión por operación; confirma o revierte al salir."""
        try:
            conexion = await psycopg.AsyncConnection.connect(
                **self._parametros,
                connect_timeout=int(self._timeout),
            )
        except psycopg.OperationalError as exc:
            logger.warning("PostgreSQL no disponible: %s", type(exc).__name__)
            raise ServicioNoDisponibleException("No se pudo conectar con PostgreSQL.") from exc

        try:
            async with conexion:
                yield conexion
        except psycopg.Error as exc:
            logger.warning("Error de PostgreSQL: %s", type(exc).__name__)
            raise traducir_error(exc) from exc
