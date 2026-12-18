"""Fixtures compartidas por las pruebas de la API."""

from __future__ import annotations

from collections.abc import Iterator
from pathlib import Path

import pytest
from app.core.config import Configuracion
from app.main import crear_aplicacion
from app.repositories.almacen import AlmacenLocal
from app.services.multimedia import ServicioMultimedia
from app.services.personajes import ServicioPersonajes
from fastapi.testclient import TestClient

from tests.fixtures.personajes import complemento_de_ejemplo, personaje_de_ejemplo
from tests.fixtures.repositorios import (
    RepositorioComplementosMemoria,
    RepositorioMultimediaMemoria,
    RepositorioPersonajesMemoria,
)
from tests.fixtures.servicio_salud import ServicioSaludFalso


@pytest.fixture
def configuracion(tmp_path: Path) -> Configuracion:
    """Configuración aislada que no lee el .env del proyecto."""
    return Configuracion(
        entorno="pruebas",
        nivel_log="WARNING",
        log_archivo=tmp_path / "api.log",
        _env_file=None,
    )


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
def repositorio_multimedia() -> RepositorioMultimediaMemoria:
    """Repositorio en memoria de medios, vacío al empezar cada prueba."""
    return RepositorioMultimediaMemoria()


@pytest.fixture
def almacen_medios(tmp_path: Path) -> AlmacenLocal:
    """Almacén local en un directorio temporal que se borra al terminar."""
    return AlmacenLocal(tmp_path)


@pytest.fixture
def servicio_personajes(
    repositorio_personajes: RepositorioPersonajesMemoria,
    repositorio_complementos: RepositorioComplementosMemoria,
    repositorio_multimedia: RepositorioMultimediaMemoria,
) -> ServicioPersonajes:
    """Servicio real con repositorios sustituidos por dobles."""
    return ServicioPersonajes(
        repositorio_personajes, repositorio_complementos, repositorio_multimedia
    )


@pytest.fixture
def servicio_multimedia(
    repositorio_personajes: RepositorioPersonajesMemoria,
    repositorio_multimedia: RepositorioMultimediaMemoria,
    almacen_medios: AlmacenLocal,
) -> ServicioMultimedia:
    """Servicio real de medios con dobles y un almacén temporal."""
    return ServicioMultimedia(repositorio_personajes, repositorio_multimedia, almacen_medios)


@pytest.fixture
def cliente_con_personajes(
    cliente: TestClient,
    servicio_personajes: ServicioPersonajes,
    servicio_multimedia: ServicioMultimedia,
) -> TestClient:
    """Cliente HTTP cuyos routers usan los dobles en memoria."""
    cliente.app.state.servicio_personajes = servicio_personajes
    cliente.app.state.servicio_multimedia = servicio_multimedia
    return cliente
