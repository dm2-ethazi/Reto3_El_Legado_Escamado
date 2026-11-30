"""Pruebas del contrato base: salud, errores homogéneos y OpenAPI."""

from __future__ import annotations

from uuid import UUID

from app.core.exceptions import PersonajeNoEncontradoException
from app.core.handlers import registrar_manejadores_excepciones
from app.middleware.request_id import MiddlewareIdentificadorPeticion
from fastapi import FastAPI
from fastapi.testclient import TestClient

from tests.fixtures.servicio_salud import ServicioSaludFalso


def test_health_devuelve_contrato_completo(cliente: TestClient) -> None:
    respuesta = cliente.get("/api/v1/health")

    assert respuesta.status_code == 200
    cuerpo = respuesta.json()
    assert set(cuerpo) == {"estado", "version", "entorno", "marca_tiempo", "servicios"}
    assert cuerpo["estado"] == "disponible"
    assert cuerpo["version"] == "0.1.0"
    assert [servicio["nombre"] for servicio in cuerpo["servicios"]] == ["postgresql", "basex"]
    assert UUID(respuesta.headers["X-Request-ID"])


def test_health_devuelve_503_si_un_servicio_falla(cliente: TestClient) -> None:
    cliente.app.state.servicio_salud = ServicioSaludFalso(estado="degradado")

    respuesta = cliente.get("/api/v1/health")

    assert respuesta.status_code == 503
    assert respuesta.json()["estado"] == "degradado"


def test_error_homogeneo_en_ruta_inexistente(cliente: TestClient) -> None:
    respuesta = cliente.get("/api/v1/ruta-inexistente")

    assert respuesta.status_code == 404
    cuerpo = respuesta.json()
    assert set(cuerpo) == {"status", "error", "message", "request_id"}
    assert cuerpo["status"] == 404
    assert cuerpo["error"] == "RECURSO_NO_ENCONTRADO"
    assert cuerpo["request_id"] == respuesta.headers["X-Request-ID"]


def test_excepcion_de_dominio_se_traduce_al_contrato() -> None:
    aplicacion = FastAPI()
    aplicacion.add_middleware(MiddlewareIdentificadorPeticion)
    registrar_manejadores_excepciones(aplicacion)

    @aplicacion.get("/fallo")
    async def fallo() -> None:
        raise PersonajeNoEncontradoException()

    with TestClient(aplicacion) as cliente:
        respuesta = cliente.get("/fallo")

    assert respuesta.status_code == 404
    assert respuesta.json()["error"] == "PERSONAJE_NO_ENCONTRADO"


def test_identificador_de_peticion_entrante_se_respeta(cliente: TestClient) -> None:
    identificador = "3f2a1c4b-5d6e-4f70-8a9b-0c1d2e3f4a5b"

    respuesta = cliente.get("/api/v1/health", headers={"X-Request-ID": identificador})

    assert respuesta.headers["X-Request-ID"] == identificador


def test_documentacion_openapi_disponible(cliente: TestClient) -> None:
    esquema = cliente.get("/openapi.json")
    documentos = cliente.get("/docs")

    assert esquema.status_code == 200
    assert "/api/v1/health" in esquema.json()["paths"]
    assert documentos.status_code == 200
    assert "text/html" in documentos.headers["content-type"]


def test_swagger_ui_carga_con_sus_opciones(cliente: TestClient) -> None:
    respuesta = cliente.get("/docs")

    assert respuesta.status_code == 200
    assert "swagger-ui" in respuesta.text
    assert "persistAuthorization" in respuesta.text
    assert "/openapi.json" in respuesta.text


def test_redoc_disponible(cliente: TestClient) -> None:
    respuesta = cliente.get("/redoc")

    assert respuesta.status_code == 200
    assert "redoc" in respuesta.text
    assert "/openapi.json" in respuesta.text
