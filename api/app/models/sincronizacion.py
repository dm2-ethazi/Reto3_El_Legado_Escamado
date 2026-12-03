"""Entidades del proceso de importación de PotterDB (R3-15).

Un `Lote` es una ejecución de la importación: guarda su estado, los recuentos de
la descarga y las huellas de cada artefacto. `Sincronizacion` registra de qué
lote y con qué huella salió cada ficha, lo que permite reimportar conservando el
UUID y sin duplicar registros. `PersonajeImportado` es la fila ya normalizada que
viaja entre el CSV técnico, el XML, el binario y PostgreSQL.
"""

from __future__ import annotations

import json
from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any, Literal
from uuid import UUID

from app.core.exceptions import DatosInvalidosException

EstadoLote = Literal["en_curso", "completado", "fallido"]


@dataclass(frozen=True, slots=True)
class RecuentoLote:
    """Recuentos de una importación; aceptados y rechazados suman los registros."""

    paginas: int = 0
    registros: int = 0
    aceptados: int = 0
    rechazados: int = 0

    def __post_init__(self) -> None:
        for nombre in ("paginas", "registros", "aceptados", "rechazados"):
            valor = getattr(self, nombre)
            if isinstance(valor, bool) or not isinstance(valor, int) or valor < 0:
                raise DatosInvalidosException(
                    f"El recuento '{nombre}' debe ser un entero no negativo."
                )
        if self.aceptados + self.rechazados != self.registros:
            raise DatosInvalidosException(
                "Los registros aceptados y rechazados deben sumar el total del lote."
            )


@dataclass(frozen=True, slots=True)
class Lote:
    """Ejecución de la importación con su estado y las huellas de sus artefactos."""

    id: UUID
    origen: str
    estado: EstadoLote = "en_curso"
    recuento: RecuentoLote = field(default_factory=RecuentoLote)
    huella_paginas: str | None = None
    huella_csv: str | None = None
    huella_xml: str | None = None
    huella_binario: str | None = None
    ruta_binario: str | None = None
    detalle: str | None = None
    iniciado_en: datetime | None = None
    confirmado_en: datetime | None = None

    def __post_init__(self) -> None:
        if not self.origen.strip():
            raise DatosInvalidosException("El origen del lote no puede estar vacío.")
        if self.estado == "completado" and self.confirmado_en is None:
            raise DatosInvalidosException("Un lote completado necesita fecha de confirmación.")
        if self.estado == "fallido" and not (self.detalle or "").strip():
            raise DatosInvalidosException("Un lote fallido necesita el motivo del fallo.")


@dataclass(frozen=True, slots=True)
class PaginaDescargada:
    """Página del origen con el JSON original y su huella SHA-256."""

    numero: int
    url: str
    registros: int
    huella: str
    contenido: Mapping[str, Any]


@dataclass(frozen=True, slots=True)
class PersonajeImportado:
    """Ficha normalizada, antes de escribirla en los almacenes."""

    fuente_id: UUID
    nombre: str
    slug: str
    id: UUID | None = None
    casa: str | None = None
    rol: str | None = None
    descripcion: str | None = None
    nacimiento_provisional: str | None = None
    nacionalidad_provisional: str | None = None
    alias: tuple[str, ...] = ()
    especie: str | None = None
    genero: str | None = None
    imagen_url: str | None = None
    huella: str = ""

    def __post_init__(self) -> None:
        if not self.nombre.strip():
            raise DatosInvalidosException("El nombre importado no puede estar vacío.")
        if not self.slug.strip():
            raise DatosInvalidosException("El slug importado no puede estar vacío.")
        if self.id is not None and not isinstance(self.id, UUID):
            raise DatosInvalidosException("El identificador importado debe ser un UUID.")
        if not isinstance(self.fuente_id, UUID):
            raise DatosInvalidosException("El identificador de origen debe ser un UUID.")

    def a_fila(self) -> dict[str, str]:
        """Aplana la ficha para el CSV técnico; los alias viajan como JSON."""
        if self.id is None:
            raise DatosInvalidosException("La ficha importada aún no tiene identificador.")
        return {
            "id": str(self.id),
            "fuente_id": str(self.fuente_id),
            "nombre": self.nombre,
            "slug": self.slug,
            "casa": self.casa or "",
            "rol": self.rol or "",
            "descripcion": self.descripcion or "",
            "nacimiento_provisional": self.nacimiento_provisional or "",
            "nacionalidad_provisional": self.nacionalidad_provisional or "",
            "alias": json.dumps(list(self.alias), ensure_ascii=False),
            "especie": self.especie or "",
            "genero": self.genero or "",
            "imagen_url": self.imagen_url or "",
            "huella": self.huella,
        }

    @classmethod
    def desde_fila(cls, fila: Mapping[str, str]) -> PersonajeImportado:
        """Reconstruye la ficha desde una fila del CSV técnico."""
        return cls(
            id=UUID(fila["id"]),
            fuente_id=UUID(fila["fuente_id"]),
            nombre=fila["nombre"],
            slug=fila["slug"],
            casa=fila["casa"] or None,
            rol=fila["rol"] or None,
            descripcion=fila["descripcion"] or None,
            nacimiento_provisional=fila["nacimiento_provisional"] or None,
            nacionalidad_provisional=fila["nacionalidad_provisional"] or None,
            alias=tuple(json.loads(fila["alias"] or "[]")),
            especie=fila["especie"] or None,
            genero=fila["genero"] or None,
            imagen_url=fila["imagen_url"] or None,
            huella=fila["huella"],
        )


@dataclass(frozen=True, slots=True)
class Rechazo:
    """Registro descartado en la normalización, con el motivo."""

    fuente_id: str
    motivo: str

    def a_fila(self) -> dict[str, str]:
        """Fila del CSV de rechazos."""
        return {"fuente_id": self.fuente_id, "motivo": self.motivo}


@dataclass(frozen=True, slots=True)
class Sincronizacion:
    """Procedencia de una ficha importada."""

    fuente_id: UUID
    personaje_id: UUID
    huella: str
    lote_id: UUID | None = None
    importado_en: datetime | None = None
