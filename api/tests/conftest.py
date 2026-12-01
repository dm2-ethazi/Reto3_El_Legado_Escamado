"""Fixtures compartidas por las pruebas de la API."""

from __future__ import annotations

from collections.abc import Iterator

import pytest
from app.core.config import Configuracion
from app.main import crear_aplicacion
from app.services.personajes import ServicioPersonajes
from fastapi.testclient import TestClient

from tests.fixtures.personajes import complemento_de_ejemplo, personaje_de_ejemplo
from tests.fixtures.repositorios import (
    RepositorioComplementosMemoria,
    RepositorioPersonajesMemoria,
)
from tests.fixtures.servicio_salud import ServicioSaludFalso


@pytest.fixture
def configuracion() -> Configuracion:
    """Configuración aislada que no lee el .env del proyecto."""
    return Configuracion(entorno="pruebas", nivel_log="WARNING", _env_file=None)


@pytest.fixture
def cliente(configuracion: Configuracion) -> Iterator[TestClient]:
    """Cliente HTTP con el servicio de salud sustituido por un doble."""
    aplicacion = crear_aplicacion(configuracion)
    with TestClient(aplicacion) as cliente_prueba:
        cliente_prueba.app.state.servicio_salud = ServicioSaludFalso()
        yield cliente_prueba


@pytest.fixture
def repositorio_personajes() -> RepositorioPersonajesMemoria:
    """Repositorio en memoria con una ficha de ejemplo."""
    return RepositorioPersonajesMemoria([personaje_de_ejemplo()])


@pytest.fixture
def repositorio_complementos() -> RepositorioComplementosMemoria:
    """Repositorio en memoria con el complemento de la misma ficha."""
    return RepositorioComplementosMemoria([complemento_de_ejemplo()])


@pytest.fixture
def servicio_personajes(
    repositorio_personajes: RepositorioPersonajesMemoria,
    repositorio_complementos: RepositorioComplementosMemoria,
) -> ServicioPersonajes:
    """Servicio real con repositorios sustituidos por dobles."""
    return ServicioPersonajes(repositorio_personajes, repositorio_complementos)


@pytest.fixture
def cliente_con_personajes(
    cliente: TestClient, servicio_personajes: ServicioPersonajes
) -> TestClient:
    """Cliente HTTP cuyo router de personajes usa los dobles en memoria."""
    cliente.app.state.servicio_personajes = servicio_personajes
    return cliente
