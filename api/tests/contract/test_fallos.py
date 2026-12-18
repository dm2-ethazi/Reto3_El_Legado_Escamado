"""Pruebas del contrato HTTP ante fallos de persistencia."""

from unittest.mock import AsyncMock

import pytest
from app.core.exceptions import ServicioNoDisponibleException
from app.repositories.base import traducir_error
from fastapi.testclient import TestClient
from psycopg.errors import UniqueViolation

from tests.fixtures.personajes import ID_PERSONAJE
from tests.fixtures.repositorios import (
    RepositorioComplementosMemoria,
    RepositorioPersonajesMemoria,
)


def test_slug_duplicado_devuelve_409(
    cliente_con_personajes: TestClient,
    repositorio_personajes: RepositorioPersonajesMemoria,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    cliente = cliente_con_personajes
    ruta = "/api/v1/personajes"

    anterior = cliente.get(f"{ruta}/{ID_PERSONAJE}")

    assert anterior.status_code == 200

    fallo = traducir_error(UniqueViolation("Detalle interno de prueba"))

    insertar = AsyncMock(side_effect=fallo)

    monkeypatch.setattr(
        repositorio_personajes,
        "insertar",
        insertar,
    )

    respuesta = cliente.post(
        ruta,
        json={
            "nombre": "Harry Potter",
            "slug": "harry-potter",
        },
    )

    assert respuesta.status_code == 409

    cuerpo = respuesta.json()

    assert cuerpo["status"] == 409
    assert cuerpo["error"] == "CONFLICTO_DATOS"
    assert cuerpo["request_id"] == respuesta.headers["X-Request-ID"]

    assert "Detalle interno de prueba" not in respuesta.text

    insertar.assert_awaited_once()

    assert cliente.get(ruta).json()["total"] == 1
    assert cliente.get(f"{ruta}/{ID_PERSONAJE}").json() == anterior.json()


def test_postgresql_no_disponible_devuelve_503(
    cliente_con_personajes: TestClient,
    repositorio_personajes: RepositorioPersonajesMemoria,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    cliente = cliente_con_personajes
    ruta = "/api/v1/personajes"

    with monkeypatch.context() as contexto:
        contexto.setattr(
            repositorio_personajes,
            "listar",
            AsyncMock(
                side_effect=ServicioNoDisponibleException("No se pudo conectar con PostgreSQL.")
            ),
        )

        respuesta = cliente.get(ruta)

        assert respuesta.status_code == 503

        cuerpo = respuesta.json()

        assert set(cuerpo) == {"status", "error", "message", "request_id"}

        assert cuerpo["status"] == 503
        assert cuerpo["error"] == "SERVICIO_NO_DISPONIBLE"
        assert cuerpo["request_id"] == respuesta.headers["X-Request-ID"]

    recuperada = cliente.get(ruta)

    assert recuperada.status_code == 200
    assert recuperada.json()["total"] == 1


def test_basex_no_disponible_devuelve_503(
    cliente_con_personajes: TestClient,
    repositorio_complementos: RepositorioComplementosMemoria,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    cliente = cliente_con_personajes
    ruta = "/api/v1/personajes"

    with monkeypatch.context() as contexto:
        contexto.setattr(
            repositorio_complementos,
            "obtener",
            AsyncMock(side_effect=ServicioNoDisponibleException("No se pudo conectar con BaseX.")),
        )

        respuesta = cliente.get(f"{ruta}/{ID_PERSONAJE}")

        assert respuesta.status_code == 503

        cuerpo = respuesta.json()

        assert cuerpo["status"] == 503
        assert cuerpo["error"] == "SERVICIO_NO_DISPONIBLE"
        assert cuerpo["request_id"] == respuesta.headers["X-Request-ID"]

        listado = cliente.get(ruta)

        assert listado.status_code == 200
        assert listado.json()["total"] == 1

    recuperada = cliente.get(f"{ruta}/{ID_PERSONAJE}")

    assert recuperada.status_code == 200
    assert recuperada.json()["magia"] is not None
