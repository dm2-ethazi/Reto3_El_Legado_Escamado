"""Modelo XML de los complementos mágicos de un personaje.

BaseX guarda un documento por personaje con su patronus, sus varitas y su
historia ampliada. El identificador del documento es el UUID interno de
PostgreSQL y los atributos `revision` y `operacion` son los metadatos de
coordinación que permiten reintentar una escritura sin duplicarla.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from uuid import UUID, uuid4
from xml.etree import ElementTree as ET

from app.core.exceptions import DatosInvalidosException, DocumentoXMLInvalidoException

ETIQUETA_RAIZ = "personaje"
MAXIMO_PATRONUS = 100
MAXIMO_VARITA = 300
MAXIMO_HISTORIA = 10000


def _identificador(valor: UUID | str, campo: str) -> UUID:
    """Convierte un UUID o su representación textual y rechaza el resto."""
    try:
        return UUID(str(valor))
    except (AttributeError, TypeError, ValueError) as exc:
        raise DatosInvalidosException(f"El campo '{campo}' debe ser un UUID válido.") from exc


def _texto_no_vacio(valor: str, campo: str, maximo: int) -> str:
    """Recorta el texto, exige contenido y limita su longitud."""
    limpio = valor.strip()
    if not limpio:
        raise DatosInvalidosException(f"El campo '{campo}' no puede estar vacío.")
    if len(limpio) > maximo:
        raise DatosInvalidosException(f"El campo '{campo}' no puede superar {maximo} caracteres.")
    return limpio


@dataclass(frozen=True, slots=True)
class ComplementoXML:
    """Complemento mágico tal y como se guarda en BaseX.

    Los valores se normalizan al construirlo, así que un objeto válido siempre
    se serializa en un documento que cumple el XSD. `revision` empieza en 1 y
    aumenta en cada actualización.
    """

    id: UUID
    patronus: str
    historia: str
    varitas: tuple[str, ...] = ()
    revision: int = 1
    operacion: UUID = field(default_factory=uuid4)

    def __post_init__(self) -> None:
        object.__setattr__(self, "id", _identificador(self.id, "id"))
        object.__setattr__(
            self, "patronus", _texto_no_vacio(self.patronus, "patronus", MAXIMO_PATRONUS)
        )
        object.__setattr__(
            self, "historia", _texto_no_vacio(self.historia, "historia", MAXIMO_HISTORIA)
        )
        object.__setattr__(
            self,
            "varitas",
            tuple(_texto_no_vacio(varita, "varita", MAXIMO_VARITA) for varita in self.varitas),
        )
        if isinstance(self.revision, bool) or not isinstance(self.revision, int):
            raise DatosInvalidosException("La revisión del documento debe ser un número entero.")
        if self.revision < 1:
            raise DatosInvalidosException("La revisión del documento debe ser un entero positivo.")
        object.__setattr__(self, "operacion", _identificador(self.operacion, "operacion"))

    def a_xml(self) -> str:
        """Serializa el complemento como documento XML sin declaración."""
        raiz = ET.Element(
            ETIQUETA_RAIZ,
            {
                "id": str(self.id),
                "revision": str(self.revision),
                "operacion": str(self.operacion),
            },
        )
        ET.SubElement(raiz, "patronus").text = self.patronus
        varitas = ET.SubElement(raiz, "varitas")
        for varita in self.varitas:
            ET.SubElement(varitas, "varita").text = varita
        ET.SubElement(raiz, "historia").text = self.historia
        return ET.tostring(raiz, encoding="unicode")

    @classmethod
    def desde_xml(cls, documento: str | bytes) -> ComplementoXML:
        """Reconstruye el complemento a partir del documento guardado en BaseX."""
        try:
            raiz = ET.fromstring(documento)
        except ET.ParseError as exc:
            raise DocumentoXMLInvalidoException(
                f"El documento XML no está bien formado: {exc}."
            ) from exc

        if raiz.tag != ETIQUETA_RAIZ:
            raise DocumentoXMLInvalidoException(
                f"La raíz del documento debe ser <{ETIQUETA_RAIZ}>."
            )

        identificador = raiz.get("id")
        revision = raiz.get("revision")
        operacion = raiz.get("operacion")
        patronus = raiz.findtext("patronus")
        historia = raiz.findtext("historia")
        if None in (identificador, revision, operacion, patronus, historia):
            raise DocumentoXMLInvalidoException(
                "Faltan atributos o elementos obligatorios en el complemento XML."
            )

        try:
            numero_revision = int(revision)
            identificador_uuid = UUID(identificador)
            operacion_uuid = UUID(operacion)
        except ValueError as exc:
            raise DocumentoXMLInvalidoException(
                "El identificador, la operación o la revisión no tienen el formato esperado."
            ) from exc

        return cls(
            id=identificador_uuid,
            patronus=patronus,
            historia=historia,
            varitas=tuple(varita.text or "" for varita in raiz.findall("varitas/varita")),
            revision=numero_revision,
            operacion=operacion_uuid,
        )


@dataclass(frozen=True, slots=True)
class CambiosComplemento:
    """Campos de un complemento que se modifican; `None` deja el valor actual."""

    patronus: str | None = None
    varitas: tuple[str, ...] | None = None
    historia: str | None = None

    @property
    def vacio(self) -> bool:
        """Indica si no se ha pedido ningún cambio."""
        return self.patronus is None and self.varitas is None and self.historia is None


def serializar_varitas(varitas: tuple[str, ...]) -> str:
    """Serializa la lista de varitas como fragmento XML para XQuery Update."""
    raiz = ET.Element("varitas")
    for varita in varitas:
        ET.SubElement(raiz, "varita").text = varita
    return ET.tostring(raiz, encoding="unicode")
