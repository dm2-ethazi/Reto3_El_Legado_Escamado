"""Fixtures de las pruebas de integración con PostgreSQL y BaseX reales.

Cada sesión crea una base de datos desechable (`anuario_pruebas`), aplica las
migraciones reales y la elimina al terminar. Con BaseX se hace lo mismo con una
base XML del mismo nombre. Si un servicio no responde, sus pruebas se marcan
como omitidas indicando cómo levantarlo.
"""

from __future__ import annotations

import asyncio
import contextlib
from collections.abc import Iterator

import psycopg
import pytest
from app.core.config import Configuracion
from app.core.exceptions import ServicioNoDisponibleException
from app.db.basex import AdaptadorBaseX
from app.db.migrador import aplicar_migraciones
from app.db.tipos import registrar_tipos

NOMBRE_BD_PRUEBAS = "anuario_pruebas"
NOMBRE_BD_BASEX_PRUEBAS = "anuario_pruebas"


def _parametros(configuracion: Configuracion, base: str | None = None) -> dict[str, object]:
    parametros = dict(configuracion.parametros_postgres)
    if base is not None:
        parametros["dbname"] = base
    return parametros


@pytest.fixture(scope="session")
def configuracion_bd() -> Configuracion:
    """Configuración del entorno, sin leer el .env del proyecto."""
    return Configuracion(entorno="pruebas", nivel_log="WARNING", _env_file=None)


@pytest.fixture(scope="session")
def configuracion_pruebas(configuracion_bd: Configuracion) -> Iterator[Configuracion]:
    """Base de datos desechable con el esquema migrado."""
    try:
        with psycopg.connect(
            **_parametros(configuracion_bd, "postgres"), connect_timeout=3, autocommit=True
        ) as administracion:
            administracion.execute(f'DROP DATABASE IF EXISTS "{NOMBRE_BD_PRUEBAS}" WITH (FORCE)')
            administracion.execute(f'CREATE DATABASE "{NOMBRE_BD_PRUEBAS}"')
    except (psycopg.Error, OSError) as exc:
        pytest.skip(f"PostgreSQL no disponible (docker compose up -d postgres): {exc}")

    configuracion = Configuracion(
        entorno="pruebas",
        nivel_log="WARNING",
        postgres_bd=NOMBRE_BD_PRUEBAS,
        _env_file=None,
    )
    aplicar_migraciones(configuracion)

    yield configuracion

    try:
        with psycopg.connect(
            **_parametros(configuracion_bd, "postgres"), connect_timeout=3, autocommit=True
        ) as administracion:
            administracion.execute(f'DROP DATABASE IF EXISTS "{NOMBRE_BD_PRUEBAS}" WITH (FORCE)')
    except (psycopg.Error, OSError):
        pass


@pytest.fixture(scope="session")
def configuracion_basex(configuracion_bd: Configuracion) -> Configuracion:
    """Configuración de BaseX apuntando a una base desechable."""
    return Configuracion(
        entorno="pruebas",
        nivel_log="WARNING",
        basex_bd=NOMBRE_BD_BASEX_PRUEBAS,
        basex_timeout=1,
        basex_reintentos=1,
        _env_file=None,
    )


@pytest.fixture(scope="session")
def adaptador_basex(configuracion_basex: Configuracion) -> Iterator[AdaptadorBaseX]:
    """Adaptador conectado a una base XML limpia que se borra al terminar."""
    adaptador = AdaptadorBaseX(configuracion_basex)
    try:
        asyncio.run(adaptador.asegurar_base())
        asyncio.run(adaptador.eliminar_base())
        asyncio.run(adaptador.asegurar_base())
    except ServicioNoDisponibleException as exc:
        pytest.skip(f"BaseX no disponible (docker compose up -d basex): {exc}")

    yield adaptador

    with contextlib.suppress(ServicioNoDisponibleException):
        asyncio.run(adaptador.eliminar_base())


@pytest.fixture
def conexion(configuracion_pruebas: Configuracion) -> Iterator[psycopg.Connection]:
    """Conexión con el tipo compuesto registrado; cada prueba se deshace al final."""
    with psycopg.connect(**_parametros(configuracion_pruebas), connect_timeout=3) as conexion_bd:
        assert registrar_tipos(conexion_bd)
        yield conexion_bd
        conexion_bd.rollback()
