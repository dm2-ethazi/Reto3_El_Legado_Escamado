"""Repositorio PostgreSQL de las operaciones coordinadas entre almacenes.

Registra cada operación antes de escribir en BaseX o en disco y la cierra
después. Una operación en estado PENDIENTE o PARCIAL bloquea las escrituras de
la ficha afectada hasta que se reintenta o se marca como fallida.
"""

from __future__ import annotations

from typing import Any, Protocol
from uuid import UUID

from psycopg.rows import dict_row

from app.core.exceptions import PersistenciaException
from app.models.sincronizacion import OperacionEstado, OperacionPendiente
from app.repositories.base import RepositorioPostgreSQL


class RepositorioOperaciones(Protocol):
    """Contrato inyectable del registro de operaciones pendientes."""

    async def registrar(self, operacion: OperacionPendiente) -> None:
        """Guarda la operación en estado PENDIENTE antes de la escritura."""

    async def actualizar(
        self,
        operacion_id: UUID,
        *,
        estado: OperacionEstado,
        fase: str | None = None,
        intentos: int | None = None,
        ultimo_error: str | None = None,
        datos_operacion: dict[str, Any] | None = None,
    ) -> None:
        """Actualiza fase, estado, intentos y error de la operación."""

    async def hay_pendiente(self, personaje_id: UUID) -> bool:
        """Indica si la ficha tiene una operación sin completar."""


class RepositorioOperacionesPostgreSQL(RepositorioPostgreSQL):
    """Implementación sobre la tabla `operaciones_pendientes`."""

    async def registrar(self, operacion: OperacionPendiente) -> None:
        """Inserta la operación antes de iniciar la escritura."""
        async with (
            self._conexion() as conexion,
            conexion.cursor() as cursor,
        ):
            await cursor.execute(
                """
                INSERT INTO operaciones_pendientes (
                    operacion_id, lote_id, personaje_id, fase, estado, version,
                    datos_operacion, intentos, ultimo_error
                )
                VALUES (%s, %s, %s, %s, %s, %s, %s::jsonb, %s, %s)
                """,
                (
                    operacion.operacion_id,
                    operacion.lote_id,
                    operacion.personaje_id,
                    operacion.fase,
                    operacion.estado,
                    operacion.version,
                    _json(operacion.datos_operacion),
                    operacion.intentos,
                    operacion.ultimo_error,
                ),
            )

    async def actualizar(
        self,
        operacion_id: UUID,
        *,
        estado: OperacionEstado,
        fase: str | None = None,
        intentos: int | None = None,
        ultimo_error: str | None = None,
        datos_operacion: dict[str, Any] | None = None,
    ) -> None:
        """Cierra o actualiza la operación registrada."""
        async with (
            self._conexion() as conexion,
            conexion.cursor() as cursor,
        ):
            await cursor.execute(
                """
                UPDATE operaciones_pendientes
                   SET estado = %s,
                       fase = COALESCE(%s, fase),
                       intentos = COALESCE(%s, intentos),
                       ultimo_error = %s,
                       datos_operacion = COALESCE(%s::jsonb, datos_operacion),
                       actualizado_en = now()
                 WHERE operacion_id = %s
                """,
                (
                    estado,
                    fase,
                    intentos,
                    ultimo_error,
                    None if datos_operacion is None else _json(datos_operacion),
                    operacion_id,
                ),
            )
            if cursor.rowcount != 1:
                raise PersistenciaException(
                    f"No existe la operación pendiente {operacion_id} que se quiere actualizar."
                )

    async def hay_pendiente(self, personaje_id: UUID) -> bool:
        """Comprueba si la ficha tiene una operación PENDIENTE o PARCIAL."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(
                """
                SELECT 1
                  FROM operaciones_pendientes
                 WHERE personaje_id = %s AND estado IN ('PENDIENTE', 'PARCIAL')
                 LIMIT 1
                """,
                (personaje_id,),
            )
            return await cursor.fetchone() is not None

    async def obtener_lote(self, lote_id: UUID) -> OperacionPendiente | None:
        """Devuelve la última operación registrada para un lote, si existe."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(
                """
                SELECT operacion_id, lote_id, personaje_id, fase, estado, version,
                       datos_operacion, intentos, ultimo_error, actualizado_en
                  FROM operaciones_pendientes
                 WHERE lote_id = %s
                 ORDER BY actualizado_en DESC
                 LIMIT 1
                """,
                (lote_id,),
            )
            fila = await cursor.fetchone()
        if fila is None:
            return None
        return OperacionPendiente(
            operacion_id=fila["operacion_id"],
            lote_id=fila["lote_id"],
            personaje_id=fila["personaje_id"],
            fase=fila["fase"],
            estado=fila["estado"],
            version=fila["version"],
            datos_operacion=fila["datos_operacion"] or {},
            intentos=fila["intentos"],
            ultimo_error=fila["ultimo_error"],
            actualizado_en=fila["actualizado_en"],
        )


def _json(datos: Any) -> str:
    """Serializa los datos de la operación para la columna JSONB."""
    import json

    return json.dumps(dict(datos or {}), ensure_ascii=False, default=str)
