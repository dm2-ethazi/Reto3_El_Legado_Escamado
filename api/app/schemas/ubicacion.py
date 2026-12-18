"""Esquema Pydantic de la ubicación GPS de un personaje.

Replica en la capa HTTP las reglas de la entidad de dominio y de la restricción
`personajes_ubicacion_valida`: rangos de coordenadas y nombre no vacío de hasta
100 caracteres. Desde R3-25 la respuesta publica además `actualizada_en` y
`origen`; al escribir, la API fija esos dos valores y no acepta los del cliente.
"""

from __future__ import annotations

from datetime import UTC, datetime
from decimal import Decimal
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.models.ubicacion import ORIGEN_LOCAL
from app.models.ubicacion import Ubicacion as UbicacionDominio


class UbicacionEsquema(BaseModel):
    """Ubicación validada antes de llegar al dominio y a PostgreSQL."""

    model_config = ConfigDict(extra="forbid")

    latitud: Decimal = Field(ge=-90, le=90, description="Latitud entre -90 y 90.")
    longitud: Decimal = Field(ge=-180, le=180, description="Longitud entre -180 y 180.")
    nombre_lugar: str = Field(
        min_length=1, max_length=100, description="Nombre del lugar donde vive el personaje."
    )
    actualizada_en: datetime | None = Field(
        default=None,
        description=(
            "Instante de la última escritura del GPS. Lo fija la API: el valor que "
            "envíe el cliente se ignora."
        ),
    )
    origen: Literal["local", "importacion"] | None = Field(
        default=None,
        description=(
            "De dónde salió la coordenada: `local` la escribió la API e "
            "`importacion` el importador. Lo fija la API."
        ),
    )

    @field_validator("nombre_lugar")
    @classmethod
    def _validar_nombre(cls, valor: str) -> str:
        limpio = valor.strip()
        if not limpio:
            raise ValueError("El nombre del lugar no puede estar vacío.")
        return limpio

    def a_dominio(
        self, *, origen: str = ORIGEN_LOCAL, momento: datetime | None = None
    ) -> UbicacionDominio:
        """Convierte el esquema en la entidad y sella la fecha y el origen."""
        return UbicacionDominio(
            latitud=self.latitud,
            longitud=self.longitud,
            nombre_lugar=self.nombre_lugar,
            actualizada_en=momento or datetime.now(UTC),
            origen=origen,
        )

    @classmethod
    def desde_dominio(cls, ubicacion: UbicacionDominio) -> UbicacionEsquema:
        """Convierte una ubicación de dominio en su representación HTTP."""
        if ubicacion.latitud is None or ubicacion.longitud is None:
            raise ValueError("La ubicación debe estar completa para serializarse.")
        return cls(
            latitud=ubicacion.latitud,
            longitud=ubicacion.longitud,
            nombre_lugar=ubicacion.nombre_lugar or "",
            actualizada_en=ubicacion.actualizada_en,
            origen=ubicacion.origen,
        )
