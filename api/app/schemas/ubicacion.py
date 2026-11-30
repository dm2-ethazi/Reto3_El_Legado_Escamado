"""Esquema Pydantic de la ubicación GPS de un personaje."""

from __future__ import annotations

from decimal import Decimal

from pydantic import BaseModel, Field, field_validator


class Ubicacion(BaseModel):
    """Ubicación validada antes de llegar a PostgreSQL.

    Replica en Pydantic las mismas reglas que impone la restricción CHECK
    `personajes_ubicacion_valida`: rangos de coordenadas y nombre no vacío de
    hasta 100 caracteres.
    """

    latitud: Decimal = Field(ge=-90, le=90, description="Latitud entre -90 y 90.")
    longitud: Decimal = Field(ge=-180, le=180, description="Longitud entre -180 y 180.")
    nombre_lugar: str = Field(
        min_length=1, max_length=100, description="Nombre del lugar donde vive el personaje."
    )

    @field_validator("nombre_lugar")
    @classmethod
    def _validar_nombre(cls, valor: str) -> str:
        limpio = valor.strip()
        if not limpio:
            raise ValueError("El nombre del lugar no puede estar vacío.")
        return limpio
