"""Pruebas reales del XML del lote en BaseX: validación XSD y persistencia (R3-15)."""

from __future__ import annotations

import asyncio
from datetime import UTC, datetime
from uuid import uuid4

import httpx
import pytest
from app.core.config import Configuracion
from app.core.exceptions import DocumentoXMLInvalidoException
from app.db.basex import AdaptadorBaseX
from app.importacion.xml_lote import construir_xml
from app.models.sincronizacion import Lote, PersonajeImportado
from app.repositories.importacion import AlmacenXMLLoteBaseX

pytestmark = pytest.mark.integracion


def _documento() -> tuple[Lote, str]:
    """Lote de ejemplo serializado contra el XSD de los lotes."""
    lote = Lote(id=uuid4(), origen="potterdb")
    personaje = PersonajeImportado(
        fuente_id=uuid4(),
        id=uuid4(),
        nombre="Harry Potter",
        slug="harry-potter",
        casa="Gryffindor",
        rol="Student",
        alias=("The Boy Who Lived",),
        huella="a" * 64,
    )
    return lote, construir_xml(lote, [personaje], generado=datetime.now(UTC))


def _leer(configuracion: Configuracion, ruta: str) -> httpx.Response:
    """Lee un documento de la base XML de pruebas por su ruta REST."""
    return httpx.get(
        f"{configuracion.basex_url}/{configuracion.basex_bd}/{ruta}",
        auth=(
            configuracion.basex_usuario,
            configuracion.basex_contrasena.get_secret_value(),
        ),
        timeout=5,
    )


def test_guarda_el_lote_validado_contra_el_xsd(
    adaptador_basex: AdaptadorBaseX, configuracion_basex: Configuracion
) -> None:
    lote, documento = _documento()
    almacen = AlmacenXMLLoteBaseX(adaptador_basex)

    asyncio.run(almacen.guardar_lote(lote.id, documento))

    respuesta = _leer(configuracion_basex, f"importaciones/{lote.id}.xml")
    assert respuesta.status_code == 200
    assert "Harry Potter" in respuesta.text


def test_rechaza_un_documento_que_incumple_el_xsd(
    adaptador_basex: AdaptadorBaseX, configuracion_basex: Configuracion
) -> None:
    lote = Lote(id=uuid4(), origen="potterdb")
    invalido = (
        f'<personajes lote="{lote.id}" registros="1" generado="2026-12-03T10:00:00Z">'
        '<personaje id="no-es-uuid" fuente_id="x" huella="corta">'
        "<nombre>Harry</nombre><slug>harry</slug></personaje></personajes>"
    )
    almacen = AlmacenXMLLoteBaseX(adaptador_basex)

    with pytest.raises(DocumentoXMLInvalidoException):
        asyncio.run(almacen.guardar_lote(lote.id, invalido))

    # BaseX responde 200 con el listado de la base cuando la ruta no existe, así
    # que lo que se comprueba es que el documento inválido no se guardó.
    respuesta = _leer(configuracion_basex, f"importaciones/{lote.id}.xml")
    assert "no-es-uuid" not in respuesta.text
