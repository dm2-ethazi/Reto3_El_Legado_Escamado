"""Esquema de salida del complemento mágico guardado en BaseX."""

from __future__ import annotations

from pydantic import BaseModel, Field

from app.xml.complemento import ComplementoXML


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
