"""Pruebas del flujo de importación: orden, recuentos y lotes fallidos (R3-15)."""

from __future__ import annotations

import asyncio
from pathlib import Path
from uuid import uuid4, uuid5

import pytest
from app.core.config import Configuracion
from app.core.exceptions import APIExternaException, PersistenciaException
from app.importacion import binario
from app.importacion.csv_lote import CSVLoteInvalidoError
from app.importacion.huellas import huella_bytes, huella_texto
from app.importacion.normalizacion import ESPACIO_UUID
from app.models.sincronizacion import RecuentoLote
from app.services import importacion as modulo_importacion
from app.services.importacion import ServicioImportacion
from tests.fixtures.importacion import (
    AlmacenXMLFalso,
    ClienteOrigenFalso,
    RepositorioImportacionMemoria,
    pagina,
    registro,
)

CLAVE = "clave-de-pruebas"


@pytest.fixture
def configuracion(tmp_path: Path) -> Configuracion:
    return Configuracion(
        entorno="pruebas",
        nivel_log="CRITICAL",
        clave_hmac=CLAVE,
        directorio_almacenamiento=tmp_path / "storage",
        _env_file=None,
    )


def _servicio(
    configuracion: Configuracion,
    paginas: list[object],
    *,
    cliente: ClienteOrigenFalso | None = None,
    almacen: AlmacenXMLFalso | None = None,
    repositorio: RepositorioImportacionMemoria | None = None,
) -> tuple[ServicioImportacion, RepositorioImportacionMemoria, AlmacenXMLFalso]:
    repositorio = repositorio or RepositorioImportacionMemoria()
    almacen = almacen or AlmacenXMLFalso()
    return (
        ServicioImportacion(
            configuracion,
            cliente=cliente or ClienteOrigenFalso(paginas),
            repositorio=repositorio,
            almacen=almacen,
        ),
        repositorio,
        almacen,
    )


def _paginas_de_ejemplo() -> list[object]:
    return [
        pagina(1, [registro(nombre="Harry Potter")], siguiente=2),
        pagina(
            2,
            [
                registro(nombre="Hermione Granger"),
                {"id": str(uuid4()), "attributes": {"name": " "}},
            ],
        ),
    ]


def test_importacion_completa_escribe_artefactos_y_confirma_el_lote(
    configuracion: Configuracion,
) -> None:
    servicio, repositorio, almacen = _servicio(configuracion, _paginas_de_ejemplo())

    resultado = asyncio.run(servicio.importar())

    assert resultado.lote.estado == "completado"
    assert resultado.lote.confirmado_en is not None
    assert resultado.lote.recuento == RecuentoLote(
        paginas=2, registros=3, aceptados=2, rechazados=1
    )
    assert resultado.lote.huella_paginas is not None
    assert len(resultado.lote.huella_csv or "") == 64
    assert len(resultado.lote.huella_xml or "") == 64
    assert len(resultado.lote.huella_binario or "") == 64
    assert resultado.lote.ruta_binario == f"importaciones/{resultado.lote.id}/lote.anubin"

    artefactos = resultado.artefactos
    assert (artefactos.paginas / "pagina-001.json").exists()
    assert (artefactos.paginas / "pagina-002.json").exists()
    assert artefactos.csv_tecnico.exists()
    assert artefactos.csv_publico.exists()
    assert artefactos.rechazos.exists()

    documento = artefactos.xml.read_text(encoding="utf-8")
    assert almacen.documentos[resultado.lote.id] == documento
    assert resultado.lote.huella_xml == huella_texto(documento)
    mapa = binario.verificar(artefactos.binario.read_bytes(), CLAVE)
    assert mapa["lote_id"] == str(resultado.lote.id)
    assert mapa["secuencia"] == resultado.lote.secuencia
    assert [ficha["nombre"] for ficha in mapa["personajes"]] == [
        "Harry Potter",
        "Hermione Granger",
    ]
    assert resultado.lote.huella_binario == huella_bytes(artefactos.binario.read_bytes())

    (confirmado,) = repositorio.confirmaciones
    assert confirmado[0] == resultado.lote
    assert [personaje.nombre for personaje in confirmado[2]] == [
        "Harry Potter",
        "Hermione Granger",
    ]
    (rechazo,) = resultado.rechazos
    assert "no tiene nombre" in rechazo.motivo


def test_las_fichas_nuevas_reciben_un_uuid_derivado_de_la_fuente(
    configuracion: Configuracion,
) -> None:
    fuente = uuid4()
    servicio, _, _ = _servicio(configuracion, [pagina(1, [registro(identificador=fuente)])])

    resultado = asyncio.run(servicio.importar())

    (personaje,) = resultado.personajes
    assert personaje.id == uuid5(ESPACIO_UUID, str(fuente))


def test_un_fallo_de_pagina_deja_el_lote_fallido_y_no_escribe_fichas(
    configuracion: Configuracion,
) -> None:
    servicio, repositorio, _ = _servicio(
        configuracion, [], cliente=ClienteOrigenFalso(error=APIExternaException("sin red"))
    )

    with pytest.raises(APIExternaException):
        asyncio.run(servicio.importar())

    (lote,) = repositorio.lotes.values()
    assert lote.estado == "fallido"
    assert "APIExternaException" in (lote.detalle or "")
    assert repositorio.confirmaciones == []
    assert repositorio.personajes == {}


def test_una_cabecera_csv_invalida_no_confirma_el_lote(
    configuracion: Configuracion, monkeypatch: pytest.MonkeyPatch
) -> None:
    def comprobar_cabecera_invalida(*_argumentos: object) -> None:
        raise CSVLoteInvalidoError(
            "La cabecera del CSV debe ser exactamente id, fuente_id; se encontró id, nombre."
        )

    monkeypatch.setattr(modulo_importacion, "comprobar_csv_tecnico", comprobar_cabecera_invalida)
    servicio, repositorio, almacen = _servicio(configuracion, _paginas_de_ejemplo())

    with pytest.raises(CSVLoteInvalidoError):
        asyncio.run(servicio.importar())

    (lote,) = repositorio.lotes.values()
    assert lote.estado == "fallido"
    assert "cabecera" in (lote.detalle or "")
    assert repositorio.confirmaciones == []
    assert repositorio.personajes == {}
    assert almacen.documentos == {}


def test_un_fallo_al_validar_el_xml_no_confirma_el_lote(
    configuracion: Configuracion,
) -> None:
    servicio, repositorio, _ = _servicio(
        configuracion,
        _paginas_de_ejemplo(),
        almacen=AlmacenXMLFalso(error=PersistenciaException("BaseX caído")),
    )

    with pytest.raises(PersistenciaException):
        asyncio.run(servicio.importar())

    (lote,) = repositorio.lotes.values()
    assert lote.estado == "fallido"
    assert "BaseX caído" in (lote.detalle or "")
    assert repositorio.confirmaciones == []


def test_un_fallo_al_persistir_no_confirma_un_lote_parcial(
    configuracion: Configuracion,
) -> None:
    servicio, repositorio, _ = _servicio(
        configuracion,
        _paginas_de_ejemplo(),
        repositorio=RepositorioImportacionMemoria(
            fallo_al_confirmar=PersistenciaException("PostgreSQL cayó a mitad")
        ),
    )

    with pytest.raises(PersistenciaException):
        asyncio.run(servicio.importar())

    (lote,) = repositorio.lotes.values()
    assert lote.estado == "fallido"
    assert repositorio.confirmaciones == []
    assert repositorio.personajes == {}


def test_sin_clave_hmac_no_se_crea_ni_el_lote(tmp_path: Path) -> None:
    configuracion = Configuracion(
        entorno="pruebas",
        nivel_log="CRITICAL",
        clave_hmac="",
        directorio_almacenamiento=tmp_path / "storage",
        _env_file=None,
    )
    servicio, repositorio, _ = _servicio(configuracion, _paginas_de_ejemplo())

    with pytest.raises(PersistenciaException) as error:
        asyncio.run(servicio.importar())

    assert "CLAVE_HMAC" in error.value.mensaje
    assert repositorio.lotes == {}


def test_reimportar_conserva_el_uuid_y_no_duplica(configuracion: Configuracion) -> None:
    fuente = uuid4()
    servicio, repositorio, _ = _servicio(
        configuracion, [pagina(1, [registro(identificador=fuente, nombre="Harry Potter")])]
    )

    primero = asyncio.run(servicio.importar())
    segundo = asyncio.run(servicio.importar())

    assert primero.personajes[0].id == segundo.personajes[0].id
    assert list(repositorio.personajes) == [fuente]
    assert primero.lote.id != segundo.lote.id
    assert segundo.artefactos.binario != primero.artefactos.binario
    assert segundo.artefactos.binario.exists()
