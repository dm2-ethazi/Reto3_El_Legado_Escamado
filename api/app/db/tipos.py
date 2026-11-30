"""Adaptación del tipo compuesto `tipo_ubicacion` a objetos de Python.

PostgreSQL devuelve el compuesto como una secuencia de tres campos. Registrando
el tipo en la conexión, psycopg lo convierte a `Ubicacion` al leer y lo vuelve a
serializar como `(latitud, longitud, nombre_lugar)` al escribir, sin necesidad de
construir el ROW a mano en cada consulta.
"""

from __future__ import annotations

from dataclasses import dataclass
from decimal import Decimal

import psycopg
from psycopg.types.composite import CompositeInfo, register_composite


@dataclass(frozen=True, slots=True)
class Ubicacion:
    """Equivalente Python del tipo compuesto `tipo_ubicacion`."""

    latitud: Decimal | None = None
    longitud: Decimal | None = None
    nombre_lugar: str | None = None

    def a_secuencia(self) -> list[object]:
        """Devuelve los campos en el orden en que los declara PostgreSQL."""
        return [self.latitud, self.longitud, self.nombre_lugar]


def registrar_tipos(conexion: psycopg.Connection) -> bool:
    """Registra `tipo_ubicacion` en la conexión.

    Devuelve `False` cuando el tipo todavía no existe, es decir, cuando las
    migraciones no se han aplicado sobre esa base de datos.
    """
    informacion = CompositeInfo.fetch(conexion, "tipo_ubicacion")
    if informacion is None:
        return False
    register_composite(
        informacion,
        conexion,
        factory=Ubicacion,
        make_object=lambda valores, _info: Ubicacion(*valores),
        make_sequence=lambda ubicacion, _info: ubicacion.a_secuencia(),
    )
    return True
