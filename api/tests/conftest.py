"""Fixtures compartidas por las pruebas de la API."""

from __future__ import annotations

from collections.abc import Iterator

import pytest
from app.core.config import Configuracion
from app.main import crear_aplicacion
from fastapi.testclient import TestClient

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
