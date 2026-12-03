"""Pruebas del XML del lote y de su ruta en BaseX (R3-15)."""

from __future__ import annotations

from datetime import UTC, datetime
from uuid import uuid4
from xml.etree import ElementTree as ET

import pytest
from app.importacion.xml_lote import construir_xml, ruta_documento
from app.models.sincronizacion import Lote, PersonajeImportado
from tests.fixtures.importacion import personaje_importado

GENERADO = datetime(2026, 12, 3, 10, 30, tzinfo=UTC)


def _lote() -> Lote:
    return Lote(id=uuid4(), origen="potterdb")


def test_construye_el_documento_con_orden_y_atributos() -> None:
    lote = _lote()
    personaje = personaje_importado(nombre="Harry & <friends>", descripcion="Línea 1\nLínea 2")

    documento = construir_xml(lote, [personaje], generado=GENERADO)
    raiz = ET.fromstring(documento)

    assert raiz.tag == "personajes"
    assert raiz.get("lote") == str(lote.id)
    assert raiz.get("registros") == "1"
    assert raiz.get("generado") == "2026-12-03T10:30:00Z"
    (nodo,) = raiz.findall("personaje")
    assert nodo.get("id") == str(personaje.id)
    assert nodo.get("fuente_id") == str(personaje.fuente_id)
    assert nodo.get("huella") == personaje.huella
    assert [hijo.tag for hijo in nodo] == [
        "nombre",
        "slug",
        "casa",
        "rol",
        "descripcion",
        "nacimiento",
        "nacionalidad",
        "alias",
    ]
    assert nodo.findtext("nombre") == "Harry & <friends>"
    assert nodo.findtext("descripcion") == "Línea 1\nLínea 2"
    assert [alias.text for alias in nodo.findall("alias/alias")] == ["The Boy Who Lived"]


def test_omite_los_elementos_opcionales_vacios() -> None:
    personaje = personaje_importado(
        casa=None,
        rol=None,
        descripcion=None,
        nacimiento_provisional=None,
        nacionalidad_provisional=None,
        alias=(),
    )

    raiz = ET.fromstring(construir_xml(_lote(), [personaje], generado=GENERADO))
    (nodo,) = raiz.findall("personaje")

    assert [hijo.tag for hijo in nodo] == ["nombre", "slug"]


def test_un_lote_sin_fichas_sigue_siendo_un_documento_valido() -> None:
    raiz = ET.fromstring(construir_xml(_lote(), [], generado=GENERADO))

    assert raiz.get("registros") == "0"
    assert raiz.findall("personaje") == []


def test_exige_identificador_interno() -> None:
    sin_identificador = PersonajeImportado(fuente_id=uuid4(), nombre="Harry", slug="harry")

    with pytest.raises(ValueError):
        construir_xml(_lote(), [sin_identificador], generado=GENERADO)


def test_ruta_del_documento_en_la_base_xml() -> None:
    identificador = uuid4()

    assert ruta_documento(identificador) == f"importaciones/{identificador}.xml"
