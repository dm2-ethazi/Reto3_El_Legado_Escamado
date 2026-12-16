"""Esquema HTTP del resumen de un lote de importación."""

from __future__ import annotations

from datetime import datetime
from uuid import UUID

from pydantic import BaseModel, Field

from app.models.sincronizacion import Lote


class LoteEsquema(BaseModel):
    """Resumen del lote confirmado o del error de importación."""

    id: UUID = Field(description="Identificador del lote.")
    origen: str = Field(description="Origen de los datos, por ejemplo potterdb.")
    estado: str = Field(description="Estado del lote: en_curso, completado o fallido.")
    secuencia: int | None = Field(default=None, description="Secuencia monotónica del lote.")
    paginas: int = Field(description="Páginas descargadas.")
    registros: int = Field(description="Registros descargados.")
    aceptados: int = Field(description="Fichas aceptadas.")
    rechazados: int = Field(description="Registros rechazados.")
    huella_paginas: str | None = Field(default=None, description="SHA-256 de las páginas.")
    huella_csv: str | None = Field(default=None, description="SHA-256 del CSV técnico.")
    huella_xml: str | None = Field(default=None, description="SHA-256 del XML del lote.")
    huella_binario: str | None = Field(default=None, description="SHA-256 del binario MessagePack.")
    ruta_binario: str | None = Field(default=None, description="Ruta relativa del binario.")
    detalle: str | None = Field(default=None, description="Motivo del fallo, si lo hubo.")
    iniciado_en: datetime | None = Field(default=None, description="Inicio del lote.")
    confirmado_en: datetime | None = Field(default=None, description="Confirmación del lote.")

    @classmethod
    def desde_dominio(cls, lote: Lote) -> LoteEsquema:
        """Convierte el lote de dominio en su representación HTTP."""
        return cls(
            id=lote.id,
            origen=lote.origen,
            estado=lote.estado,
            secuencia=lote.secuencia,
            paginas=lote.recuento.paginas,
            registros=lote.recuento.registros,
            aceptados=lote.recuento.aceptados,
            rechazados=lote.recuento.rechazados,
            huella_paginas=lote.huella_paginas,
            huella_csv=lote.huella_csv,
            huella_xml=lote.huella_xml,
            huella_binario=lote.huella_binario,
            ruta_binario=lote.ruta_binario,
            detalle=lote.detalle,
            iniciado_en=lote.iniciado_en,
            confirmado_en=lote.confirmado_en,
        )
