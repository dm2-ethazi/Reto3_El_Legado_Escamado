"""Pruebas unitarias del modelo XML y del archivo XSD de los complementos."""

from __future__ import annotations

from uuid import UUID, uuid4
from xml.etree import ElementTree as ET

import pytest
from app.core.exceptions import DatosInvalidosException, DocumentoXMLInvalidoException
from app.xml.complemento import ComplementoXML
from app.xml.esquema import ARCHIVO_ESQUEMA


def test_serializa_y_reconstruye_el_documento() -> None:
    complemento = ComplementoXML(
        id=uuid4(),
        patronus="Ciervo",
        varitas=("Acebo y pluma de fénix", "Espino y fibra de unicornio"),
        historia="Primera línea.\nSegunda línea con & y <caracteres> especiales.",
    )

    reconstruido = ComplementoXML.desde_xml(complemento.a_xml())

    assert reconstruido == complemento
    assert reconstruido.historia.startswith("Primera línea.\n")


def test_permite_lista_de_varitas_vacia() -> None:
    complemento = ComplementoXML(
        id=uuid4(), patronus="Fénix", varitas=(), historia="Sin varitas registradas."
    )

    assert complemento.varitas == ()
    assert "<varitas" in complemento.a_xml()


def test_normaliza_los_textos_y_la_revision() -> None:
    complemento = ComplementoXML(
        id=uuid4(), patronus="  Ciervo  ", varitas=("  Sauce ",), historia="  Historia  "
    )

    assert complemento.patronus == "Ciervo"
    assert complemento.varitas == ("Sauce",)
    assert complemento.historia == "Historia"
    assert complemento.revision == 1


@pytest.mark.parametrize(
    "campos",
    [
        {"id": "no-es-un-uuid", "patronus": "Ciervo", "historia": "Historia"},
        {"id": uuid4(), "patronus": "   ", "historia": "Historia"},
        {"id": uuid4(), "patronus": "Ciervo", "historia": ""},
        {"id": uuid4(), "patronus": "Ciervo", "historia": "Historia", "varitas": (" ",)},
        {"id": uuid4(), "patronus": "Ciervo", "historia": "Historia", "revision": 0},
    ],
)
def test_rechaza_datos_invalidos(campos: dict[str, object]) -> None:
    with pytest.raises(DatosInvalidosException):
        ComplementoXML(**campos)  # type: ignore[arg-type]


def test_rechaza_un_texto_que_no_es_xml() -> None:
    with pytest.raises(DocumentoXMLInvalidoException):
        ComplementoXML.desde_xml("no es xml")


def test_rechaza_una_raiz_distinta() -> None:
    with pytest.raises(DocumentoXMLInvalidoException):
        ComplementoXML.desde_xml('<otro id="x"/>')


def test_rechaza_atributos_faltantes() -> None:
    documento = f'<personaje id="{uuid4()}"><patronus>Ciervo</patronus></personaje>'

    with pytest.raises(DocumentoXMLInvalidoException):
        ComplementoXML.desde_xml(documento)


def test_el_esquema_xsd_es_un_xml_bien_formado() -> None:
    raiz = ET.parse(ARCHIVO_ESQUEMA).getroot()

    assert raiz.tag.endswith("schema")
    assert raiz.get("version") == "1.0"


def test_el_documento_serializado_usa_el_uuid_como_identificador() -> None:
    identificador = UUID("6b1f0d2a-0005-4a1e-9c3d-000000000005")
    complemento = ComplementoXML(
        id=identificador, patronus="Ciervo", historia="Historia", varitas=("Sauce",)
    )

    raiz = ET.fromstring(complemento.a_xml())

    assert raiz.get("id") == str(identificador)
