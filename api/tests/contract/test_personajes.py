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
    assert cliente_con_personajes.get("/api/v1/personajes?nombre=harry").json()["total"] == 1
    assert cliente_con_personajes.get("/api/v1/personajes?nombre=zzz").json()["total"] == 0
    assert cliente_con_personajes.get("/api/v1/personajes?alias=nino").json()["total"] == 1
    assert cliente_con_personajes.get("/api/v1/personajes?alias=zzz").json()["total"] == 0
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
        "actualizada_en": None,
        "origen": None,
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

    parametros = esquema["paths"]["/api/v1/personajes"]["get"]["parameters"]

    assert [parametro["name"] for parametro in parametros] == [
        "nombre",
        "casa",
        "rol",
        "especie",
        "alias",
        "page",
        "size",
    ]
    assert "parcial" in parametros[0]["description"]
    assert "parcial" in parametros[4]["description"]


def test_openapi_publica_las_mutaciones(cliente_con_personajes: TestClient) -> None:
    rutas = cliente_con_personajes.get("/openapi.json").json()["paths"]

    assert set(rutas["/api/v1/personajes"]) == {"get", "post"}
    assert set(rutas["/api/v1/personajes/{identificador}"]) == {"get", "put", "patch", "delete"}
    assert "put" in rutas["/api/v1/personajes/{identificador}/ubicacion"]


def test_listado_busca_en_alias_y_sin_tildes(cliente_con_personajes: TestClient) -> None:
    por_nombre = cliente_con_personajes.get("/api/v1/personajes", params={"nombre": "HARRY"})
    por_alias = cliente_con_personajes.get("/api/v1/personajes", params={"alias": "nino"})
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
    ubicacion = guardada.json()["ubicacion_muggle"]
    assert ubicacion["nombre_lugar"] == "Madrid"
    assert ubicacion["origen"] == "local"
    assert ubicacion["actualizada_en"] is not None
    assert borrada.status_code == 200
    assert borrada.json()["ubicacion_muggle"] is None


def test_una_ubicacion_fuera_de_rango_se_rechaza(cliente_con_personajes: TestClient) -> None:
    latitud = cliente_con_personajes.put(
        f"/api/v1/personajes/{ID_PERSONAJE}/ubicacion",
        json={"latitud": "90.000001", "longitud": "0", "nombre_lugar": "Polos"},
    )
    longitud = cliente_con_personajes.put(
        f"/api/v1/personajes/{ID_PERSONAJE}/ubicacion",
        json={"latitud": "0", "longitud": "-180.000001", "nombre_lugar": "Antimeridiano"},
    )
    sin_nombre = cliente_con_personajes.put(
        f"/api/v1/personajes/{ID_PERSONAJE}/ubicacion",
        json={"latitud": "40", "longitud": "-3", "nombre_lugar": "   "},
    )

    assert latitud.status_code == 422
    assert longitud.status_code == 422
    assert sin_nombre.status_code == 422
    assert latitud.json()["error"] == "ERROR_VALIDACION"
    assert (
        cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()["ubicacion_muggle"][
            "nombre_lugar"
        ]
        == "Londres"
    )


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


def test_paginacion_con_varios_personajes(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes
    ruta = "/api/v1/personajes"

    for nombre in (
        "Albus Dumbledore",
        "Luna Lovegood",
        "Minerva McGonagall",
    ):
        respuesta = cliente.post(ruta, json={"nombre": nombre})
        assert respuesta.status_code == 201

    primera = cliente.get(ruta, params={"page": 1, "size": 2})
    segunda = cliente.get(ruta, params={"page": 2, "size": 2})
    tercera = cliente.get(ruta, params={"page": 3, "size": 2})

    assert primera.status_code == 200
    assert segunda.status_code == 200
    assert tercera.status_code == 200

    pagina_1 = primera.json()
    pagina_2 = segunda.json()
    pagina_3 = tercera.json()

    assert pagina_1["total"] == 4
    assert pagina_1["total_pages"] == 2
    assert pagina_1["page"] == 1
    assert pagina_1["size"] == 2

    assert pagina_2["total"] == 4
    assert pagina_2["page"] == 2

    assert len(pagina_1["items"]) == 2
    assert len(pagina_2["items"]) == 2
    assert pagina_3["items"] == []
    assert pagina_3["total"] == 4

    nombres = [item["nombre"] for item in pagina_1["items"] + pagina_2["items"]]

    assert nombres == [
        "Albus Dumbledore",
        "Harry Potter",
        "Luna Lovegood",
        "Minerva McGonagall",
    ]

    ids = {item["id"] for item in pagina_1["items"] + pagina_2["items"]}

    assert len(ids) == 4


def test_listado_combina_filtros(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes
    ruta = "/api/v1/personajes"

    alta = cliente.post(
        ruta,
        json={
            "nombre": "Alumno de prueba",
            "casa": "Ravenclaw",
            "rol": "Estudiante",
            "especie": "Humano",
            "alias": ["Niño de prueba"],
        },
    )

    assert alta.status_code == 201

    respuesta = cliente.get(
        ruta,
        params={
            "alias": "nino",
            "casa": "Gryffindor",
            "rol": "estudiante",
            "especie": "HUMANO",
        },
    )

    assert respuesta.status_code == 200

    cuerpo = respuesta.json()

    assert cuerpo["total"] == 1
    assert len(cuerpo["items"]) == 1
    assert cuerpo["items"][0]["id"] == str(ID_PERSONAJE)

    vacia = cliente.get(
        ruta,
        params={
            "alias": "nino",
            "casa": "Gryffindor",
            "rol": "Profesor",
        },
    )

    assert vacia.status_code == 200
    assert vacia.json()["total"] == 0
    assert vacia.json()["items"] == []


def test_patch_conserva_los_datos_no_modificados(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes
    ruta = f"/api/v1/personajes/{ID_PERSONAJE}"

    anterior = cliente.get(ruta)

    assert anterior.status_code == 200

    respuesta = cliente.patch(
        ruta,
        json={"casa": "Ravenclaw"},
        headers={"If-Match": anterior.headers["ETag"]},
    )

    assert respuesta.status_code == 200

    original = anterior.json()
    actualizado = respuesta.json()

    assert actualizado["casa"] == "Ravenclaw"
    assert actualizado["version"] == original["version"] + 1

    campos_conservados = (
        "id",
        "nombre",
        "slug",
        "rol",
        "descripcion",
        "nacimiento",
        "nacimiento_provisional",
        "nacionalidad",
        "nacionalidad_provisional",
        "alias",
        "especie",
        "genero",
        "imagen_url",
        "ubicacion_muggle",
        "magia",
        "multimedia",
    )

    for campo in campos_conservados:
        assert actualizado[campo] == original[campo]

    consulta = cliente.get(ruta)

    assert consulta.status_code == 200
    assert consulta.json()["casa"] == "Ravenclaw"
    assert consulta.headers["ETag"] == respuesta.headers["ETag"]


def test_alta_rechaza_datos_invalidos(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes
    ruta = "/api/v1/personajes"

    casos_invalidos = [
        {"nombre": "Prueba", "casa": "Casa inexistente"},
        {"nombre": "Prueba", "nacimiento": "fecha incorrecta"},
        {"nombre": "Prueba", "nacionalidad": "britanica"},
        {"nombre": "Prueba", "especie": "A" * 61},
        {"nombre": "Prueba", "campo_desconocido": True},
        {"nombre": ""},
    ]

    for datos in casos_invalidos:
        respuesta = cliente.post(ruta, json=datos)

        assert respuesta.status_code == 422

        cuerpo = respuesta.json()

        assert set(cuerpo) == {"status", "error", "message", "request_id"}

        assert cuerpo["status"] == 422
        assert cuerpo["error"] == "ERROR_VALIDACION"
        assert cuerpo["request_id"] == respuesta.headers["X-Request-ID"]

    assert cliente.get(ruta).json()["total"] == 1


def test_patch_permite_borrar_campos_opcionales(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes
    ruta = f"/api/v1/personajes/{ID_PERSONAJE}"

    anterior = cliente.get(ruta)

    assert anterior.status_code == 200
    assert anterior.json()["especie"] == "Humano"

    respuesta = cliente.patch(
        ruta,
        json={
            "especie": None,
            "nacionalidad": [],
        },
        headers={"If-Match": anterior.headers["ETag"]},
    )

    assert respuesta.status_code == 200

    cuerpo = respuesta.json()

    assert cuerpo["especie"] is None
    assert cuerpo["nacionalidad"] == []
    assert cuerpo["nombre"] == anterior.json()["nombre"]
    assert cuerpo["alias"] == anterior.json()["alias"]

    consulta = cliente.get(ruta)

    assert consulta.status_code == 200
    assert consulta.json()["especie"] is None
    assert consulta.json()["nacionalidad"] == []


def test_conflicto_de_version_no_modifica_personaje(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes
    ruta = f"/api/v1/personajes/{ID_PERSONAJE}"

    anterior = cliente.get(ruta)

    assert anterior.status_code == 200

    respuesta = cliente.patch(
        ruta,
        json={"casa": "Slytherin"},
        headers={"If-Match": '"999"'},
    )

    assert respuesta.status_code == 409

    cuerpo = respuesta.json()

    assert cuerpo["status"] == 409
    assert cuerpo["error"] == "CONFLICTO_DATOS"
    assert cuerpo["request_id"] == respuesta.headers["X-Request-ID"]

    posterior = cliente.get(ruta)

    assert posterior.status_code == 200
    assert posterior.json() == anterior.json()
    assert posterior.headers["ETag"] == anterior.headers["ETag"]


def test_ubicacion_rechaza_datos_invalidos(
    cliente_con_personajes: TestClient,
) -> None:
    cliente = cliente_con_personajes
    ruta = f"/api/v1/personajes/{ID_PERSONAJE}"

    anterior = cliente.get(ruta)

    assert anterior.status_code == 200

    casos_invalidos = [
        {
            "nombre_lugar": "Prueba",
            "latitud": 91,
            "longitud": 10,
        },
        {
            "nombre_lugar": "Prueba",
            "latitud": 10,
            "longitud": 181,
        },
        {
            "nombre_lugar": "",
            "latitud": 10,
            "longitud": 10,
        },
        {
            "nombre_lugar": "Prueba",
            "latitud": "incorrecta",
            "longitud": 10,
        },
    ]

    for datos in casos_invalidos:
        respuesta = cliente.put(
            f"{ruta}/ubicacion",
            json=datos,
        )

        assert respuesta.status_code == 422
        assert respuesta.json()["error"] == "ERROR_VALIDACION"

    posterior = cliente.get(ruta)

    assert posterior.status_code == 200
    assert posterior.json() == anterior.json()
