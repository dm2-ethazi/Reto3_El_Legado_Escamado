"""Pruebas de contrato de los endpoints de personajes.

El router usa el servicio real con repositorios en memoria: no se abre ninguna
conexión con PostgreSQL ni con BaseX.
"""

from __future__ import annotations

import asyncio
from uuid import uuid4

from app.routers.personajes import CABECERA_ETAG
from fastapi.testclient import TestClient

from tests.fixtures.personajes import ID_PERSONAJE
from tests.fixtures.repositorios import RepositorioComplementosMemoria


def test_listado_devuelve_paginacion_y_resumen(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.get("/api/v1/personajes")

    assert respuesta.status_code == 200
    cuerpo = respuesta.json()
    assert set(cuerpo) == {"items", "page", "size", "total", "total_pages"}
    assert cuerpo["page"] == 1
    assert cuerpo["size"] == 20
    assert cuerpo["total"] == 1
    assert cuerpo["total_pages"] == 1
    item = cuerpo["items"][0]
    assert item["id"] == str(ID_PERSONAJE)
    assert item["casa"] == "Gryffindor"
    assert item["version"] == 1
    assert "descripcion" not in item


def test_listado_filtra_por_nombre_casa_rol_y_especie(
    cliente_con_personajes: TestClient,
) -> None:
    assert cliente_con_personajes.get("/api/v1/personajes?q=harry").json()["total"] == 1
    assert cliente_con_personajes.get("/api/v1/personajes?q=zzz").json()["total"] == 0
    assert cliente_con_personajes.get("/api/v1/personajes?casa=Gryffindor").json()["total"] == 1
    assert cliente_con_personajes.get("/api/v1/personajes?rol=estudiante").json()["total"] == 1
    assert cliente_con_personajes.get("/api/v1/personajes?especie=HUMANO").json()["total"] == 1


def test_listado_rechaza_casa_y_paginacion_invalidas(
    cliente_con_personajes: TestClient,
) -> None:
    casa = cliente_con_personajes.get("/api/v1/personajes?casa=Durmstrang")
    pagina = cliente_con_personajes.get("/api/v1/personajes?page=0")
    tamano = cliente_con_personajes.get("/api/v1/personajes?size=101")

    assert casa.status_code == 422
    assert pagina.status_code == 422
    assert tamano.status_code == 422
    assert casa.json()["error"] == "ERROR_VALIDACION"


def test_ficha_completa_combina_postgresql_y_basex(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}")

    assert respuesta.status_code == 200
    cuerpo = respuesta.json()
    assert cuerpo["id"] == str(ID_PERSONAJE)
    assert cuerpo["magia"] == {
        "patronus": "Ciervo",
        "varitas": ["Acebo y pluma de fénix"],
        "historia": "Hijo de Lily y James Potter.",
        "revision": 1,
    }
    assert cuerpo["multimedia"] == {"imagenes": [], "videos": []}
    assert cuerpo["ubicacion_muggle"] == {
        "latitud": "51.507351",
        "longitud": "-0.127758",
        "nombre_lugar": "Londres",
    }
    assert cuerpo["nacionalidad"] == ["británica"]


def test_ficha_completa_sin_complemento_devuelve_magia_nula(
    cliente_con_personajes: TestClient,
    repositorio_complementos: RepositorioComplementosMemoria,
) -> None:
    asyncio.run(repositorio_complementos.eliminar(ID_PERSONAJE))

    respuesta = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}")

    assert respuesta.status_code == 200
    assert respuesta.json()["magia"] is None


def test_ficha_inexistente_devuelve_404_homogeneo(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.get(f"/api/v1/personajes/{uuid4()}")

    assert respuesta.status_code == 404
    cuerpo = respuesta.json()
    assert cuerpo["error"] == "PERSONAJE_NO_ENCONTRADO"
    assert cuerpo["status"] == 404
    assert cuerpo["request_id"] == respuesta.headers["X-Request-ID"]


def test_identificador_no_uuid_devuelve_422(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.get("/api/v1/personajes/no-es-un-uuid")

    assert respuesta.status_code == 422
    assert respuesta.json()["error"] == "ERROR_VALIDACION"


def test_openapi_publica_las_rutas_de_personajes(
    cliente_con_personajes: TestClient,
) -> None:
    esquema = cliente_con_personajes.get("/openapi.json").json()

    assert "/api/v1/personajes" in esquema["paths"]
    assert "/api/v1/personajes/{identificador}" in esquema["paths"]
    assert esquema["paths"]["/api/v1/personajes"]["get"]["tags"] == ["Personajes"]


def test_openapi_publica_las_mutaciones(cliente_con_personajes: TestClient) -> None:
    rutas = cliente_con_personajes.get("/openapi.json").json()["paths"]

    assert set(rutas["/api/v1/personajes"]) == {"get", "post"}
    assert set(rutas["/api/v1/personajes/{identificador}"]) == {"get", "put", "patch", "delete"}
    assert "put" in rutas["/api/v1/personajes/{identificador}/ubicacion"]


def test_listado_busca_en_alias_y_sin_tildes(cliente_con_personajes: TestClient) -> None:
    por_nombre = cliente_con_personajes.get("/api/v1/personajes", params={"q": "HARRY"})
    por_alias = cliente_con_personajes.get("/api/v1/personajes", params={"q": "nino"})
    filtrado = cliente_con_personajes.get(
        "/api/v1/personajes", params={"alias": "el nino que vivio"}
    )
    ajeno = cliente_con_personajes.get("/api/v1/personajes", params={"alias": "el elegido"})

    assert por_nombre.json()["total"] == 1
    assert por_alias.json()["total"] == 1
    assert filtrado.json()["items"][0]["id"] == str(ID_PERSONAJE)
    assert ajeno.json()["total"] == 0


def test_alta_devuelve_201_location_etag_y_ficha(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.post(
        "/api/v1/personajes",
        json={"nombre": "Luna Lovegood", "casa": "Ravenclaw", "alias": ["Loony"]},
    )

    assert respuesta.status_code == 201
    cuerpo = respuesta.json()
    assert cuerpo["slug"] == "luna-lovegood"
    assert cuerpo["alias"] == ["Loony"]
    assert cuerpo["version"] == 1
    assert cuerpo["magia"] is None
    assert respuesta.headers["Location"] == f"/api/v1/personajes/{cuerpo['id']}"
    assert respuesta.headers[CABECERA_ETAG] == '"1"'


def test_alta_sin_nombre_devuelve_422(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.post("/api/v1/personajes", json={"casa": "Gryffindor"})

    assert respuesta.status_code == 422
    assert respuesta.json()["error"] == "ERROR_VALIDACION"


def test_parchear_cambia_solo_los_campos_enviados(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.patch(
        f"/api/v1/personajes/{ID_PERSONAJE}", json={"rol": "Profesor"}
    )

    assert respuesta.status_code == 200
    cuerpo = respuesta.json()
    assert cuerpo["rol"] == "Profesor"
    assert cuerpo["especie"] == "Humano"
    assert cuerpo["version"] == 2
    assert respuesta.headers[CABECERA_ETAG] == '"2"'


def test_parchear_con_if_match_desactualizado_devuelve_409(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.patch(
        f"/api/v1/personajes/{ID_PERSONAJE}",
        json={"rol": "Profesor"},
        headers={"If-Match": '"99"'},
    )

    assert respuesta.status_code == 409
    assert respuesta.json()["error"] == "CONFLICTO_DATOS"


def test_if_match_mal_formada_devuelve_400(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.patch(
        f"/api/v1/personajes/{ID_PERSONAJE}",
        json={"rol": "Profesor"},
        headers={"If-Match": "la-version"},
    )

    assert respuesta.status_code == 400
    assert respuesta.json()["error"] == "DATOS_INVALIDOS"


def test_reemplazo_limpia_los_campos_ausentes(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.put(
        f"/api/v1/personajes/{ID_PERSONAJE}", json={"nombre": "Harry Potter"}
    )

    assert respuesta.status_code == 200
    cuerpo = respuesta.json()
    assert cuerpo["casa"] is None
    assert cuerpo["especie"] is None
    assert cuerpo["alias"] == []


def test_guardar_y_borrar_ubicacion(cliente_con_personajes: TestClient) -> None:
    guardada = cliente_con_personajes.put(
        f"/api/v1/personajes/{ID_PERSONAJE}/ubicacion",
        json={"latitud": "40.416775", "longitud": "-3.703790", "nombre_lugar": "Madrid"},
    )
    borrada = cliente_con_personajes.put(
        f"/api/v1/personajes/{ID_PERSONAJE}/ubicacion",
        content=b"null",
        headers={"Content-Type": "application/json"},
    )

    assert guardada.status_code == 200
    assert guardada.json()["ubicacion_muggle"]["nombre_lugar"] == "Madrid"
    assert borrada.status_code == 200
    assert borrada.json()["ubicacion_muggle"] is None


def test_eliminar_devuelve_204_y_despues_404(cliente_con_personajes: TestClient) -> None:
    borrado = cliente_con_personajes.delete(f"/api/v1/personajes/{ID_PERSONAJE}")
    consulta = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}")

    assert borrado.status_code == 204
    assert borrado.content == b""
    assert consulta.status_code == 404


def test_eliminar_inexistente_devuelve_404(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.delete(f"/api/v1/personajes/{uuid4()}")

    assert respuesta.status_code == 404
    assert respuesta.json()["error"] == "PERSONAJE_NO_ENCONTRADO"
