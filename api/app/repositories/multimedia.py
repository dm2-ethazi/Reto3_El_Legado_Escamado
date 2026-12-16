"""Repositorio PostgreSQL de los metadatos multimedia.

Solo guarda rutas y metadatos; el contenido lo escribe `ServicioMultimedia` en
el almacén de archivos. El reemplazo del retrato borra la fila anterior en la
misma transacción, así el índice parcial `medios_un_perfil_por_personaje` nunca
se incumple y la API devuelve la ruta antigua para retirar su archivo.

Desde R3-25 la misma tabla guarda imágenes y vídeos: el MIME decide qué entidad
se reconstruye, y la huella SHA-256 permite cotejar la fila con su archivo.
"""

from __future__ import annotations

from collections.abc import Iterable, Mapping
from dataclasses import replace
from typing import Any, Protocol
from uuid import UUID

from psycopg.rows import dict_row

from app.core.exceptions import PersistenciaException
from app.models.multimedia import Imagen, Medio, Video
from app.repositories.base import RepositorioPostgreSQL

_SELECCION = """
SELECT id, personaje_id, tipo, mime, bytes, ruta, ancho, alto,
       duracion_segundos, huella, creado_en, revision
  FROM medios
"""


class RepositorioMultimedia(Protocol):
    """Contrato inyectable del almacén de metadatos multimedia."""

    async def listar(self, personaje_id: UUID) -> list[Medio]:
        """Devuelve los medios de una ficha, con el retrato vigente primero."""

    async def obtener(self, medio_id: UUID) -> Medio | None:
        """Devuelve el medio o `None` si no existe."""

    async def guardar(self, medio: Medio) -> tuple[Medio, str | None]:
        """Guarda el medio y devuelve la entidad y la ruta del retrato sustituido."""

    async def eliminar(self, medio_id: UUID) -> str | None:
        """Borra la fila del medio y devuelve su ruta, o `None` si no existía."""

    async def retratos(self, personajes: Iterable[UUID]) -> dict[UUID, Imagen]:
        """Devuelve el retrato vigente de cada ficha, indexado por personaje."""

    async def rutas(self) -> set[str]:
        """Devuelve las rutas de todos los medios registrados."""


def _desde_fila(fila: Mapping[str, Any]) -> Medio:
    """Reconstruye la entidad a partir de una fila de PostgreSQL."""
    if fila["tipo"] == "video":
        return Video(
            id=fila["id"],
            personaje_id=fila["personaje_id"],
            mime=fila["mime"],
            bytes=fila["bytes"],
            ruta=fila["ruta"],
            fecha=fila["creado_en"],
            huella=fila["huella"],
            duracion_segundos=float(fila["duracion_segundos"]),
            revision=fila["revision"],
        )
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
        huella=fila["huella"],
        revision=fila["revision"],
    )


class RepositorioMultimediaPostgreSQL(RepositorioPostgreSQL):
    """Implementación real sobre la tabla `medios` de R3-17 y R3-25."""

    async def listar(self, personaje_id: UUID) -> list[Medio]:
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

    async def obtener(self, medio_id: UUID) -> Medio | None:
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

    async def rutas(self) -> set[str]:
        """Devuelve las rutas registradas, para cotejarlas con el almacén."""
        async with (
            self._conexion() as conexion,
            conexion.cursor() as cursor,
        ):
            await cursor.execute("SELECT ruta FROM medios")
            return {fila[0] for fila in await cursor.fetchall()}

    async def eliminar(self, medio_id: UUID) -> str | None:
        """Borra la fila del medio y devuelve su ruta para retirar el archivo."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute("DELETE FROM medios WHERE id = %s RETURNING ruta", (medio_id,))
            fila = await cursor.fetchone()
        return None if fila is None else fila["ruta"]

    async def guardar(self, medio: Medio) -> tuple[Medio, str | None]:
        """Inserta el medio; si es un retrato, sustituye el vigente en la transacción."""
        medio.validar()
        es_imagen = isinstance(medio, Imagen)
        tipo = medio.tipo if es_imagen else "video"
        anterior: str | None = None
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            if tipo == "perfil":
                await cursor.execute(
                    "DELETE FROM medios WHERE personaje_id = %s AND tipo = 'perfil' RETURNING ruta",
                    (medio.personaje_id,),
                )
                fila_anterior = await cursor.fetchone()
                if fila_anterior is not None:
                    anterior = fila_anterior["ruta"]
            await cursor.execute(
                """
                INSERT INTO medios (
                    personaje_id, tipo, mime, bytes, ruta, ancho, alto,
                    duracion_segundos, huella
                )
                VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)
                RETURNING id, creado_en, revision
                """,
                (
                    medio.personaje_id,
                    tipo,
                    medio.mime,
                    medio.bytes,
                    medio.ruta,
                    medio.ancho if es_imagen else None,
                    medio.alto if es_imagen else None,
                    None if es_imagen else medio.duracion_segundos,
                    medio.huella,
                ),
            )
            fila = await cursor.fetchone()
            if fila is None:
                raise PersistenciaException("No se pudo guardar el medio de la ficha.")
        guardado = replace(medio, id=fila["id"], fecha=fila["creado_en"], revision=fila["revision"])
        return guardado, anterior
