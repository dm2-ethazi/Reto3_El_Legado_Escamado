"""Adaptación del tipo compuesto `tipo_ubicacion` a objetos de Python.

La entidad `Ubicacion` vive en `app.models` y expone `a_secuencia()`. Aquí solo
se registra el tipo en la conexión para que psycopg lo convierta al leer y lo
vuelva a serializar como `(latitud, longitud, nombre_lugar)` al escribir.
"""

from __future__ import annotations

import psycopg
from psycopg.types.composite import CompositeInfo, register_composite

from app.models.ubicacion import Ubicacion

__all__ = ["Ubicacion", "registrar_tipos"]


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
