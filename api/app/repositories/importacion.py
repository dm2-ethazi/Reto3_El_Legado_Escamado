"""Repositorio de importación: lotes, páginas, sincronizaciones y upsert.

El upsert por `fuente_id` conserva lo que el usuario ya confirmó o rellenó:
nunca pisa la casa, el rol, la descripción, la especie, el género ni la imagen
que ya tenían valor, mantiene el slug y el GPS locales, y sólo escribe la fecha
y la nacionalidad provisionales mientras no estén confirmadas. Los alias se
añaden sin borrar los locales y la ficha conserva siempre su UUID.
"""

from __future__ import annotations

from collections.abc import Iterable, Sequence
from typing import Any, Protocol
from uuid import UUID

from psycopg.rows import dict_row

from app.core.exceptions import (
    DatosInvalidosException,
    PersistenciaException,
)
from app.db.basex import AdaptadorBaseX
from app.importacion.xml_lote import ruta_documento
from app.models.sincronizacion import Lote, PaginaDescargada, PersonajeImportado, RecuentoLote
from app.repositories.base import RepositorioPostgreSQL
from app.xml.esquema import leer_esquema_lote

_SELECCION_LOTE = """
SELECT id, origen, estado, paginas, registros, aceptados, rechazados,
       huella_paginas, huella_csv, huella_xml, huella_binario, ruta_binario,
       detalle, iniciado_en, confirmado_en
  FROM lotes
"""

_UPSERT_PERSONAJE = """
INSERT INTO personajes (
    id, fuente_id, slug, nombre, casa_id, rol, descripcion,
    fechanac_provisional, nacionalidad_provisional, especie, genero, imagen_url
) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
ON CONFLICT (fuente_id) DO UPDATE SET
    nombre = EXCLUDED.nombre,
    casa_id = COALESCE(personajes.casa_id, EXCLUDED.casa_id),
    rol = COALESCE(personajes.rol, EXCLUDED.rol),
    descripcion = COALESCE(personajes.descripcion, EXCLUDED.descripcion),
    fechanac_provisional = CASE
        WHEN personajes.fechanac_confirmada IS NULL THEN EXCLUDED.fechanac_provisional
        ELSE NULL
    END,
    nacionalidad_provisional = EXCLUDED.nacionalidad_provisional,
    especie = COALESCE(personajes.especie, EXCLUDED.especie),
    genero = COALESCE(personajes.genero, EXCLUDED.genero),
    imagen_url = COALESCE(personajes.imagen_url, EXCLUDED.imagen_url)
RETURNING id
"""

# El disparador sólo limpia la provisional al insertar una nacionalidad, así que
# una reimportación podría reintroducirla. Este UPDATE la vuelve a vaciar en las
# fichas que ya tienen nacionalidades confirmadas.
_LIMPIAR_NACIONALIDAD_PROVISIONAL = """
UPDATE personajes p
   SET nacionalidad_provisional = NULL
 WHERE p.id = ANY(%s)
   AND p.nacionalidad_provisional IS NOT NULL
   AND EXISTS (
       SELECT 1 FROM nacionalidades_confirmadas n WHERE n.personaje_id = p.id
   )
"""

_UPSERT_ALIAS = """
INSERT INTO alias_personajes (personaje_id, alias)
VALUES (%s, %s)
ON CONFLICT DO NOTHING
"""

_UPSERT_SINCRONIZACION = """
INSERT INTO sincronizaciones (fuente_id, personaje_id, lote_id, huella)
VALUES (%s, %s, %s, %s)
ON CONFLICT (fuente_id) DO UPDATE SET
    personaje_id = EXCLUDED.personaje_id,
    lote_id = EXCLUDED.lote_id,
    huella = EXCLUDED.huella,
    importado_en = now()
"""


class RepositorioImportacion(Protocol):
    """Contrato inyectable del almacén de lotes y del upsert de fichas."""

    async def crear_lote(self, lote: Lote) -> Lote:
        """Registra el lote en estado `en_curso`."""

    async def mapa_identificadores(self, fuentes: Iterable[UUID]) -> dict[UUID, UUID]:
        """Devuelve el UUID interno de las fichas que ya existen por `fuente_id`."""

    async def slugs_ocupados(self) -> dict[str, UUID | None]:
        """Devuelve los slugs en uso con el `fuente_id` de su dueño, si lo tiene."""

    async def confirmar_lote(
        self,
        lote: Lote,
        paginas: Sequence[PaginaDescargada],
        personajes: Sequence[PersonajeImportado],
    ) -> None:
        """Escribe fichas, páginas y sincronizaciones y confirma el lote de una vez."""

    async def marcar_fallido(self, lote_id: UUID, motivo: str) -> None:
        """Deja el lote en `fallido` con el motivo, sin tocar ninguna ficha."""

    async def obtener_lote(self, lote_id: UUID) -> Lote | None:
        """Devuelve el lote registrado o `None` si no existe."""

    async def identificadores_del_lote(self, lote_id: UUID) -> set[UUID]:
        """Devuelve los UUID de las fichas que el lote dejó en PostgreSQL."""


class AlmacenXMLLote(Protocol):
    """Contrato del almacén del documento XML del lote."""

    async def guardar_lote(self, lote_id: UUID, documento: str) -> None:
        """Valida el documento contra su XSD y lo guarda."""

    async def existe_lote(self, lote_id: UUID) -> bool:
        """Indica si el documento del lote está en la base XML."""


def _lote_desde_fila(fila: dict[str, Any]) -> Lote:
    """Reconstruye el lote desde una fila de PostgreSQL."""
    return Lote(
        id=fila["id"],
        origen=str(fila["origen"]),
        estado=fila["estado"],
        recuento=RecuentoLote(
            paginas=int(fila["paginas"]),
            registros=int(fila["registros"]),
            aceptados=int(fila["aceptados"]),
            rechazados=int(fila["rechazados"]),
        ),
        huella_paginas=fila["huella_paginas"],
        huella_csv=fila["huella_csv"],
        huella_xml=fila["huella_xml"],
        huella_binario=fila["huella_binario"],
        ruta_binario=fila["ruta_binario"],
        detalle=fila["detalle"],
        iniciado_en=fila["iniciado_en"],
        confirmado_en=fila["confirmado_en"],
    )


class RepositorioImportacionPostgreSQL(RepositorioPostgreSQL):
    """Implementación real sobre las tablas de la migración 004."""

    async def crear_lote(self, lote: Lote) -> Lote:
        """Registra el lote en estado `en_curso`."""
        async with (
            self._conexion() as conexion,
            conexion.cursor() as cursor,
        ):
            await cursor.execute(
                "INSERT INTO lotes (id, origen, estado) VALUES (%s, %s, 'en_curso')",
                (lote.id, lote.origen),
            )
        registrado = await self.obtener_lote(lote.id)
        if registrado is None:
            raise PersistenciaException("No se pudo registrar el lote de importación.")
        return registrado

    async def mapa_identificadores(self, fuentes: Iterable[UUID]) -> dict[UUID, UUID]:
        """Consulta en bloque los UUID internos de las fuentes indicadas."""
        lista = list(fuentes)
        if not lista:
            return {}
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(
                "SELECT fuente_id, id FROM personajes WHERE fuente_id = ANY(%s)", (lista,)
            )
            return {fila["fuente_id"]: fila["id"] for fila in await cursor.fetchall()}

    async def slugs_ocupados(self) -> dict[str, UUID | None]:
        """Devuelve los slugs existentes con el `fuente_id` de su dueño."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute("SELECT slug, fuente_id FROM personajes")
            return {fila["slug"]: fila["fuente_id"] for fila in await cursor.fetchall()}

    async def confirmar_lote(
        self,
        lote: Lote,
        paginas: Sequence[PaginaDescargada],
        personajes: Sequence[PersonajeImportado],
    ) -> None:
        """Aplica el upsert completo y confirma el lote en una sola transacción."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            casas = await self._casas(cursor)
            # El UUID efectivo lo devuelve el upsert: si la ficha ya existía con
            # otro identificador, se conserva el suyo y todo lo demás (alias y
            # sincronización) se escribe contra ese UUID.
            escritos: list[tuple[PersonajeImportado, UUID]] = []
            for personaje in personajes:
                if personaje.id is None:
                    raise DatosInvalidosException(
                        f"La ficha importada {personaje.fuente_id} no tiene identificador."
                    )
                casa_id = self._casa_id(personaje, casas)
                await cursor.execute(
                    _UPSERT_PERSONAJE,
                    [
                        personaje.id,
                        personaje.fuente_id,
                        personaje.slug,
                        personaje.nombre,
                        casa_id,
                        personaje.rol,
                        personaje.descripcion,
                        personaje.nacimiento_provisional,
                        personaje.nacionalidad_provisional,
                        personaje.especie,
                        personaje.genero,
                        personaje.imagen_url,
                    ],
                )
                fila = await cursor.fetchone()
                if fila is None:
                    raise PersistenciaException(
                        f"No se pudo escribir la ficha {personaje.fuente_id} del lote."
                    )
                escritos.append((personaje, fila["id"]))

            await self._guardar_alias(cursor, escritos)
            if escritos:
                await cursor.execute(
                    _LIMPIAR_NACIONALIDAD_PROVISIONAL, ([fila[1] for fila in escritos],)
                )

            await cursor.execute("DELETE FROM lote_paginas WHERE lote_id = %s", (lote.id,))
            for pagina in paginas:
                await cursor.execute(
                    """
                    INSERT INTO lote_paginas (lote_id, numero, url, registros, huella)
                    VALUES (%s, %s, %s, %s, %s)
                    """,
                    (lote.id, pagina.numero, pagina.url, pagina.registros, pagina.huella),
                )

            for personaje, identificador in escritos:
                await cursor.execute(
                    _UPSERT_SINCRONIZACION,
                    (
                        personaje.fuente_id,
                        identificador,
                        lote.id,
                        personaje.huella,
                    ),
                )

            await cursor.execute(
                """
                UPDATE lotes
                   SET estado = 'completado',
                       paginas = %s,
                       registros = %s,
                       aceptados = %s,
                       rechazados = %s,
                       huella_paginas = %s,
                       huella_csv = %s,
                       huella_xml = %s,
                       huella_binario = %s,
                       ruta_binario = %s,
                       detalle = NULL,
                       confirmado_en = %s
                 WHERE id = %s AND estado = 'en_curso'
                """,
                (
                    lote.recuento.paginas,
                    lote.recuento.registros,
                    lote.recuento.aceptados,
                    lote.recuento.rechazados,
                    lote.huella_paginas,
                    lote.huella_csv,
                    lote.huella_xml,
                    lote.huella_binario,
                    lote.ruta_binario,
                    lote.confirmado_en,
                    lote.id,
                ),
            )
            if cursor.rowcount != 1:
                raise PersistenciaException(f"El lote {lote.id} no estaba en curso al confirmarlo.")

    async def marcar_fallido(self, lote_id: UUID, motivo: str) -> None:
        """Deja el lote en `fallido` con el motivo del fallo."""
        async with (
            self._conexion() as conexion,
            conexion.cursor() as cursor,
        ):
            await cursor.execute(
                """
                UPDATE lotes
                   SET estado = 'fallido', detalle = %s
                 WHERE id = %s AND estado = 'en_curso'
                """,
                (motivo[:500] or "Fallo sin detalle", lote_id),
            )

    async def obtener_lote(self, lote_id: UUID) -> Lote | None:
        """Devuelve el lote registrado, con sus recuentos y huellas."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(f"{_SELECCION_LOTE} WHERE id = %s", (lote_id,))
            fila = await cursor.fetchone()
        return None if fila is None else _lote_desde_fila(fila)

    async def identificadores_del_lote(self, lote_id: UUID) -> set[UUID]:
        """Devuelve los UUID de las fichas sincronizadas por el lote."""
        async with (
            self._conexion() as conexion,
            conexion.cursor() as cursor,
        ):
            await cursor.execute(
                "SELECT personaje_id FROM sincronizaciones WHERE lote_id = %s", (lote_id,)
            )
            return {fila[0] for fila in await cursor.fetchall()}

    @staticmethod
    async def _casas(cursor: Any) -> dict[str, UUID]:
        """Carga el catálogo de casas para resolver el nombre a su clave."""
        await cursor.execute("SELECT nombre, id FROM casas")
        return {fila["nombre"]: fila["id"] for fila in await cursor.fetchall()}

    @staticmethod
    def _casa_id(personaje: PersonajeImportado, casas: dict[str, UUID]) -> UUID | None:
        """Traduce la casa normalizada a su clave; falla si no existe."""
        if personaje.casa is None:
            return None
        if personaje.casa not in casas:
            raise DatosInvalidosException(
                f"La casa '{personaje.casa}' no existe en el catálogo de casas."
            )
        return casas[personaje.casa]

    @staticmethod
    async def _guardar_alias(
        cursor: Any, escritos: Sequence[tuple[PersonajeImportado, UUID]]
    ) -> None:
        """Añade los alias que falten sin borrar los locales."""
        for personaje, identificador in escritos:
            for alias in personaje.alias:
                await cursor.execute(_UPSERT_ALIAS, (identificador, alias))


class AlmacenXMLLoteBaseX:
    """Guarda el documento del lote en BaseX validándolo contra su XSD."""

    def __init__(self, adaptador: AdaptadorBaseX, *, esquema: str | None = None) -> None:
        self._adaptador = adaptador
        self._esquema = leer_esquema_lote() if esquema is None else esquema

    async def guardar_lote(self, lote_id: UUID, documento: str) -> None:
        """Valida y guarda el documento del lote en una sola consulta."""
        await self._adaptador.asegurar_base()
        await self._adaptador.guardar_documento_validado(
            ruta_documento(lote_id), documento, esquema=self._esquema
        )

    async def existe_lote(self, lote_id: UUID) -> bool:
        """Comprueba si el documento del lote está en la base XML."""
        return await self._adaptador.existe_ruta(ruta_documento(lote_id))
