"""Repositorio PostgreSQL de los metadatos multimedia.

Solo guarda rutas y metadatos; el contenido lo escribe `ServicioMultimedia` en
el almacén de archivos. El reemplazo del retrato borra la fila anterior en la
misma transacción, así el índice parcial `medios_un_perfil_por_personaje` nunca
se incumple y la API devuelve la ruta antigua para retirar su archivo.
"""

from __future__ import annotations

from collections.abc import Iterable, Mapping
from dataclasses import replace
from typing import Any, Protocol
from uuid import UUID

from psycopg.rows import dict_row

from app.core.exceptions import PersistenciaException
from app.models.multimedia import Imagen
from app.repositories.base import RepositorioPostgreSQL

_SELECCION = """
SELECT id, personaje_id, tipo, mime, bytes, ruta, ancho, alto, creado_en
  FROM medios
"""


class RepositorioMultimedia(Protocol):
    """Contrato inyectable del almacén de metadatos multimedia."""

    async def listar(self, personaje_id: UUID) -> list[Imagen]:
        """Devuelve los medios de una ficha, con el retrato vigente primero."""

    async def obtener(self, medio_id: UUID) -> Imagen | None:
        """Devuelve el medio o `None` si no existe."""

    async def guardar(self, imagen: Imagen) -> tuple[Imagen, str | None]:
        """Guarda el medio y devuelve la entidad y la ruta del retrato sustituido."""

    async def retratos(self, personajes: Iterable[UUID]) -> dict[UUID, Imagen]:
        """Devuelve el retrato vigente de cada ficha, indexado por personaje."""


def _desde_fila(fila: Mapping[str, Any]) -> Imagen:
    """Reconstruye la entidad a partir de una fila de PostgreSQL."""
    return Imagen(
        id=fila["id"],
        personaje_id=fila["personaje_id"],
        tipo=fila["tipo"],
        mime=fila["mime"],
        bytes=fila["bytes"],
        ruta=fila["ruta"],
        ancho=fila["ancho"],
        alto=fila["alto"],
        fecha=fila["creado_en"],
    )


class RepositorioMultimediaPostgreSQL(RepositorioPostgreSQL):
    """Implementación real sobre la tabla `medios` de R3-17."""

    async def listar(self, personaje_id: UUID) -> list[Imagen]:
        """Lista los medios de la ficha dejando el retrato vigente en primer lugar."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(
                f"""{_SELECCION}
                 WHERE personaje_id = %s
                 ORDER BY CASE tipo WHEN 'perfil' THEN 0 ELSE 1 END, creado_en, id
                """,
                (personaje_id,),
            )
            filas = await cursor.fetchall()
        return [_desde_fila(fila) for fila in filas]

    async def obtener(self, medio_id: UUID) -> Imagen | None:
        """Consulta un medio por su UUID."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(f"{_SELECCION} WHERE id = %s", (medio_id,))
            fila = await cursor.fetchone()
        return None if fila is None else _desde_fila(fila)

    async def retratos(self, personajes: Iterable[UUID]) -> dict[UUID, Imagen]:
        """Devuelve el retrato vigente de cada ficha en una sola consulta."""
        identificadores = list(personajes)
        if not identificadores:
            return {}
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(
                f"{_SELECCION} WHERE tipo = 'perfil' AND personaje_id = ANY(%s)",
                (identificadores,),
            )
            filas = await cursor.fetchall()
        return {fila["personaje_id"]: _desde_fila(fila) for fila in filas}

    async def guardar(self, imagen: Imagen) -> tuple[Imagen, str | None]:
        """Inserta el medio; si es un retrato, sustituye el vigente en la transacción."""
        imagen.validar()
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            anterior: str | None = None
            if imagen.tipo == "perfil":
                await cursor.execute(
                    "DELETE FROM medios WHERE personaje_id = %s AND tipo = 'perfil' RETURNING ruta",
                    (imagen.personaje_id,),
                )
                fila_anterior = await cursor.fetchone()
                if fila_anterior is not None:
                    anterior = fila_anterior["ruta"]
            await cursor.execute(
                """
                INSERT INTO medios (personaje_id, tipo, mime, bytes, ruta, ancho, alto)
                VALUES (%s, %s, %s, %s, %s, %s, %s)
                RETURNING id, creado_en
                """,
                (
                    imagen.personaje_id,
                    imagen.tipo,
                    imagen.mime,
                    imagen.bytes,
                    imagen.ruta,
                    imagen.ancho,
                    imagen.alto,
                ),
            )
            fila = await cursor.fetchone()
            if fila is None:
                raise PersistenciaException("No se pudo guardar el medio de la ficha.")
        guardada = replace(imagen, id=fila["id"], fecha=fila["creado_en"])
        return guardada, anterior
