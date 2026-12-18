"""Pruebas de contrato de la subida y lectura inicial de medios (R3-17).

El router usa el servicio real con repositorios en memoria y un almacén en un
directorio temporal: no se abre ninguna conexión con PostgreSQL.
"""

from __future__ import annotations

import asyncio
from pathlib import Path
from typing import Any
from uuid import uuid4

from app.core.config import Configuracion
from app.main import crear_aplicacion
from app.repositories.almacen import AlmacenLocal
from app.services.multimedia import ServicioMultimedia
from app.services.personajes import ServicioPersonajes
from fastapi.testclient import TestClient

from tests.fixtures.imagenes import jpeg_minimo, png_minimo
from tests.fixtures.personajes import ID_PERSONAJE
from tests.fixtures.repositorios import (
    RepositorioMultimediaMemoria,
    RepositorioPersonajesMemoria,
)
from tests.fixtures.videos import mp4_minimo, webm_minimo


def _subir(
    cliente: TestClient,
    ruta: str,
    contenido: bytes,
    *,
    nombre: str = "retrato.png",
    tipo: str = "image/png",
    campo: str = "archivo",
) -> Any:
    """Envía el archivo como multipart con el tipo declarado indicado."""
    return cliente.post(ruta, files={campo: (nombre, contenido, tipo)})


def test_subir_el_retrato_devuelve_metadatos_y_la_ficha_lo_marca(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        png_minimo(ancho=640, alto=480),
    )

    assert respuesta.status_code == 201
    cuerpo = respuesta.json()
    assert cuerpo["tipo"] == "perfil"
    assert cuerpo["mime"] == "image/png"
    assert cuerpo["bytes"] == len(png_minimo(ancho=640, alto=480))
    assert (cuerpo["ancho"], cuerpo["alto"]) == (640, 480)
    assert respuesta.headers["Location"] == f"/api/v1/multimedia/{cuerpo['id']}"
    assert cuerpo["url"] == f"http://testserver/api/v1/multimedia/{cuerpo['id']}/contenido"

    descarga = cliente_con_personajes.get(cuerpo["url"])

    assert descarga.status_code == 200
    assert descarga.headers["content-type"] == "image/png"
    assert descarga.content == png_minimo(ancho=640, alto=480)

    detalle = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()
    assert [imagen["id"] for imagen in detalle["multimedia"]["imagenes"]] == [cuerpo["id"]]
    assert detalle["multimedia"]["imagenes"][0]["tipo"] == "perfil"
    assert detalle["multimedia"]["imagenes"][0]["url"] == cuerpo["url"]


def test_el_retrato_subido_pasa_a_ser_la_imagen_visible_de_la_ficha(
    cliente_con_personajes: TestClient,
) -> None:
    antes = cliente_con_personajes.get("/api/v1/personajes").json()["items"][0]["imagen_url"]

    retrato = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        png_minimo(),
    ).json()

    listado = cliente_con_personajes.get("/api/v1/personajes").json()["items"][0]
    detalle = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()

    assert antes == "https://potterdb.example/harry.png"
    assert listado["imagen_url"] == retrato["url"]
    assert detalle["imagen_url"] == retrato["url"]

    nuevo = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        png_minimo(ancho=8, alto=8),
    ).json()

    listado = cliente_con_personajes.get("/api/v1/personajes").json()["items"][0]
    detalle = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()

    assert listado["imagen_url"] == nuevo["url"]
    assert detalle["imagen_url"] == nuevo["url"]
    assert nuevo["url"] != retrato["url"]


def test_la_url_publica_configurada_manda_sobre_la_del_servidor(
    servicio_personajes: ServicioPersonajes,
    servicio_multimedia: ServicioMultimedia,
    tmp_path: Path,
) -> None:
    configuracion = Configuracion(
        entorno="pruebas",
        url_publica="https://anuario.example.com/",
        log_archivo=tmp_path / "api.log",
        _env_file=None,
    )
    with TestClient(crear_aplicacion(configuracion)) as cliente:
        cliente.app.state.servicio_personajes = servicio_personajes
        cliente.app.state.servicio_multimedia = servicio_multimedia
        creado = _subir(
            cliente,
            f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
            png_minimo(),
        ).json()
        coleccion = cliente.get(f"/api/v1/personajes/{ID_PERSONAJE}/multimedia").json()
        detalle = cliente.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()

    esperada = f"https://anuario.example.com/api/v1/multimedia/{creado['id']}/contenido"
    assert creado["url"] == esperada
    assert coleccion["imagenes"][0]["url"] == esperada
    assert detalle["multimedia"]["imagenes"][0]["url"] == esperada


def test_la_imagen_adicional_va_a_la_galeria_sin_tocar_el_retrato(
    cliente_con_personajes: TestClient,
) -> None:
    retrato = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        png_minimo(),
    ).json()
    adicional = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/imagenes",
        jpeg_minimo(),
        nombre="galeria.jpg",
        tipo="image/jpeg",
    )

    assert adicional.status_code == 201
    assert adicional.json()["tipo"] == "galeria"

    coleccion = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}/multimedia").json()

    assert [imagen["tipo"] for imagen in coleccion["imagenes"]] == ["perfil", "galeria"]
    assert coleccion["imagenes"][0]["id"] == retrato["id"]
    assert coleccion["imagenes"][1]["url"] == (
        f"http://testserver/api/v1/multimedia/{adicional.json()['id']}/contenido"
    )
    assert coleccion["videos"] == []


def test_sustituir_el_retrato_elimina_el_anterior(
    cliente_con_personajes: TestClient,
) -> None:
    primero = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        png_minimo(),
    ).json()
    segundo = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        jpeg_minimo(),
        nombre="nuevo.jpg",
        tipo="image/jpeg",
    ).json()

    assert primero["id"] != segundo["id"]

    anterior = cliente_con_personajes.get(f"/api/v1/multimedia/{primero['id']}")
    retrato_anterior = cliente_con_personajes.get(f"/api/v1/multimedia/{primero['id']}/contenido")
    detalle = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()

    assert anterior.status_code == 404
    assert anterior.json()["error"] == "MEDIO_NO_ENCONTRADO"
    assert retrato_anterior.status_code == 404
    assert [imagen["id"] for imagen in detalle["multimedia"]["imagenes"]] == [segundo["id"]]


def test_la_descarga_usa_el_mime_real_y_no_el_declarado(
    cliente_con_personajes: TestClient,
) -> None:
    contenido = jpeg_minimo(ancho=30, alto=20)
    creado = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/imagenes",
        contenido,
        nombre="falsa.png",
        tipo="image/png",
    ).json()

    descarga = cliente_con_personajes.get(f"/api/v1/multimedia/{creado['id']}/contenido")

    assert creado["mime"] == "image/jpeg"
    assert descarga.status_code == 200
    assert descarga.headers["content-type"] == "image/jpeg"
    assert descarga.content == contenido
    assert descarga.headers["content-disposition"] == (f'inline; filename="{creado["id"]}.jpg"')

    metadatos = cliente_con_personajes.get(f"/api/v1/multimedia/{creado['id']}").json()

    assert metadatos["mime"] == "image/jpeg"
    assert "ruta" not in metadatos


def test_rechaza_un_archivo_que_no_es_imagen(cliente_con_personajes: TestClient) -> None:
    respuesta = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/imagenes",
        b"esto no es una imagen",
        nombre="notas.txt",
        tipo="text/plain",
    )

    assert respuesta.status_code == 415
    assert respuesta.json()["error"] == "ARCHIVO_INVALIDO"


def test_rechaza_un_archivo_demasiado_grande(
    cliente_con_personajes: TestClient,
    repositorio_personajes: RepositorioPersonajesMemoria,
    repositorio_multimedia: RepositorioMultimediaMemoria,
    almacen_medios: AlmacenLocal,
) -> None:
    cliente_con_personajes.app.state.servicio_multimedia = ServicioMultimedia(
        repositorio_personajes,
        repositorio_multimedia,
        almacen_medios,
        maximo_bytes=8,
    )

    respuesta = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/imagenes",
        png_minimo(),
    )

    assert respuesta.status_code == 413
    assert respuesta.json()["error"] == "ARCHIVO_DEMASIADO_GRANDE"


def test_rechaza_un_video_demasiado_grande(
    cliente_con_personajes: TestClient,
    repositorio_personajes: RepositorioPersonajesMemoria,
    repositorio_multimedia: RepositorioMultimediaMemoria,
    almacen_medios: AlmacenLocal,
) -> None:
    cliente_con_personajes.app.state.servicio_multimedia = ServicioMultimedia(
        repositorio_personajes,
        repositorio_multimedia,
        almacen_medios,
        maximo_video_bytes=16,
    )

    respuesta = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/videos",
        webm_minimo(),
        nombre="clip.webm",
        tipo="video/webm",
    )

    assert respuesta.status_code == 413
    assert respuesta.json()["error"] == "ARCHIVO_DEMASIADO_GRANDE"


def test_una_ficha_inexistente_produce_404_y_no_deja_referencias(
    cliente_con_personajes: TestClient,
    repositorio_multimedia: RepositorioMultimediaMemoria,
    tmp_path: Path,
) -> None:
    ajeno = uuid4()

    subida = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ajeno}/multimedia/perfil",
        png_minimo(),
    )
    listado = cliente_con_personajes.get(f"/api/v1/personajes/{ajeno}/multimedia")

    assert subida.status_code == 404
    assert subida.json()["error"] == "PERSONAJE_NO_ENCONTRADO"
    assert listado.status_code == 404
    assert asyncio.run(repositorio_multimedia.listar(ajeno)) == []
    assert list(tmp_path.rglob("*.png")) == []


def test_los_metadatos_de_un_medio_inexistente_devuelven_404(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.get(f"/api/v1/multimedia/{uuid4()}")

    assert respuesta.status_code == 404
    assert respuesta.json()["error"] == "MEDIO_NO_ENCONTRADO"


def test_una_peticion_sin_el_campo_archivo_devuelve_422(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.post(
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        data={"otro": "campo"},
    )

    assert respuesta.status_code == 422
    assert respuesta.json()["error"] == "ERROR_VALIDACION"


def test_openapi_publica_las_rutas_de_medios(cliente_con_personajes: TestClient) -> None:
    esquema = cliente_con_personajes.get("/openapi.json").json()
    rutas = esquema["paths"]
    perfil = rutas["/api/v1/personajes/{identificador}/multimedia/perfil"]["post"]
    descarga = rutas["/api/v1/multimedia/{identificador}/contenido"]["get"]

    assert perfil["tags"] == ["Multimedia"]
    assert descarga["tags"] == ["Multimedia"]
    assert "/api/v1/personajes/{identificador}/multimedia/imagenes" in rutas
    assert "/api/v1/personajes/{identificador}/multimedia" in rutas
    assert "/api/v1/multimedia/{identificador}" in rutas
    eliminar = rutas["/api/v1/multimedia/{identificador}"]["delete"]
    assert eliminar["tags"] == ["Multimedia"]
    assert eliminar["responses"]["204"]["description"] == "Medio eliminado."
    assert "404" in eliminar["responses"]

    formulario = perfil["requestBody"]["content"]["multipart/form-data"]
    referencia = formulario["schema"]["$ref"].rsplit("/", 1)[-1]
    cuerpo = esquema["components"]["schemas"][referencia]
    assert cuerpo["required"] == ["archivo"]
    assert cuerpo["properties"]["archivo"]["type"] == "string"
    assert cuerpo["properties"]["archivo"]["contentMediaType"] == "application/octet-stream"
    assert {"404", "413", "415"} <= set(perfil["responses"])
    assert {"404", "422"} <= set(descarga["responses"])
    assert "image/png" in descarga["responses"]["200"]["content"]
    assert "/api/v1/personajes/{identificador}/multimedia/videos" in rutas
    assert (
        "422" in rutas["/api/v1/personajes/{identificador}/multimedia/videos"]["post"]["responses"]
    )


def test_subir_un_video_devuelve_duracion_y_url(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/videos",
        mp4_minimo(duracion_segundos=12),
        nombre="clip.mp4",
        tipo="video/mp4",
    )

    assert respuesta.status_code == 201
    cuerpo = respuesta.json()
    assert cuerpo["tipo"] == "video"
    assert cuerpo["mime"] == "video/mp4"
    assert cuerpo["duracion_segundos"] == 12
    assert respuesta.headers["Location"] == f"/api/v1/multimedia/{cuerpo['id']}"
    assert cuerpo["url"] == f"http://testserver/api/v1/multimedia/{cuerpo['id']}/contenido"

    metadatos = cliente_con_personajes.get(f"/api/v1/multimedia/{cuerpo['id']}")
    descarga = cliente_con_personajes.get(cuerpo["url"])

    assert metadatos.status_code == 200
    assert metadatos.json()["duracion_segundos"] == 12
    assert descarga.status_code == 200
    assert descarga.headers["Content-Type"] == "video/mp4"
    assert descarga.content == mp4_minimo(duracion_segundos=12)


def test_un_video_de_sesenta_y_un_segundos_devuelve_422_sin_publicarlo(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/videos",
        mp4_minimo(duracion_segundos=61),
        nombre="largo.mp4",
        tipo="video/mp4",
    )
    coleccion = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}/multimedia").json()
    detalle = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()

    assert respuesta.status_code == 422
    assert respuesta.json()["error"] == "VIDEO_DURACION_EXCEDIDA"
    assert coleccion["videos"] == []
    assert detalle["multimedia"]["videos"] == []


def test_un_archivo_que_no_es_video_devuelve_415(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/videos",
        b"no soy un video",
        nombre="falso.mp4",
        tipo="video/mp4",
    )

    assert respuesta.status_code == 415
    assert respuesta.json()["error"] == "ARCHIVO_INVALIDO"


def test_borrar_una_imagen_elimina_metadatos_archivo_y_referencia(
    cliente_con_personajes: TestClient,
    almacen_medios: AlmacenLocal,
) -> None:
    creada = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/imagenes",
        png_minimo(),
    ).json()

    respuesta = cliente_con_personajes.delete(f"/api/v1/multimedia/{creada['id']}")

    assert respuesta.status_code == 204
    assert respuesta.content == b""
    assert cliente_con_personajes.get(f"/api/v1/multimedia/{creada['id']}").status_code == 404
    assert cliente_con_personajes.get(creada["url"]).status_code == 404
    coleccion = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}/multimedia").json()
    assert coleccion["imagenes"] == []
    assert asyncio.run(almacen_medios.rutas()) == []


def test_borrar_un_video_elimina_metadatos_archivo_y_referencia(
    cliente_con_personajes: TestClient,
    almacen_medios: AlmacenLocal,
) -> None:
    creado = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/videos",
        mp4_minimo(duracion_segundos=5),
        nombre="clip.mp4",
        tipo="video/mp4",
    ).json()

    respuesta = cliente_con_personajes.delete(f"/api/v1/multimedia/{creado['id']}")

    assert respuesta.status_code == 204
    assert cliente_con_personajes.get(f"/api/v1/multimedia/{creado['id']}").status_code == 404
    assert cliente_con_personajes.get(creado["url"]).status_code == 404
    coleccion = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}/multimedia").json()
    assert coleccion["videos"] == []
    assert asyncio.run(almacen_medios.rutas()) == []


def test_borrar_el_retrato_devuelve_la_imagen_del_catalogo(
    cliente_con_personajes: TestClient,
) -> None:
    retrato = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        png_minimo(),
    ).json()

    baja = cliente_con_personajes.delete(f"/api/v1/multimedia/{retrato['id']}")
    listado = cliente_con_personajes.get("/api/v1/personajes").json()["items"][0]
    detalle = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()

    assert baja.status_code == 204
    assert listado["imagen_url"] == "https://potterdb.example/harry.png"
    assert detalle["imagen_url"] == "https://potterdb.example/harry.png"
    assert detalle["multimedia"]["imagenes"] == []


def test_borrar_el_retrato_por_la_ruta_especifica(
    cliente_con_personajes: TestClient,
) -> None:
    retrato = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        png_minimo(),
    ).json()

    obsoleta = cliente_con_personajes.delete(
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        headers={"If-Match": '"2"'},
    )
    baja = cliente_con_personajes.delete(
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil",
        headers={"If-Match": '"1"'},
    )
    otra_vez = cliente_con_personajes.delete(f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/perfil")

    assert obsoleta.status_code == 409
    assert baja.status_code == 204
    assert otra_vez.status_code == 404
    assert cliente_con_personajes.get(f"/api/v1/multimedia/{retrato['id']}").status_code == 404


def test_borrar_un_medio_inexistente_devuelve_404(cliente_con_personajes: TestClient) -> None:
    respuesta = cliente_con_personajes.delete(f"/api/v1/multimedia/{uuid4()}")

    assert respuesta.status_code == 404
    assert respuesta.json()["error"] == "MEDIO_NO_ENCONTRADO"


def test_el_medio_expone_su_revision_y_if_match_la_comprueba(
    cliente_con_personajes: TestClient,
) -> None:
    creada = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/imagenes",
        png_minimo(),
    )
    cuerpo = creada.json()
    metadatos = cliente_con_personajes.get(f"/api/v1/multimedia/{cuerpo['id']}")

    assert cuerpo["revision"] == 1
    assert creada.headers["ETag"] == '"1"'
    assert metadatos.headers["ETag"] == '"1"'
    assert metadatos.json()["revision"] == 1

    obsoleta = cliente_con_personajes.delete(
        f"/api/v1/multimedia/{cuerpo['id']}", headers={"If-Match": '"2"'}
    )
    mal_formada = cliente_con_personajes.delete(
        f"/api/v1/multimedia/{cuerpo['id']}", headers={"If-Match": "la-revision"}
    )

    assert obsoleta.status_code == 409
    assert obsoleta.json()["error"] == "CONFLICTO_DATOS"
    assert mal_formada.status_code == 400
    assert cliente_con_personajes.get(f"/api/v1/multimedia/{cuerpo['id']}").status_code == 200

    correcta = cliente_con_personajes.delete(
        f"/api/v1/multimedia/{cuerpo['id']}", headers={"If-Match": '"1"'}
    )

    assert correcta.status_code == 204
    assert cliente_con_personajes.get(f"/api/v1/multimedia/{cuerpo['id']}").status_code == 404


def test_el_video_aparece_en_la_coleccion_y_en_el_detalle(
    cliente_con_personajes: TestClient,
) -> None:
    creado = _subir(
        cliente_con_personajes,
        f"/api/v1/personajes/{ID_PERSONAJE}/multimedia/videos",
        webm_minimo(duracion_segundos=4),
        nombre="escena.webm",
        tipo="video/webm",
    ).json()

    coleccion = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}/multimedia").json()
    detalle = cliente_con_personajes.get(f"/api/v1/personajes/{ID_PERSONAJE}").json()

    assert [video["id"] for video in coleccion["videos"]] == [creado["id"]]
    assert coleccion["videos"][0]["mime"] == "video/webm"
    assert [video["id"] for video in detalle["multimedia"]["videos"]] == [creado["id"]]
    assert detalle["multimedia"]["imagenes"] == []
