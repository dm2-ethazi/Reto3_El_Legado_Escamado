"""XML del lote que BaseX guarda y que valida el esquema XSD del lote.

El documento se construye a partir del CSV ya releído, no de la descarga: así lo
que se valida y se firma es lo mismo que quedó en disco. Un documento por lote,
llamado `importaciones/<lote>.xml`, con una ficha por personaje aceptado.
"""

from __future__ import annotations

from collections.abc import Sequence
from datetime import UTC, datetime
from uuid import UUID
from xml.etree import ElementTree as ET

from app.models.sincronizacion import Lote, PersonajeImportado

ETIQUETA_RAIZ = "personajes"
FORMATO_FECHA = "%Y-%m-%dT%H:%M:%SZ"


def _texto(padre: ET.Element, etiqueta: str, valor: str | None) -> None:
    """Añade un elemento de texto si hay valor."""
    if valor:
        ET.SubElement(padre, etiqueta).text = valor


def construir_xml(
    lote: Lote,
    personajes: Sequence[PersonajeImportado],
    *,
    generado: datetime | None = None,
) -> str:
    """Serializa el lote completo como documento XML sin declaración."""
    momento = generado or datetime.now(UTC)
    raiz = ET.Element(
        ETIQUETA_RAIZ,
        {
            "lote": str(lote.id),
            "registros": str(len(personajes)),
            "generado": momento.astimezone(UTC).strftime(FORMATO_FECHA),
        },
    )

    for personaje in personajes:
        if personaje.id is None:
            raise ValueError("La ficha del lote no tiene identificador interno.")
        nodo = ET.SubElement(
            raiz,
            "personaje",
            {
                "id": str(personaje.id),
                "fuente_id": str(personaje.fuente_id),
                "huella": personaje.huella,
            },
        )
        _texto(nodo, "nombre", personaje.nombre)
        _texto(nodo, "slug", personaje.slug)
        _texto(nodo, "casa", personaje.casa)
        _texto(nodo, "rol", personaje.rol)
        _texto(nodo, "descripcion", personaje.descripcion)
        _texto(nodo, "nacimiento", personaje.nacimiento_provisional)
        _texto(nodo, "nacionalidad", personaje.nacionalidad_provisional)
        if personaje.alias:
            contenedor = ET.SubElement(nodo, "alias")
            for alias in personaje.alias:
                ET.SubElement(contenedor, "alias").text = alias

    return ET.tostring(raiz, encoding="unicode")


def ruta_documento(lote_id: UUID) -> str:
    """Ruta del documento del lote dentro de la base XML."""
    return f"importaciones/{lote_id}.xml"


def leer_cabecera(documento: str) -> tuple[UUID, int]:
    """Lee el lote y el recuento declarados en la raíz del documento.

    La usa la recuperación para cotejar el XML con la cabecera firmada del
    binario antes de aceptar sus fichas. Un documento sin esos atributos lanza
    `ValueError`, que el servicio traduce a su error de lote.
    """
    raiz = ET.fromstring(documento)
    if raiz.tag != ETIQUETA_RAIZ:
        raise ValueError(f"La raíz del documento debe ser <{ETIQUETA_RAIZ}>.")
    lote = raiz.get("lote")
    registros = raiz.get("registros")
    if lote is None or registros is None:
        raise ValueError("El documento del lote no declara el lote o el recuento.")
    return UUID(lote), int(registros)
