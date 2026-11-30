"""Esquema del contrato de error compartido por todos los endpoints."""

from __future__ import annotations

from pydantic import BaseModel, Field


class RespuestaError(BaseModel):
    """Cuerpo homogéneo de cualquier respuesta de error."""

    status: int = Field(description="Código HTTP real de la respuesta.")
    error: str = Field(description="Código de error estable del contrato.")
    message: str = Field(description="Mensaje legible para el usuario.")
    request_id: str = Field(description="Identificador de la petición, también en X-Request-ID.")
