"""Pruebas de contrato del CRUD de magia (R3-20).

El router usa el servicio real con repositorios en memoria: no se abre ninguna
conexión con PostgreSQL ni con BaseX. El complemento de ejemplo tiene revisión
1 y pertenece a `ID_PERSONAJE`.
"""

from __future__ import annotations

import asyncio
from uuid import uuid4

from app.routers.personajes import CABECERA_ETAG
from fastapi.testclient import TestClient

from tests.fixtures.personajes import ID_PERSONAJE
from tests.fixtures.repositorios import RepositorioComplementosMemoria

RUTA = f"/api/v1/personajes/{ID_PERSONAJE}/magia"


def _sin_complemento(repositorio: RepositorioComplementosMemoria) -> None:
    """Deja la ficha de ejemplo sin documento XML."""
    asyncio.run(repositorio.eliminar(ID_PERSONAJE))


def test_consulta_devuelve_el_complemento_y_su_revision(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.get(RUTA)

    assert respuesta.status_code == 200
    assert respuesta.json() == {
        "patronus": "Ciervo",
        "varitas": ["Acebo y pluma de fénix"],
        "historia": "Hijo de Lily y James Potter.",
        "revision": 1,
    }
    assert respuesta.headers[CABECERA_ETAG] == '"1"'


def test_consulta_sin_complemento_no_es_una_ficha_inexistente(
    cliente_con_personajes: TestClient,
    repositorio_complementos: RepositorioComplementosMemoria,
) -> None:
    _sin_complemento(repositorio_complementos)

    respuesta = cliente_con_personajes.get(RUTA)

    assert respuesta.status_code == 404
    assert respuesta.json()["error"] == "COMPLEMENTO_XML_NO_ENCONTRADO"
    assert cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").status_code == 200


def test_consulta_de_ficha_inexistente_devuelve_personaje_no_encontrado(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.get(f"/api/v1/personajes/{uuid4()}/magia")

    assert respuesta.status_code == 404
    assert respuesta.json()["error"] == "PERSONAJE_NO_ENCONTRADO"


def test_put_crea_el_complemento_con_201_y_revision_1(
    cliente_con_personajes: TestClient,
    repositorio_complementos: RepositorioComplementosMemoria,
) -> None:
    _sin_complemento(repositorio_complementos)

    respuesta = cliente_con_personajes.put(
        RUTA,
        json={"patronus": "Fénix", "varitas": ["Saúco"], "historia": "Renació."},
    )

    assert respuesta.status_code == 201
    assert respuesta.json()["revision"] == 1
    assert respuesta.json()["varitas"] == ["Saúco"]
    assert respuesta.headers[CABECERA_ETAG] == '"1"'
    assert respuesta.headers["Location"] == RUTA
    assert cliente_con_personajes.get(RUTA).json()["patronus"] == "Fénix"


def test_put_reemplaza_los_tres_campos_y_sube_la_revision(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.put(
        RUTA,
        json={"patronus": "Nutria", "varitas": [], "historia": "Historia nueva."},
    )

    assert respuesta.status_code == 200
    assert respuesta.json() == {
        "patronus": "Nutria",
        "varitas": [],
        "historia": "Historia nueva.",
        "revision": 2,
    }
    assert respuesta.headers[CABECERA_ETAG] == '"2"'


def test_put_con_if_match_desactualizado_devuelve_409(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.put(
        RUTA,
        json={"patronus": "Nutria", "historia": "No debe guardarse."},
        headers={"If-Match": '"7"'},
    )

    assert respuesta.status_code == 409
    assert respuesta.json()["error"] == "CONFLICTO_DATOS"
    assert cliente_con_personajes.get(RUTA).json()["patronus"] == "Ciervo"


def test_put_con_if_match_sobre_ficha_sin_complemento_devuelve_409(
    cliente_con_personajes: TestClient,
    repositorio_complementos: RepositorioComplementosMemoria,
) -> None:
    _sin_complemento(repositorio_complementos)

    respuesta = cliente_con_personajes.put(
        RUTA,
        json={"patronus": "Fénix", "historia": "Renació."},
        headers={"If-Match": '"1"'},
    )

    assert respuesta.status_code == 409
    assert cliente_con_personajes.get(RUTA).status_code == 404


def test_patch_cambia_solo_lo_enviado(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.patch(RUTA, json={"varitas": ["Espino", "Sauce"]})

    assert respuesta.status_code == 200
    cuerpo = respuesta.json()
    assert cuerpo["varitas"] == ["Espino", "Sauce"]
    assert cuerpo["patronus"] == "Ciervo"
    assert cuerpo["historia"] == "Hijo de Lily y James Potter."
    assert cuerpo["revision"] == 2
    assert respuesta.headers[CABECERA_ETAG] == '"2"'


def test_patch_con_lista_vacia_deja_la_ficha_sin_varitas(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.patch(RUTA, json={"varitas": []})

    assert respuesta.status_code == 200
    assert respuesta.json()["varitas"] == []
    assert cliente_con_personajes.get(RUTA).json()["varitas"] == []


def test_patch_rechaza_null_explicito_y_cuerpo_vacio(
    cliente_con_personajes: TestClient,
) -> None:
    nulo = cliente_con_personajes.patch(RUTA, json={"patronus": None})
    vacio = cliente_con_personajes.patch(RUTA, json={})

    assert nulo.status_code == 400
    assert nulo.json()["error"] == "DATOS_INVALIDOS"
    assert vacio.status_code == 400
    assert vacio.json()["error"] == "DATOS_INVALIDOS"
    assert cliente_con_personajes.get(RUTA).json()["revision"] == 1


def test_patch_con_if_match_desactualizado_devuelve_409(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.patch(
        RUTA, json={"historia": "No debe guardarse."}, headers={"If-Match": '"4"'}
    )

    assert respuesta.status_code == 409
    assert respuesta.json()["error"] == "CONFLICTO_DATOS"
    assert cliente_con_personajes.get(RUTA).json()["historia"] == "Hijo de Lily y James Potter."


def test_put_y_patch_validan_longitudes_y_campos(cliente_con_personajes: TestClient) -> None:
    sin_patronus = cliente_con_personajes.put(RUTA, json={"historia": "Solo historia."})
    patronus_vacio = cliente_con_personajes.put(
        RUTA, json={"patronus": "", "historia": "Historia."}
    )
    varita_larga = cliente_con_personajes.patch(RUTA, json={"varitas": ["x" * 301]})
    campo_ajeno = cliente_con_personajes.patch(RUTA, json={"alma": "partida"})

    assert sin_patronus.status_code == 422
    assert patronus_vacio.status_code == 422
    assert varita_larga.status_code == 422
    assert campo_ajeno.status_code == 422


def test_borrar_la_magia_es_idempotente_y_conserva_la_ficha(
    cliente_con_personajes: TestClient,
) -> None:
    primera = cliente_con_personajes.delete(RUTA)
    segunda = cliente_con_personajes.delete(RUTA)

    assert primera.status_code == 204
    assert primera.content == b""
    assert segunda.status_code == 204
    assert cliente_con_personajes.get(RUTA).status_code == 404
    ficha = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}")
    assert ficha.status_code == 200
    assert ficha.json()["magia"] is None
    assert ficha.json()["nombre"] == "Harry Potter"


def test_openapi_publica_las_rutas_de_magia(cliente_con_personajes: TestClient) -> None:
    rutas = cliente_con_personajes.get("/openapi.json").json()["paths"]

    assert set(rutas["/api/v1/personajes/{identificador}/magia"]) == {
        "get",
        "put",
        "patch",
        "delete",
    }
