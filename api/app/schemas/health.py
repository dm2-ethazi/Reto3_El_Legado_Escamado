"""Esquemas del estado de disponibilidad de los servicios."""

from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field

EstadoComponente = Literal["disponible", "no_disponible"]


class EstadoServicio(BaseModel):
    """Estado de un almacén o servicio externo."""

    nombre: str = Field(description="Nombre del servicio comprobado.")
    estado: EstadoComponente = Field(description="Resultado de la comprobación real de conexión.")
    detalle: str | None = Field(default=None, description="Motivo legible si no está disponible.")
    latencia_ms: float | None = Field(
        default=None, description="Tiempo de respuesta en milisegundos."
    )


class RespuestaSalud(BaseModel):
    """Respuesta de `GET /api/v1/health`."""

    estado: Literal["disponible", "degradado"] = Field(
        description="`disponible` si todos los servicios responden; `degradado` en caso contrario."
    )
    version: str = Field(description="Versión de la API en ejecución.")
    entorno: str = Field(description="Entorno de despliegue configurado.")
    marca_tiempo: datetime = Field(description="Instante UTC de la comprobación.")
    servicios: list[EstadoServicio] = Field(description="Estado de cada servicio dependiente.")
