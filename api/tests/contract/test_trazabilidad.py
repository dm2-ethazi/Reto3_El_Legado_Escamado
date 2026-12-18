"""Pruebas de trazabilidad y saneamiento de errores HTTP."""

import logging
from collections.abc import Iterator
from io import StringIO
from pathlib import Path
from unittest.mock import AsyncMock
from uuid import UUID, uuid4

import pytest
from app.core.logging import FormateadorContextual, configurar_logging
from fastapi.testclient import TestClient

from tests.fixtures.repositorios import RepositorioPersonajesMemoria


@pytest.fixture
def registro_logs() -> Iterator[StringIO]:
    """Captura los logs utilizando el formateador real."""

    salida = StringIO()
    manejador = logging.StreamHandler(salida)
    manejador.setFormatter(FormateadorContextual())

    logger = logging.getLogger("app")
    nivel_anterior = logger.level

    logger.setLevel(logging.INFO)
    logger.addHandler(manejador)

    try:
        yield salida
    finally:
        logger.removeHandler(manejador)
        logger.setLevel(nivel_anterior)
        manejador.close()


def test_request_id_invalido_se_sustituye(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes

    primera = cliente.get(
        "/api/v1/personajes",
        headers={"X-Request-ID": "identificador-invalido"},
    )

    segunda = cliente.get("/api/v1/personajes")

    assert primera.status_code == 200
    assert segunda.status_code == 200

    id_primera = primera.headers["X-Request-ID"]
    id_segunda = segunda.headers["X-Request-ID"]

    assert str(UUID(id_primera)) == id_primera
    assert str(UUID(id_segunda)) == id_segunda
    assert id_primera != id_segunda


def test_request_id_coincide_con_respuesta_y_logs(
    cliente_con_personajes: TestClient,
    registro_logs: StringIO,
) -> None:
    identificador = str(uuid4())
    ruta = f"/api/v1/personajes/{uuid4()}"

    respuesta = cliente_con_personajes.get(
        ruta,
        headers={"X-Request-ID": identificador},
    )

    assert respuesta.status_code == 404

    cuerpo = respuesta.json()

    assert cuerpo["request_id"] == identificador
    assert respuesta.headers["X-Request-ID"] == identificador

    lineas = registro_logs.getvalue().splitlines()

    assert any(
        f"request_id={identificador}" in linea and f"GET {ruta} -> 404" in linea for linea in lineas
    )

    assert any(
        f"request_id={identificador}" in linea and "PERSONAJE_NO_ENCONTRADO" in linea
        for linea in lineas
    )


def test_error_500_saneado(
    cliente_con_personajes: TestClient,
    repositorio_personajes: RepositorioPersonajesMemoria,
    monkeypatch: pytest.MonkeyPatch,
    registro_logs: StringIO,
) -> None:
    identificador = str(uuid4())
    dato_interno = "INFORMACION_INTERNA_DE_PRUEBA"

    monkeypatch.setattr(
        repositorio_personajes,
        "listar",
        AsyncMock(
            side_effect=RuntimeError(dato_interno),
        ),
    )

    cliente = TestClient(
        cliente_con_personajes.app,
        raise_server_exceptions=False,
    )

    try:
        respuesta = cliente.get(
            "/api/v1/personajes",
            headers={"X-Request-ID": identificador},
        )
    finally:
        cliente.close()

    assert respuesta.status_code == 500

    cuerpo = respuesta.json()

    assert set(cuerpo) == {
        "status",
        "error",
        "message",
        "request_id",
    }

    assert cuerpo["status"] == 500
    assert cuerpo["error"] == "ERROR_INTERNO"
    assert cuerpo["message"] == "Se ha producido un error interno."

    assert dato_interno not in respuesta.text
    assert "Traceback" not in respuesta.text
    assert "RuntimeError" not in respuesta.text

    assert cuerpo["request_id"] == identificador
    assert respuesta.headers.get("X-Request-ID") == identificador

    lineas = registro_logs.getvalue().splitlines()

    assert any(
        f"request_id={identificador}" in linea and "Error no controlado" in linea
        for linea in lineas
    )


def test_logs_se_guardan_en_archivo_con_rotacion(tmp_path: Path) -> None:
    archivo = tmp_path / "logs" / "api.log"
    raiz = logging.getLogger()
    manejadores_anteriores = list(raiz.handlers)
    nivel_anterior = raiz.level

    try:
        configurar_logging("INFO", archivo=archivo, tamano_maximo_bytes=200, copias=2)
        logger = logging.getLogger("app.prueba")
        for numero in range(20):
            logger.info("Linea de prueba %s con relleno para rotar", numero)
        for manejador in list(raiz.handlers):
            manejador.flush()

        contenido = archivo.read_text(encoding="utf-8")
        rotados = sorted(tmp_path.glob("logs/api.log*"))

        assert "Linea de prueba" in contenido
        assert len(rotados) >= 2
    finally:
        for manejador in list(raiz.handlers):
            manejador.close()
        raiz.handlers.clear()
        for manejador in manejadores_anteriores:
            raiz.addHandler(manejador)
        raiz.setLevel(nivel_anterior)
