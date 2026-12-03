"""Pruebas del cliente paginado de PotterDB (R3-15).

Se usa `httpx.MockTransport`, así que no se toca la red: se comprueban la
paginación, los reintentos ante 429/5xx, los ciclos, la validación del cuerpo y
que el JSON original se guarda con su huella.
"""

from __future__ import annotations

import asyncio
from collections.abc import Callable
from pathlib import Path
from typing import Any

import httpx
import pytest
from app.core.config import Configuracion
from app.core.exceptions import APIExternaException
from app.importacion import potterdb
from app.importacion.huellas import huella_bytes
from app.importacion.potterdb import ClientePotterDB

URL = "https://api.potterdb.com/v1/characters"


def _configuracion(**cambios: Any) -> Configuracion:
    return Configuracion(
        entorno="pruebas",
        nivel_log="WARNING",
        potterdb_reintentos=1,
        potterdb_timeout=1,
        _env_file=None,
        **cambios,
    )


def _cliente(
    manejador: Callable[[httpx.Request], httpx.Response],
    configuracion: Configuracion | None = None,
) -> ClientePotterDB:
    return ClientePotterDB(
        configuracion or _configuracion(),
        transporte=httpx.MockTransport(manejador),
    )


def test_descarga_multipagina_y_guarda_el_json_con_su_huella(tmp_path: Path) -> None:
    cuerpos = {
        1: {"data": [{"id": "a"}], "meta": {"pagination": {"next": 2, "last": 2}}},
        2: {"data": [{"id": "b"}, {"id": "c"}], "meta": {"pagination": {"next": None}}},
    }

    def manejador(peticion: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json=cuerpos[int(peticion.url.params["page[number]"])])

    paginas = asyncio.run(_cliente(manejador).descargar(tmp_path / "paginas"))

    assert [pagina.numero for pagina in paginas] == [1, 2]
    assert [pagina.registros for pagina in paginas] == [1, 2]
    for pagina in paginas:
        ruta = tmp_path / "paginas" / f"pagina-{pagina.numero:03d}.json"
        assert ruta.exists()
        assert pagina.huella == huella_bytes(ruta.read_bytes())


def test_reintenta_cuando_recibe_429(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(potterdb, "ESPERA_BASE", 0.0)
    llamadas: list[int] = []

    def manejador(peticion: httpx.Request) -> httpx.Response:
        llamadas.append(1)
        if len(llamadas) == 1:
            return httpx.Response(429, headers={"Retry-After": "0"}, json={"errors": []})
        return httpx.Response(200, json={"data": [], "meta": {"pagination": {"next": None}}})

    paginas = asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert len(llamadas) == 2
    assert len(paginas) == 1


def test_agota_los_reintentos_con_errores_5xx(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(potterdb, "ESPERA_BASE", 0.0)
    llamadas: list[int] = []

    def manejador(peticion: httpx.Request) -> httpx.Response:
        llamadas.append(1)
        return httpx.Response(503, json={"errors": []})

    with pytest.raises(APIExternaException) as error:
        asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert len(llamadas) == 2
    assert "503" in error.value.mensaje


def test_no_reintenta_un_404(tmp_path: Path) -> None:
    llamadas: list[int] = []

    def manejador(peticion: httpx.Request) -> httpx.Response:
        llamadas.append(1)
        return httpx.Response(404, json={"errors": []})

    with pytest.raises(APIExternaException):
        asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert len(llamadas) == 1


def test_falla_si_el_transporte_no_responde(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(potterdb, "ESPERA_BASE", 0.0)
    llamadas: list[int] = []

    def manejador(peticion: httpx.Request) -> httpx.Response:
        llamadas.append(1)
        raise httpx.ConnectError("sin red", request=peticion)

    with pytest.raises(APIExternaException):
        asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert len(llamadas) == 2


def test_detecta_un_ciclo_de_paginacion(tmp_path: Path) -> None:
    def manejador(peticion: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"data": [], "meta": {"pagination": {"next": 1}}})

    with pytest.raises(APIExternaException) as error:
        asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert "ciclo" in error.value.mensaje


def test_sigue_los_enlaces_de_paginacion_sin_meta(tmp_path: Path) -> None:
    def manejador(peticion: httpx.Request) -> httpx.Response:
        numero = int(peticion.url.params["page[number]"])
        siguiente = f"{URL}?page[number]=2" if numero == 1 else None
        return httpx.Response(200, json={"data": [], "links": {"next": siguiente}})

    paginas = asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert [pagina.numero for pagina in paginas] == [1, 2]


def test_rechaza_un_cuerpo_que_no_es_json(tmp_path: Path) -> None:
    def manejador(peticion: httpx.Request) -> httpx.Response:
        return httpx.Response(200, text="<html>vaya</html>")

    with pytest.raises(APIExternaException) as error:
        asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert "JSON" in error.value.mensaje


def test_rechaza_una_estructura_sin_lista_de_datos(tmp_path: Path) -> None:
    def manejador(peticion: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"data": {"id": "a"}})

    with pytest.raises(APIExternaException) as error:
        asyncio.run(_cliente(manejador).descargar(tmp_path))

    assert "estructura" in error.value.mensaje


@pytest.mark.parametrize(
    ("cambios", "mensaje"),
    [
        ({"tamano_pagina": 0}, "tamaño de página"),
        ({"maximo_paginas": 0}, "máximo de páginas"),
    ],
)
def test_valida_los_parametros_antes_de_descargar(
    tmp_path: Path, cambios: dict[str, int], mensaje: str
) -> None:
    llamadas: list[int] = []

    def manejador(peticion: httpx.Request) -> httpx.Response:
        llamadas.append(1)
        return httpx.Response(200, json={"data": []})

    with pytest.raises(APIExternaException) as error:
        asyncio.run(_cliente(manejador).descargar(tmp_path, **cambios))

    assert mensaje in error.value.mensaje
    assert llamadas == []


def test_corta_la_descarga_con_maximo_de_paginas(tmp_path: Path) -> None:
    def manejador(peticion: httpx.Request) -> httpx.Response:
        numero = int(peticion.url.params["page[number]"])
        return httpx.Response(200, json={"data": [], "meta": {"pagination": {"next": numero + 1}}})

    paginas = asyncio.run(_cliente(manejador).descargar(tmp_path, maximo_paginas=2))

    assert [pagina.numero for pagina in paginas] == [1, 2]


def test_respeta_retry_after_con_tope() -> None:
    assert potterdb._espera(httpx.Response(429, headers={"Retry-After": "999"}), 0) == (
        potterdb.ESPERA_MAXIMA
    )
    assert potterdb._espera(httpx.Response(429, headers={"Retry-After": "no"}), 0) == (
        potterdb.ESPERA_BASE
    )
