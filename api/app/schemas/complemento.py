"""Esquemas HTTP del complemento mágico guardado en BaseX.

`ComplementoEsquema` describe la salida; `ComplementoAlta` y `ComplementoParche`
describen lo que el cliente puede enviar. Los límites coinciden con el XSD y
con `app.xml.complemento`, así que un cuerpo válido nunca llega a BaseX como
documento inválido por longitud.
"""

from __future__ import annotations

from typing import Annotated

from pydantic import BaseModel, ConfigDict, Field, StringConstraints

from app.xml.complemento import MAXIMO_HISTORIA, MAXIMO_PATRONUS, MAXIMO_VARITA, ComplementoXML

_Varita = Annotated[str, StringConstraints(min_length=1, max_length=MAXIMO_VARITA)]


class ComplementoEsquema(BaseModel):
    """Complemento mágico tal y como lo consumen los clientes."""

    patronus: str = Field(description="Patronus del personaje.")
    varitas: list[str] = Field(default_factory=list, description="Varitas conocidas.")
    historia: str = Field(description="Historia ampliada del personaje.")
    revision: int = Field(description="Revisión del documento XML, desde 1.")

    @classmethod
    def desde_complemento(cls, complemento: ComplementoXML) -> ComplementoEsquema:
        """Convierte la entidad XML en la representación HTTP."""
        return cls(
            patronus=complemento.patronus,
            varitas=list(complemento.varitas),
            historia=complemento.historia,
            revision=complemento.revision,
        )


class ComplementoAlta(BaseModel):
    """Cuerpo de `PUT`: el complemento completo, con sus tres campos."""

    model_config = ConfigDict(extra="forbid")

    patronus: str = Field(
        min_length=1, max_length=MAXIMO_PATRONUS, description="Patronus del personaje."
    )
    varitas: list[_Varita] = Field(
        default_factory=list,
        description=(
            "Varitas conocidas; cada una de 1 a 300 caracteres. Una lista vacía "
            "es válida y significa «sin varitas registradas»."
        ),
    )
    historia: str = Field(
        min_length=1, max_length=MAXIMO_HISTORIA, description="Historia ampliada del personaje."
    )


class ComplementoParche(BaseModel):
    """Cuerpo de `PATCH`: solo los campos enviados cambian.

    Un campo omitido conserva su valor. `varitas: []` deja la lista vacía. Un
    `null` explícito se rechaza porque el XSD exige patronus e historia.
    """

    model_config = ConfigDict(extra="forbid")

    patronus: str | None = Field(
        default=None, min_length=1, max_length=MAXIMO_PATRONUS, description="Patronus nuevo."
    )
    varitas: list[_Varita] | None = Field(
        default=None,
        description="Lista completa de varitas; `[]` la vacía. Cada varita, hasta 300 caracteres.",
    )
    historia: str | None = Field(
        default=None, min_length=1, max_length=MAXIMO_HISTORIA, description="Historia nueva."
    )
