"""Lógica de negocio de las fichas de personaje.

El servicio coordina el repositorio de PostgreSQL y el de complementos XML: no
conoce FastAPI, ni SQL, ni XQuery. Recibe ambos repositorios por constructor
(inyección de dependencias), de modo que los routers se prueban con dobles y sin
arrancar bases de datos.
"""

from __future__ import annotations

import contextlib
import csv
import io
from collections.abc import Iterable
from typing import Any
from uuid import UUID, uuid4

from app.core.config import Configuracion
from app.core.exceptions import (
    ComplementoXMLNoEncontradoException,
    ConflictoDatosException,
    DatosInvalidosException,
    PersonajeNoEncontradoException,
)
from app.db.basex import AdaptadorBaseX
from app.models.casa import Casa
from app.models.multimedia import Imagen, Video
from app.models.personaje import Personaje, generar_slug
from app.models.sincronizacion import OperacionPendiente
from app.models.ubicacion import Ubicacion
from app.repositories.complementos import (
    RepositorioComplementos,
    RepositorioComplementosBaseX,
)
from app.repositories.multimedia import (
    RepositorioMultimedia,
    RepositorioMultimediaPostgreSQL,
)
from app.repositories.operaciones import (
    RepositorioOperaciones,
    RepositorioOperacionesPostgreSQL,
)
from app.repositories.personajes import (
    FiltrosPersonajes,
    RepositorioPersonajes,
    RepositorioPersonajesPostgreSQL,
)
from app.schemas.complemento import ComplementoAlta, ComplementoParche
from app.schemas.personaje import (
    PersonajeActualizacion,
    PersonajeAlta,
    PersonajeParche,
)
from app.schemas.ubicacion import UbicacionEsquema
from app.xml.complemento import CambiosComplemento, ComplementoXML

COLUMNAS_CSV_PUBLICO = ("id", "nombre", "casa", "rol", "descripcion")
_CAMPOS_EDITABLES = frozenset(
    {
        "nombre",
        "slug",
        "casa",
        "rol",
        "descripcion",
        "nacimiento",
        "nacimiento_provisional",
        "nacionalidad",
        "nacionalidad_provisional",
        "alias",
        "especie",
        "genero",
        "imagen_url",
        "ubicacion_muggle",
    }
)


def generar_csv_publico(personajes: Iterable[Personaje]) -> str:
    """Genera el CSV simplificado de cinco columnas desde los datos actuales."""
    buffer = io.StringIO(newline="")
    escritor = csv.DictWriter(buffer, fieldnames=list(COLUMNAS_CSV_PUBLICO), lineterminator="\n")
    escritor.writeheader()
    for personaje in personajes:
        escritor.writerow(
            {
                "id": str(personaje.id),
                "nombre": personaje.nombre,
                "casa": personaje.casa.nombre if personaje.casa is not None else "",
                "rol": personaje.rol or "",
                "descripcion": personaje.descripcion or "",
            }
        )
    return buffer.getvalue()


class ServicioPersonajes:
    """Coordina fichas, complementos XML y las reglas de la ficha."""

    def __init__(
        self,
        personajes: RepositorioPersonajes,
        complementos: RepositorioComplementos,
        multimedia: RepositorioMultimedia | None = None,
        operaciones: RepositorioOperaciones | None = None,
    ) -> None:
        self._personajes = personajes
        self._complementos = complementos
        self._multimedia = multimedia
        self._operaciones = operaciones

    async def listar(self, filtros: FiltrosPersonajes) -> tuple[list[Personaje], int]:
        """Devuelve una página de fichas y el total de coincidencias."""
        return await self._personajes.listar(filtros)

    async def obtener(self, identificador: UUID) -> tuple[Personaje, ComplementoXML | None]:
        """Devuelve la ficha y su complemento, que comparten UUID."""
        personaje = await self._obtener_existente(identificador)
        try:
            complemento = await self._complementos.obtener(identificador)
        except ComplementoXMLNoEncontradoException:
            complemento = None
        return personaje, complemento

    async def imagenes(self, identificador: UUID) -> list[Imagen]:
        """Devuelve las imágenes de la ficha para el detalle (R3-17)."""
        if self._multimedia is None:
            return []
        return [
            medio
            for medio in await self._multimedia.listar(identificador)
            if isinstance(medio, Imagen)
        ]

    async def videos(self, identificador: UUID) -> list[Video]:
        """Devuelve los vídeos de la ficha para el detalle (R3-25)."""
        if self._multimedia is None:
            return []
        return [
            medio
            for medio in await self._multimedia.listar(identificador)
            if isinstance(medio, Video)
        ]

    async def retratos(self, identificadores: Iterable[UUID]) -> dict[UUID, Imagen]:
        """Devuelve el retrato vigente de cada ficha del listado (R3-17)."""
        if self._multimedia is None:
            return {}
        return await self._multimedia.retratos(identificadores)

    async def crear(self, datos: PersonajeAlta) -> Personaje:
        """Crea una ficha nueva a partir de los datos validados por Pydantic."""
        personaje = Personaje(
            nombre=datos.nombre,
            slug=datos.slug or generar_slug(datos.nombre),
            casa=Casa(nombre=datos.casa) if datos.casa is not None else None,
            rol=datos.rol,
            descripcion=datos.descripcion,
            nacimiento=datos.nacimiento,
            nacimiento_provisional=datos.nacimiento_provisional,
            nacionalidad=tuple(datos.nacionalidad),
            nacionalidad_provisional=datos.nacionalidad_provisional,
            alias=tuple(datos.alias),
            especie=datos.especie,
            genero=datos.genero,
            imagen_url=datos.imagen_url,
            ubicacion_muggle=(
                datos.ubicacion_muggle.a_dominio() if datos.ubicacion_muggle is not None else None
            ),
        )
        personaje.validar()
        creado = await self._personajes.insertar(personaje)
        await self._registrar_cambios(creado, set(datos.model_fields_set) | {"nombre"})
        return creado

    async def reemplazar(
        self,
        identificador: UUID,
        datos: PersonajeActualizacion,
        *,
        version_esperada: int | None = None,
    ) -> Personaje:
        """Reemplaza la ficha completa; los campos ausentes quedan vacíos."""
        actual = await self._obtener_existente(identificador)
        await self._comprobar_sin_operacion_pendiente(identificador)
        version = self._version(actual, version_esperada)
        personaje = Personaje(
            id=actual.id,
            fuente_id=actual.fuente_id,
            nombre=datos.nombre,
            slug=datos.slug or generar_slug(datos.nombre),
            casa=Casa(nombre=datos.casa) if datos.casa is not None else None,
            rol=datos.rol,
            descripcion=datos.descripcion,
            nacimiento=datos.nacimiento,
            nacimiento_provisional=datos.nacimiento_provisional,
            nacionalidad=tuple(datos.nacionalidad),
            nacionalidad_provisional=datos.nacionalidad_provisional,
            alias=tuple(datos.alias),
            especie=datos.especie,
            genero=datos.genero,
            imagen_url=datos.imagen_url,
            ubicacion_muggle=(
                datos.ubicacion_muggle.a_dominio() if datos.ubicacion_muggle is not None else None
            ),
            version=actual.version,
            creado_en=actual.creado_en,
        )
        personaje.validar()
        actualizado = await self._personajes.actualizar(personaje, version)
        await self._registrar_cambios(actualizado, _CAMPOS_EDITABLES)
        return actualizado

    async def parchear(
        self,
        identificador: UUID,
        datos: PersonajeParche,
        *,
        version_esperada: int | None = None,
    ) -> Personaje:
        """Modifica solo los campos enviados; un `null` explícito los borra."""
        actual = await self._obtener_existente(identificador)
        await self._comprobar_sin_operacion_pendiente(identificador)
        if not datos.model_fields_set:
            raise DatosInvalidosException(
                "No se ha indicado ningún campo del personaje que actualizar."
            )
        version = self._version(actual, version_esperada)

        cambios: dict[str, Any] = {}
        for campo in datos.model_fields_set:
            valor = getattr(datos, campo)
            if campo == "casa":
                cambios[campo] = Casa(nombre=valor) if valor is not None else None
            elif campo == "ubicacion_muggle":
                cambios[campo] = valor.a_dominio() if valor is not None else None
            elif campo in {"nacionalidad", "alias"}:
                cambios[campo] = tuple(valor)
            else:
                cambios[campo] = valor

        personaje = actual.actualizar(**cambios)
        actualizado = await self._personajes.actualizar(personaje, version)
        await self._registrar_cambios(actualizado, datos.model_fields_set)
        return actualizado

    async def eliminar(self, identificador: UUID) -> None:
        """Da de baja la ficha y deja su marca de identidad si vino de PotterDB."""
        await self._obtener_existente(identificador)
        await self._comprobar_sin_operacion_pendiente(identificador)
        if not await self._personajes.eliminar(identificador):
            raise PersonajeNoEncontradoException(
                f"No existe la ficha del personaje {identificador}."
            )

    async def guardar_ubicacion(
        self,
        identificador: UUID,
        ubicacion: UbicacionEsquema | None,
        *,
        version_esperada: int | None = None,
    ) -> Personaje:
        """Reemplaza o elimina la ubicación GPS de una ficha existente."""
        actual = await self._obtener_existente(identificador)
        await self._comprobar_sin_operacion_pendiente(identificador)
        version = self._version(actual, version_esperada)
        nueva: Ubicacion | None = ubicacion.a_dominio() if ubicacion is not None else None
        actualizado = await self._personajes.actualizar(actual.asignar_ubicacion(nueva), version)
        await self._registrar_cambios(actualizado, {"ubicacion_muggle"})
        return actualizado

    async def exportar_csv(self) -> str:
        """Exporta todas las fichas actuales con las cinco columnas del contrato."""
        return generar_csv_publico(await self._personajes.listar_todos())

    async def obtener_complemento(self, identificador: UUID) -> ComplementoXML:
        """Devuelve el complemento mágico de una ficha existente (R3-20).

        Distingue los dos 404: la ficha no existe en PostgreSQL o la ficha
        existe pero no tiene documento XML en BaseX.
        """
        await self._obtener_existente(identificador)
        return await self._complementos.obtener(identificador)

    async def reemplazar_complemento(
        self,
        identificador: UUID,
        datos: ComplementoAlta,
        *,
        revision_esperada: int | None = None,
    ) -> tuple[ComplementoXML, bool]:
        """Crea el complemento si falta o reemplaza sus tres campos.

        Devuelve el complemento guardado y si la operación lo ha creado, para
        que el router responda 201 o 200.
        """
        await self._obtener_existente(identificador)
        await self._comprobar_sin_operacion_pendiente(identificador)
        try:
            actual = await self._complementos.obtener(identificador)
        except ComplementoXMLNoEncontradoException:
            if revision_esperada is not None:
                raise ConflictoDatosException(
                    "La ficha no tiene complemento mágico con esa revisión; "
                    "envía `If-Match: *` o ninguna cabecera para crearlo."
                ) from None
            operacion_id = await self._abrir_operacion(identificador)
            try:
                creado = await self._complementos.crear(
                    identificador,
                    patronus=datos.patronus,
                    historia=datos.historia,
                    varitas=tuple(datos.varitas),
                    operacion=operacion_id,
                )
            except Exception as exc:
                await self._cerrar_operacion(operacion_id, error=exc)
                raise
            await self._cerrar_operacion(operacion_id)
            await self._registrar_control_magia(identificador, {"patronus", "varitas", "historia"})
            return creado, True
        operacion_id = await self._abrir_operacion(identificador)
        try:
            guardado = await self._complementos.actualizar(
                identificador,
                CambiosComplemento(
                    patronus=datos.patronus,
                    historia=datos.historia,
                    varitas=tuple(datos.varitas),
                ),
                operacion=operacion_id,
                revision_esperada=(
                    actual.revision if revision_esperada is None else revision_esperada
                ),
            )
        except Exception as exc:
            await self._cerrar_operacion(operacion_id, error=exc)
            raise
        await self._cerrar_operacion(operacion_id)
        await self._registrar_control_magia(identificador, {"patronus", "varitas", "historia"})
        return guardado, False

    async def parchear_complemento(
        self,
        identificador: UUID,
        datos: ComplementoParche,
        *,
        revision_esperada: int | None = None,
    ) -> ComplementoXML:
        """Modifica solo los campos enviados y conserva el resto (R3-20)."""
        await self._obtener_existente(identificador)
        await self._comprobar_sin_operacion_pendiente(identificador)
        actual = await self._complementos.obtener(identificador)
        if not datos.model_fields_set:
            raise DatosInvalidosException(
                "No se ha indicado ningún campo del complemento que actualizar."
            )

        cambios: dict[str, Any] = {}
        for campo in datos.model_fields_set:
            valor = getattr(datos, campo)
            if valor is None:
                raise DatosInvalidosException(
                    f"El campo '{campo}' del complemento no se puede vaciar; "
                    "para quedarse sin varitas envía una lista vacía."
                )
            cambios[campo] = tuple(valor) if campo == "varitas" else valor

        operacion_id = await self._abrir_operacion(identificador)
        try:
            guardado = await self._complementos.actualizar(
                identificador,
                CambiosComplemento(**cambios),
                operacion=operacion_id,
                revision_esperada=(
                    actual.revision if revision_esperada is None else revision_esperada
                ),
            )
        except Exception as exc:
            await self._cerrar_operacion(operacion_id, error=exc)
            raise
        await self._cerrar_operacion(operacion_id)
        await self._registrar_control_magia(identificador, datos.model_fields_set)
        return guardado

    async def eliminar_complemento(self, identificador: UUID) -> None:
        """Borra el complemento mágico sin tocar la ficha (R3-20).

        Es idempotente: si la ficha no tiene complemento, la operación termina
        sin error y la respuesta sigue siendo 204.
        """
        await self._obtener_existente(identificador)
        await self._comprobar_sin_operacion_pendiente(identificador)
        try:
            await self._complementos.eliminar(identificador)
        except ComplementoXMLNoEncontradoException:
            return
        await self._registrar_control_magia(
            identificador,
            {"patronus", "varitas", "historia"},
            estados={
                "patronus": "perdido",
                "varitas": "perdido",
                "historia": "perdido",
            },
        )

    async def _obtener_existente(self, identificador: UUID) -> Personaje:
        """Devuelve la ficha o lanza el 404 del contrato."""
        personaje = await self._personajes.obtener(identificador)
        if personaje is None:
            raise PersonajeNoEncontradoException(
                f"No existe la ficha del personaje {identificador}."
            )
        return personaje

    @staticmethod
    def _version(actual: Personaje, version_esperada: int | None) -> int:
        """Comprueba la versión esperada por el cliente y devuelve la vigente."""
        if version_esperada is not None and version_esperada != actual.version:
            raise ConflictoDatosException(
                f"La versión esperada era {version_esperada} y la actual es {actual.version}."
            )
        return actual.version

    async def _registrar_cambios(
        self,
        personaje: Personaje,
        campos: Iterable[str],
        *,
        estados: dict[str, str] | None = None,
    ) -> None:
        """Marca en CONTROL_CAMPOS los campos que acaba de editar la API."""
        if personaje.id is None:
            return
        mapa_estados: dict[str, str] = {}
        for campo in campos:
            valor = getattr(personaje, campo, None)
            mapa_estados[campo] = "nulo_intencional" if valor is None or valor == () else "presente"
        if estados:
            mapa_estados.update(estados)
        await self._personajes.registrar_cambios_locales(personaje.id, set(campos), mapa_estados)

    async def _registrar_control_magia(
        self,
        identificador: UUID,
        campos: Iterable[str],
        *,
        estados: dict[str, str] | None = None,
    ) -> None:
        """Registra en CONTROL_CAMPOS los campos XML editados en BaseX."""
        await self._personajes.registrar_cambios_locales(identificador, set(campos), estados or {})

    async def _comprobar_sin_operacion_pendiente(self, identificador: UUID) -> None:
        """Bloquea escrituras sobre una ficha con operación sin completar."""
        if self._operaciones is not None and await self._operaciones.hay_pendiente(identificador):
            raise ConflictoDatosException(
                "La ficha tiene una operación pendiente; reintenta cuando se recupere."
            )

    async def _abrir_operacion(self, identificador: UUID) -> UUID | None:
        """Reserva la operación pendiente antes de escribir en BaseX."""
        if self._operaciones is None:
            return None
        operacion_id = uuid4()
        await self._operaciones.registrar(
            OperacionPendiente(
                operacion_id=operacion_id,
                personaje_id=identificador,
                fase="BASEX",
            )
        )
        return operacion_id

    async def _cerrar_operacion(
        self, operacion_id: UUID | None, *, error: Exception | None = None
    ) -> None:
        """Marca la operación como completada o fallida sin ocultar el error original."""
        if operacion_id is None or self._operaciones is None:
            return
        with contextlib.suppress(Exception):
            if error is None:
                await self._operaciones.actualizar(operacion_id, estado="COMPLETADO")
            else:
                await self._operaciones.actualizar(
                    operacion_id,
                    estado="FALLIDO",
                    intentos=1,
                    ultimo_error=f"{type(error).__name__}: {error}"[:500],
                )


def construir_servicio_personajes(configuracion: Configuracion) -> ServicioPersonajes:
    """Crea el servicio con los repositorios reales de PostgreSQL y BaseX."""
    return ServicioPersonajes(
        personajes=RepositorioPersonajesPostgreSQL(configuracion),
        complementos=RepositorioComplementosBaseX(AdaptadorBaseX(configuracion)),
        multimedia=RepositorioMultimediaPostgreSQL(configuracion),
        operaciones=RepositorioOperacionesPostgreSQL(configuracion),
    )
