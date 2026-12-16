"""Repositorio de importación: lotes, páginas, sincronizaciones y upsert.

El upsert por `fuente_id` conserva lo que el usuario ya confirmó o rellenó:
nunca pisa la casa, el rol, la descripción, la especie, el género ni la imagen
que ya tenían valor, mantiene el slug y el GPS locales, y sólo escribe la fecha
y la nacionalidad provisionales mientras no estén confirmadas. Los alias se
añaden sin borrar los locales y la ficha conserva siempre su UUID.
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from typing import Any, Protocol
from uuid import UUID

from psycopg.rows import dict_row

from app.core.exceptions import (
    ConflictoDatosException,
    DatosInvalidosException,
    PersistenciaException,
)
from app.db.basex import AdaptadorBaseX
from app.importacion.xml_lote import ruta_documento
from app.models.personaje import normalizar_texto
from app.models.sincronizacion import Lote, PaginaDescargada, PersonajeImportado, RecuentoLote
from app.repositories.base import RepositorioPostgreSQL
from app.xml.esquema import leer_esquema_lote

_SELECCION_LOTE = """
SELECT id, origen, estado, paginas, registros, aceptados, rechazados,
       huella_paginas, huella_csv, huella_xml, huella_binario, ruta_binario,
       detalle, iniciado_en, confirmado_en, secuencia
  FROM lotes
"""

# Campos importables que viajan en CONTROL_CAMPOS, con su columna en PERSONAJES.
_COLUMNAS_CONTROL: dict[str, str] = {
    "nombre": "nombre",
    "casa": "casa_id",
    "rol": "rol",
    "descripcion": "descripcion",
    "nacimiento_provisional": "fechanac_provisional",
    "nacionalidad_provisional": "nacionalidad_provisional",
    "especie": "especie",
    "genero": "genero",
    "imagen_url": "imagen_url",
}

_INSERT_PERSONAJE = """
INSERT INTO personajes (
    id, fuente_id, slug, nombre, casa_id, rol, descripcion,
    fechanac_provisional, nacionalidad_provisional, especie, genero, imagen_url
) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
RETURNING id, version
"""

_UPSERT_IDENTIDAD = """
INSERT INTO identidades (fuente_id, personaje_id, baja_en)
VALUES (%s, %s, NULL)
ON CONFLICT (fuente_id) DO UPDATE SET personaje_id = EXCLUDED.personaje_id
WHERE identidades.baja_en IS NULL
"""

_UPSERT_CONTROL = """
INSERT INTO control_campos (
    personaje_id, campo, modificado_localmente, modificado_en,
    ultimo_lote_id, secuencia_externa, version, estado_valor
) VALUES (%s, %s, false, now(), %s, %s, %s, %s)
ON CONFLICT (personaje_id, campo) DO UPDATE SET
    ultimo_lote_id = EXCLUDED.ultimo_lote_id,
    secuencia_externa = EXCLUDED.secuencia_externa,
    version = EXCLUDED.version,
    estado_valor = EXCLUDED.estado_valor,
    modificado_en = CASE WHEN control_campos.modificado_localmente
                         THEN control_campos.modificado_en
                         ELSE EXCLUDED.modificado_en END
"""

_UPSERT_SINCRONIZACION_LOTE = """
INSERT INTO sincronizaciones (
    secuencia, origen, inicio, fin, estado, insertados, actualizados, errores
) VALUES (%s, %s, COALESCE(%s, now()), COALESCE(%s, now()), %s, %s, %s, %s)
ON CONFLICT (secuencia) DO UPDATE SET
    fin = EXCLUDED.fin,
    estado = EXCLUDED.estado,
    insertados = EXCLUDED.insertados,
    actualizados = EXCLUDED.actualizados,
    errores = EXCLUDED.errores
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
INSERT INTO sincronizaciones_fichas (fuente_id, personaje_id, lote_id, huella)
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

    async def lote_activo(self) -> Lote | None:
        """Devuelve el lote `en_curso` que ya esté activo, si existe."""

    async def mapa_identificadores(
        self, personajes: Sequence[PersonajeImportado]
    ) -> dict[UUID, UUID]:
        """Devuelve el UUID interno de las fichas que ya existen."""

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


@dataclass(slots=True)
class _IndiceExistentes:
    """Fichas ya importadas por fuente, slug y datos estables del origen."""

    por_fuente: dict[UUID, dict[str, Any]]
    por_slug: dict[str, dict[str, Any]]
    por_nombre_nacimiento: dict[tuple[str, str], dict[str, Any]]
    por_nombre_imagen: dict[tuple[str, str], dict[str, Any]]
    ids: set[UUID]

    def buscar(self, personaje: PersonajeImportado) -> dict[str, Any] | None:
        """Encuentra la ficha existente aunque PotterDB cambie id o slug."""
        fila = self.por_fuente.get(personaje.fuente_id) or self.por_slug.get(personaje.slug)
        if fila is not None:
            return fila
        nombre = normalizar_texto(personaje.nombre)
        if personaje.nacimiento_provisional:
            fila = self.por_nombre_nacimiento.get((nombre, personaje.nacimiento_provisional))
            if fila is not None:
                return fila
        if personaje.imagen_url:
            return self.por_nombre_imagen.get((nombre, personaje.imagen_url))
        return None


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
        secuencia=fila.get("secuencia"),
    )


class RepositorioImportacionPostgreSQL(RepositorioPostgreSQL):
    """Implementación real sobre las tablas de la migración 004."""

    async def crear_lote(self, lote: Lote) -> Lote:
        """Registra el lote `en_curso` con su secuencia y la cabecera de sincronización."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute("SELECT id FROM lotes WHERE estado = 'en_curso' LIMIT 1")
            activo = await cursor.fetchone()
            if activo is not None:
                raise ConflictoDatosException(
                    f"Ya hay un lote de importación activo: {activo['id']}."
                )
            await cursor.execute(
                "INSERT INTO lotes (id, origen, estado) VALUES (%s, %s, 'en_curso') "
                "RETURNING secuencia",
                (lote.id, lote.origen),
            )
            fila = await cursor.fetchone()
            if fila is None:
                raise PersistenciaException("No se pudo registrar el lote de importación.")
            await cursor.execute(
                "INSERT INTO sincronizaciones (secuencia, origen, estado) "
                "VALUES (%s, %s, 'en_curso')",
                (fila["secuencia"], lote.origen),
            )
        registrado = await self.obtener_lote(lote.id)
        if registrado is None:
            raise PersistenciaException("No se pudo registrar el lote de importación.")
        return registrado

    async def lote_activo(self) -> Lote | None:
        """Devuelve el lote que está en curso, si existe."""
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            await cursor.execute(
                f"{_SELECCION_LOTE} WHERE estado = 'en_curso' ORDER BY iniciado_en DESC LIMIT 1"
            )
            fila = await cursor.fetchone()
        return None if fila is None else _lote_desde_fila(fila)

    async def mapa_identificadores(
        self, personajes: Sequence[PersonajeImportado]
    ) -> dict[UUID, UUID]:
        """Busca fichas existentes por fuente, slug o datos estables del origen."""
        if not personajes:
            return {}
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            indice = await self._cargar_existentes(cursor, personajes)
        encontrados: dict[UUID, UUID] = {}
        for personaje in personajes:
            fila = indice.buscar(personaje)
            if fila is not None:
                encontrados[personaje.fuente_id] = fila["id"]
        return encontrados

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
        """Aplica el upsert por campo y confirma el lote en una sola transacción.

        Cada campo se actualiza solo si no está protegido por una edición local
        ni por una secuencia externa posterior. Las bajas persistentes de
        IDENTIDADES no se resucitan. El control por campo y la cabecera de
        SINCRONIZACIONES se escriben con la misma transacción.
        """
        if lote.secuencia is None:
            raise PersistenciaException(f"El lote {lote.id} no tiene secuencia asignada.")
        fuentes = [personaje.fuente_id for personaje in personajes]
        async with (
            self._conexion() as conexion,
            conexion.cursor(row_factory=dict_row) as cursor,
        ):
            casas = await self._casas(cursor)
            indice = await self._cargar_existentes(cursor, personajes)
            bajas = await self._bajas(cursor, fuentes)
            controles = await self._controles(cursor, list(indice.ids))
            escritos: list[tuple[PersonajeImportado, UUID]] = []
            insertados = 0
            actualizados = 0
            for personaje in personajes:
                if personaje.id is None:
                    raise DatosInvalidosException(
                        f"La ficha importada {personaje.fuente_id} no tiene identificador."
                    )
                if personaje.fuente_id in bajas:
                    continue
                casa_id = self._casa_id(personaje, casas)
                anterior = indice.buscar(personaje)
                cambios: dict[str, object] = {}
                if anterior is None:
                    await cursor.execute(
                        _INSERT_PERSONAJE,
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
                    identificador = fila["id"]
                    version = fila["version"]
                    insertados += 1
                    campos_aplicados = list(_COLUMNAS_CONTROL)
                else:
                    identificador = anterior["id"]
                    version = anterior["version"]
                    if anterior["fuente_id"] != personaje.fuente_id:
                        await cursor.execute(
                            "UPDATE personajes SET fuente_id = %s "
                            "WHERE id = %s AND version = %s RETURNING version",
                            (personaje.fuente_id, identificador, version),
                        )
                        fila = await cursor.fetchone()
                        if fila is None:
                            raise PersistenciaException(
                                f"No se pudo actualizar el fuente_id de {personaje.fuente_id}."
                            )
                        version = fila["version"]
                        await cursor.execute(
                            "DELETE FROM identidades WHERE fuente_id = %s",
                            (anterior["fuente_id"],),
                        )
                        await cursor.execute(
                            "UPDATE sincronizaciones_fichas SET fuente_id = %s "
                            "WHERE fuente_id = %s",
                            (personaje.fuente_id, anterior["fuente_id"]),
                        )
                    protegidos = self._campos_protegidos(controles, identificador, lote.secuencia)
                    cambios = self._cambios_aplicables(personaje, casa_id, protegidos)
                    if cambios:
                        asignaciones: list[str] = []
                        parametros: list[object] = []
                        for campo, valor in cambios.items():
                            if campo == "nacimiento_provisional":
                                asignaciones.append(
                                    "fechanac_provisional = CASE WHEN fechanac_confirmada IS NULL "
                                    "THEN %s ELSE fechanac_provisional END"
                                )
                            else:
                                asignaciones.append(f"{_COLUMNAS_CONTROL[campo]} = %s")
                            parametros.append(valor)
                        parametros.extend([identificador, version])
                        await cursor.execute(
                            f"UPDATE personajes SET {', '.join(asignaciones)} "
                            "WHERE id = %s AND version = %s RETURNING version",
                            parametros,
                        )
                        fila = await cursor.fetchone()
                        if fila is None:
                            raise PersistenciaException(
                                f"No se pudo actualizar la ficha {personaje.fuente_id} del lote."
                            )
                        version = fila["version"]
                    actualizados += 1
                    campos_aplicados = list(cambios)

                escritos.append((personaje, identificador))
                await cursor.execute(_UPSERT_IDENTIDAD, (personaje.fuente_id, identificador))
                for campo in campos_aplicados:
                    valor = self._valor_campo(personaje, campo, casa_id)
                    await cursor.execute(
                        _UPSERT_CONTROL,
                        (
                            identificador,
                            campo,
                            lote.id,
                            lote.secuencia,
                            version,
                            "presente" if valor is not None else "perdido",
                        ),
                    )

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
                    (personaje.fuente_id, identificador, lote.id, personaje.huella),
                )

            await cursor.execute(
                _UPSERT_SINCRONIZACION_LOTE,
                (
                    lote.secuencia,
                    lote.origen,
                    lote.iniciado_en,
                    lote.confirmado_en,
                    "completado",
                    insertados,
                    actualizados,
                    lote.recuento.rechazados,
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

    @staticmethod
    async def _cargar_existentes(
        cursor: Any, personajes: Sequence[PersonajeImportado]
    ) -> _IndiceExistentes:
        """Carga fichas candidatas por fuente, slug, nombre y datos estables."""
        if not personajes:
            return _IndiceExistentes({}, {}, {}, {}, set())
        fuentes = list({personaje.fuente_id for personaje in personajes})
        slugs = list({personaje.slug for personaje in personajes})
        nombres = list({normalizar_texto(personaje.nombre) for personaje in personajes})
        await cursor.execute(
            "SELECT fuente_id, slug, id, version, nombre, fechanac_provisional, imagen_url "
            "FROM personajes "
            "WHERE fuente_id = ANY(%s) "
            "OR (fuente_id IS NOT NULL AND (slug = ANY(%s) "
            "OR unaccent(lower(nombre)) = ANY(%s)))",
            (fuentes, slugs or [""], nombres or [""]),
        )
        filas = await cursor.fetchall()
        por_fuente: dict[UUID, dict[str, Any]] = {}
        por_slug: dict[str, dict[str, Any]] = {}
        por_nombre_nacimiento: dict[tuple[str, str], dict[str, Any]] = {}
        por_nombre_imagen: dict[tuple[str, str], dict[str, Any]] = {}
        ids: set[UUID] = set()
        for fila in filas:
            if fila["fuente_id"] is None:
                continue
            ids.add(fila["id"])
            por_fuente[fila["fuente_id"]] = fila
            por_slug[fila["slug"]] = fila
            nombre = normalizar_texto(fila["nombre"])
            if fila["fechanac_provisional"]:
                por_nombre_nacimiento[(nombre, fila["fechanac_provisional"])] = fila
            if fila["imagen_url"]:
                por_nombre_imagen[(nombre, fila["imagen_url"])] = fila
        return _IndiceExistentes(
            por_fuente,
            por_slug,
            por_nombre_nacimiento,
            por_nombre_imagen,
            ids,
        )

    @staticmethod
    async def _bajas(cursor: Any, fuentes: Sequence[UUID]) -> set[UUID]:
        """Devuelve las fuentes con baja persistente para no resucitarlas."""
        if not fuentes:
            return set()
        await cursor.execute(
            "SELECT fuente_id FROM identidades WHERE fuente_id = ANY(%s) AND baja_en IS NOT NULL",
            (list(fuentes),),
        )
        return {fila["fuente_id"] for fila in await cursor.fetchall()}

    @staticmethod
    async def _controles(
        cursor: Any, personajes_ids: Sequence[UUID]
    ) -> dict[tuple[UUID, str], tuple[bool, int | None]]:
        """Carga el control por campo de las fichas del lote."""
        if not personajes_ids:
            return {}
        await cursor.execute(
            """
            SELECT personaje_id, campo, modificado_localmente, secuencia_externa
              FROM control_campos
             WHERE personaje_id = ANY(%s)
            """,
            (list(personajes_ids),),
        )
        return {
            (fila["personaje_id"], fila["campo"]): (
                bool(fila["modificado_localmente"]),
                fila["secuencia_externa"],
            )
            for fila in await cursor.fetchall()
        }

    @staticmethod
    def _campos_protegidos(
        controles: dict[tuple[UUID, str], tuple[bool, int | None]],
        personaje_id: UUID,
        secuencia_lote: int,
    ) -> set[str]:
        """Campos que no se pueden pisar por marca local o secuencia posterior."""
        protegidos: set[str] = set()
        for (identificador, campo), (local, secuencia_externa) in controles.items():
            if identificador != personaje_id:
                continue
            if local or (secuencia_externa is not None and secuencia_externa > secuencia_lote):
                protegidos.add(campo)
        return protegidos

    @staticmethod
    def _cambios_aplicables(
        personaje: PersonajeImportado, casa_id: UUID | None, protegidos: set[str]
    ) -> dict[str, object]:
        """Valores externos que se aplican; un valor ausente no borra nada."""
        cambios: dict[str, object] = {}
        for campo in _COLUMNAS_CONTROL:
            if campo in protegidos:
                continue
            valor = casa_id if campo == "casa" else getattr(personaje, campo)
            if valor is not None:
                cambios[campo] = valor
        return cambios

    @staticmethod
    def _valor_campo(personaje: PersonajeImportado, campo: str, casa_id: UUID | None) -> object:
        """Valor que se registró en el control del campo."""
        return casa_id if campo == "casa" else getattr(personaje, campo)

    async def marcar_fallido(self, lote_id: UUID, motivo: str) -> None:
        """Deja el lote en `fallido` con el motivo y cierra su sincronización."""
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
            await cursor.execute(
                """
                UPDATE sincronizaciones s
                   SET fin = now(), estado = 'fallido', errores = s.errores + 1
                  FROM lotes l
                 WHERE l.id = %s AND s.secuencia = l.secuencia
                """,
                (lote_id,),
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
                "SELECT personaje_id FROM sincronizaciones_fichas WHERE lote_id = %s", (lote_id,)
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
