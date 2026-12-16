"""Repositorio PostgreSQL de fichas de personaje.

Traduce entre la entidad `Personaje` y las tablas `personajes`, `casas` y
`nacionalidades_confirmadas`. Todo el SQL es parametrizado y el bloqueo
optimista usa la columna `version`, que incrementa un disparador de PostgreSQL.
"""

from __future__ import annotations

from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from typing import Any, Protocol
from uuid import UUID

from psycopg.rows import dict_row

from app.core.exceptions import (
    ConflictoDatosException,
    DatosInvalidosException,
    PersistenciaException,
    PersonajeNoEncontradoException,
)
from app.models.casa import Casa
from app.models.personaje import Personaje, normalizar_texto
from app.models.ubicacion import Ubicacion
from app.repositories.base import RepositorioPostgreSQL

MAXIMO_TAMANO_PAGINA = 100
_SELECCION = """
SELECT p.id,
       p.fuente_id,
       p.slug,
       p.nombre,
       c.nombre AS casa,
       p.rol,
       p.descripcion,
       p.fechanac_confirmada,
       p.fechanac_provisional,
       p.nacionalidad_provisional,
       p.especie,
       p.genero,
       p.imagen_url,
       (p.ubicacion_muggle).latitud AS latitud,
       (p.ubicacion_muggle).longitud AS longitud,
       (p.ubicacion_muggle).nombre_lugar AS nombre_lugar,
       (p.ubicacion_muggle).actualizada_en AS ubicacion_actualizada_en,
       (p.ubicacion_muggle).origen AS ubicacion_origen,
       p.version,
       p.creado_en,
       p.actualizado_en,
       COALESCE(
           (
               SELECT array_agg(n.nacionalidad ORDER BY n.nacionalidad)
                 FROM nacionalidades_confirmadas n
                WHERE n.personaje_id = p.id
           ),
           ARRAY[]::varchar[]
       ) AS nacionalidades,
       COALESCE(
           (
               SELECT array_agg(a.alias ORDER BY a.alias)
                 FROM alias_personajes a
                WHERE a.personaje_id = p.id
           ),
           ARRAY[]::varchar[]
       ) AS alias
  FROM personajes p
  LEFT JOIN casas c ON c.id = p.casa_id
"""

_COLUMNAS_ESCRITURA = """
    fuente_id, slug, nombre, casa_id, rol, descripcion, fechanac_confirmada,
    fechanac_provisional, nacionalidad_provisional, especie, genero, imagen_url,
    ubicacion_muggle
"""


@dataclass(frozen=True, slots=True)
class FiltrosPersonajes:
    """Criterios del listado; los filtros vacíos no restringen la consulta."""

    nombre: str | None = None
    casa: str | None = None
    rol: str | None = None
    especie: str | None = None
    alias: str | None = None
    pagina: int = 1
    tamano: int = 20

    def __post_init__(self) -> None:
        if self.pagina < 1:
            raise DatosInvalidosException("La página debe ser mayor o igual que 1.")
        if not 1 <= self.tamano <= MAXIMO_TAMANO_PAGINA:
            raise DatosInvalidosException(
                f"El tamaño de página debe estar entre 1 y {MAXIMO_TAMANO_PAGINA}."
            )
        for campo in ("nombre", "casa", "rol", "especie", "alias"):
            valor = getattr(self, campo)
            if valor is not None:
                object.__setattr__(self, campo, valor.strip() or None)


class RepositorioPersonajes(Protocol):
    """Contrato inyectable del almacén de fichas."""

    async def listar(self, filtros: FiltrosPersonajes) -> tuple[list[Personaje], int]:
        """Devuelve la página solicitada y el total de coincidencias."""

    async def obtener(self, identificador: UUID) -> Personaje | None:
        """Devuelve la ficha o `None` si no existe."""

    async def insertar(self, personaje: Personaje) -> Personaje:
        """Crea la ficha y devuelve la entidad con identidad y versión."""

    async def actualizar(self, personaje: Personaje, version_esperada: int) -> Personaje:
        """Actualiza con bloqueo optimista y devuelve la entidad resultante."""

    async def eliminar(self, identificador: UUID) -> bool:
        """Borra la ficha; devuelve si existía."""

    async def registrar_cambios_locales(
        self,
        personaje_id: UUID,
        campos: Iterable[str],
        estados: Mapping[str, str] | None = None,
    ) -> None:
        """Marca en CONTROL_CAMPOS los campos editados desde la API."""

    async def listar_todos(self) -> list[Personaje]:
        """Devuelve todas las fichas ordenadas para la exportación CSV."""


def _desde_fila(fila: Mapping[str, Any]) -> Personaje:
    """Reconstruye la entidad a partir de una fila de PostgreSQL."""
    latitud = fila["latitud"]
    ubicacion = (
        Ubicacion(
            latitud,
            fila["longitud"],
            fila["nombre_lugar"],
            fila["ubicacion_actualizada_en"],
            fila["ubicacion_origen"],
        )
        if latitud is not None
        else None
    )
    return Personaje(
        id=fila["id"],
        fuente_id=fila["fuente_id"],
        slug=fila["slug"],
        nombre=fila["nombre"],
        casa=Casa(nombre=fila["casa"]) if fila["casa"] is not None else None,
        rol=fila["rol"],
        descripcion=fila["descripcion"],
        nacimiento=fila["fechanac_confirmada"],
        nacimiento_provisional=fila["fechanac_provisional"],
        nacionalidad=tuple(fila["nacionalidades"] or ()),
        alias=tuple(fila["alias"] or ()),
        nacionalidad_provisional=fila["nacionalidad_provisional"],
        especie=fila["especie"],
        genero=fila["genero"],
        imagen_url=fila["imagen_url"],
        ubicacion_muggle=ubicacion,
        version=fila["version"],
        creado_en=fila["creado_en"],
        actualizado_en=fila["actualizado_en"],
    )


def _parametros_ubicacion(ubicacion: Ubicacion | None) -> tuple[str, list[object]]:
    """Devuelve el fragmento SQL y sus parámetros para el compuesto GPS."""
    if ubicacion is None:
        return "NULL::tipo_ubicacion", []
    ubicacion.validar()
    return "ROW(%s, %s, %s, %s, %s)::tipo_ubicacion", [
        ubicacion.latitud,
        ubicacion.longitud,
        ubicacion.nombre_lugar,
        ubicacion.actualizada_en,
        ubicacion.origen,
    ]


def _condiciones(filtros: FiltrosPersonajes) -> tuple[list[str], list[object]]:
    """Compone las condiciones combinables del listado."""
    condiciones: list[str] = []
    parametros: list[object] = []
    if filtros.nombre is not None:
        condiciones.append("unaccent(lower(p.nombre)) LIKE %s")
        parametros.append(f"%{normalizar_texto(filtros.nombre)}%")
    if filtros.casa is not None:
        condiciones.append("c.nombre = %s")
        parametros.append(filtros.casa)
    if filtros.rol is not None:
        condiciones.append("lower(p.rol) = lower(%s)")
        parametros.append(filtros.rol)
    if filtros.especie is not None:
        condiciones.append("lower(p.especie) = lower(%s)")
        parametros.append(filtros.especie)
    if filtros.alias is not None:
        condiciones.append(
            "EXISTS (SELECT 1 FROM alias_personajes ap WHERE ap.personaje_id = p.id"
            " AND unaccent(lower(ap.alias)) LIKE %s)"
        )
        parametros.append(f"%{normalizar_texto(filtros.alias)}%")
    return condiciones, parametros


class RepositorioPersonajesPostgreSQL(RepositorioPostgreSQL):
    """Implementación real sobre las tablas de R3-04."""

    async def listar(self, filtros: FiltrosPersonajes) -> tuple[list[Personaje], int]:
        """Lista con filtros combinables, orden alfabético y paginación real."""
        condiciones, parametros = _condiciones(filtros)
        where = f" WHERE {' AND '.join(condiciones)}" if condiciones else ""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(
                "SELECT count(*) AS total FROM personajes p "
                f"LEFT JOIN casas c ON c.id = p.casa_id{where}",
                parametros,
            )
            fila_total = await cursor.fetchone()
            total = int(fila_total["total"]) if fila_total is not None else 0
            await cursor.execute(
                f"{_SELECCION}{where} ORDER BY lower(p.nombre), p.id LIMIT %s OFFSET %s",
                [*parametros, filtros.tamano, (filtros.pagina - 1) * filtros.tamano],
            )
            filas = await cursor.fetchall()
        return [_desde_fila(fila) for fila in filas], total

    async def obtener(self, identificador: UUID) -> Personaje | None:
        """Consulta una ficha por su UUID interno."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            return await self._obtener_en(cursor, identificador)

    async def insertar(self, personaje: Personaje) -> Personaje:
        """Inserta la ficha y sus nacionalidades confirmadas en una transacción."""
        personaje.validar()
        fragmento, parametros_ubicacion = _parametros_ubicacion(personaje.ubicacion_muggle)
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            casa_id = await self._casa_id(cursor, personaje)
            await cursor.execute(
                f"""
                INSERT INTO personajes ({_COLUMNAS_ESCRITURA})
                VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, {fragmento})
                RETURNING id
                """,
                [
                    personaje.fuente_id,
                    personaje.slug,
                    personaje.nombre,
                    casa_id,
                    personaje.rol,
                    personaje.descripcion,
                    personaje.nacimiento,
                    personaje.nacimiento_provisional,
                    personaje.nacionalidad_provisional,
                    personaje.especie,
                    personaje.genero,
                    personaje.imagen_url,
                    *parametros_ubicacion,
                ],
            )
            fila = await cursor.fetchone()
            if fila is None:
                raise PersistenciaException("No se pudo crear la ficha del personaje.")
            identificador = fila["id"]
            await self._guardar_nacionalidades(cursor, identificador, personaje.nacionalidad)
            await self._guardar_alias(cursor, identificador, personaje.alias)
            creado = await self._obtener_en(cursor, identificador)
        if creado is None:
            raise PersistenciaException("No se pudo leer la ficha recién creada.")
        return creado

    async def actualizar(self, personaje: Personaje, version_esperada: int) -> Personaje:
        """Actualiza con bloqueo optimista y sincroniza las nacionalidades."""
        personaje.validar()
        if personaje.id is None:
            raise DatosInvalidosException("La ficha que se quiere actualizar no tiene UUID.")
        fragmento, parametros_ubicacion = _parametros_ubicacion(personaje.ubicacion_muggle)
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            casa_id = await self._casa_id(cursor, personaje)
            await cursor.execute(
                f"""
                UPDATE personajes
                   SET fuente_id = %s,
                       slug = %s,
                       nombre = %s,
                       casa_id = %s,
                       rol = %s,
                       descripcion = %s,
                       fechanac_confirmada = %s,
                       fechanac_provisional = %s,
                       nacionalidad_provisional = %s,
                       especie = %s,
                       genero = %s,
                       imagen_url = %s,
                       ubicacion_muggle = {fragmento}
                 WHERE id = %s AND version = %s
                RETURNING id
                """,
                [
                    personaje.fuente_id,
                    personaje.slug,
                    personaje.nombre,
                    casa_id,
                    personaje.rol,
                    personaje.descripcion,
                    personaje.nacimiento,
                    personaje.nacimiento_provisional,
                    personaje.nacionalidad_provisional,
                    personaje.especie,
                    personaje.genero,
                    personaje.imagen_url,
                    *parametros_ubicacion,
                    personaje.id,
                    version_esperada,
                ],
            )
            if await cursor.fetchone() is None:
                await self._comprobar_conflicto(cursor, personaje.id, version_esperada)
            await cursor.execute(
                "DELETE FROM nacionalidades_confirmadas WHERE personaje_id = %s",
                (personaje.id,),
            )
            await self._guardar_nacionalidades(cursor, personaje.id, personaje.nacionalidad)
            await cursor.execute(
                "DELETE FROM alias_personajes WHERE personaje_id = %s",
                (personaje.id,),
            )
            await self._guardar_alias(cursor, personaje.id, personaje.alias)
            actualizado = await self._obtener_en(cursor, personaje.id)
        if actualizado is None:
            raise PersistenciaException("No se pudo leer la ficha actualizada.")
        return actualizado

    async def eliminar(self, identificador: UUID) -> bool:
        """Da de baja la ficha y deja la marca persistente en IDENTIDADES."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute("SELECT fuente_id FROM personajes WHERE id = %s", (identificador,))
            fila = await cursor.fetchone()
            if fila is None:
                return False
            if fila["fuente_id"] is not None:
                await cursor.execute(
                    """
                    INSERT INTO identidades (fuente_id, personaje_id, baja_en)
                    VALUES (%s, %s, now())
                    ON CONFLICT (fuente_id) DO UPDATE SET
                        personaje_id = EXCLUDED.personaje_id,
                        baja_en = now()
                    """,
                    (fila["fuente_id"], identificador),
                )
            await cursor.execute(
                "DELETE FROM personajes WHERE id = %s RETURNING id", (identificador,)
            )
            return await cursor.fetchone() is not None

    async def registrar_cambios_locales(
        self,
        personaje_id: UUID,
        campos: Iterable[str],
        estados: Mapping[str, str] | None = None,
    ) -> None:
        """Marca en CONTROL_CAMPOS los campos editados desde la API."""
        lista = sorted(set(campos))
        if not lista:
            return
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute("SELECT version FROM personajes WHERE id = %s", (personaje_id,))
            fila = await cursor.fetchone()
            if fila is None:
                raise PersonajeNoEncontradoException(
                    f"No existe la ficha del personaje {personaje_id}."
                )
            for campo in lista:
                estado = (estados or {}).get(campo, "presente")
                await cursor.execute(
                    """
                    INSERT INTO control_campos (
                        personaje_id, campo, modificado_localmente, modificado_en,
                        version, estado_valor
                    ) VALUES (%s, %s, true, now(), %s, %s)
                    ON CONFLICT (personaje_id, campo) DO UPDATE SET
                        modificado_localmente = true,
                        modificado_en = now(),
                        version = EXCLUDED.version,
                        estado_valor = EXCLUDED.estado_valor
                    """,
                    (personaje_id, campo, fila["version"], estado),
                )

    async def listar_todos(self) -> list[Personaje]:
        """Devuelve todas las fichas ordenadas para la exportación CSV."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(f"{_SELECCION} ORDER BY lower(p.nombre), p.id")
            filas = await cursor.fetchall()
        return [_desde_fila(fila) for fila in filas]

    async def _obtener_en(self, cursor: Any, identificador: UUID) -> Personaje | None:
        """Consulta una ficha reutilizando el cursor de la transacción actual."""
        await cursor.execute(f"{_SELECCION} WHERE p.id = %s", (identificador,))
        fila = await cursor.fetchone()
        return None if fila is None else _desde_fila(fila)

    async def _casa_id(self, cursor: Any, personaje: Personaje) -> UUID | None:
        """Resuelve el nombre de la casa a su clave; falla si no existe."""
        if personaje.casa is None:
            return None
        await cursor.execute("SELECT id FROM casas WHERE nombre = %s", (personaje.casa.nombre,))
        fila = await cursor.fetchone()
        if fila is None:
            raise DatosInvalidosException(f"La casa '{personaje.casa.nombre}' no existe.")
        return fila["id"]

    async def _guardar_nacionalidades(
        self, cursor: Any, identificador: UUID, nacionalidades: tuple[str, ...]
    ) -> None:
        """Inserta las nacionalidades confirmadas de la ficha."""
        for nacionalidad in nacionalidades:
            await cursor.execute(
                """
                INSERT INTO nacionalidades_confirmadas (personaje_id, nacionalidad)
                VALUES (%s, %s)
                """,
                (identificador, nacionalidad),
            )

    async def _guardar_alias(
        self, cursor: Any, identificador: UUID, alias: tuple[str, ...]
    ) -> None:
        """Inserta los alias confirmados de la ficha."""
        for valor in alias:
            await cursor.execute(
                """
                INSERT INTO alias_personajes (personaje_id, alias)
                VALUES (%s, %s)
                """,
                (identificador, valor),
            )

    async def _comprobar_conflicto(
        self, cursor: Any, identificador: UUID, version_esperada: int
    ) -> None:
        """Distingue entre ficha inexistente y versión desactualizada."""
        await cursor.execute("SELECT version FROM personajes WHERE id = %s", (identificador,))
        fila = await cursor.fetchone()
        if fila is None:
            raise PersonajeNoEncontradoException(
                f"No existe la ficha del personaje {identificador}."
            )
        raise ConflictoDatosException(
            f"La versión esperada era {version_esperada} y la actual es {fila['version']}."
        )
