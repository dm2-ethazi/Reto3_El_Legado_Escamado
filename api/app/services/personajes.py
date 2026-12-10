"""Lógica de negocio de las fichas de personaje.

El servicio coordina el repositorio de PostgreSQL y el de complementos XML: no
conoce FastAPI, ni SQL, ni XQuery. Recibe ambos repositorios por constructor
(inyección de dependencias), de modo que los routers se prueban con dobles y sin
arrancar bases de datos.
"""

from __future__ import annotations

from collections.abc import Iterable
from typing import Any
from uuid import UUID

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
from app.models.ubicacion import Ubicacion
from app.repositories.complementos import (
    RepositorioComplementos,
    RepositorioComplementosBaseX,
)
from app.repositories.multimedia import (
    RepositorioMultimedia,
    RepositorioMultimediaPostgreSQL,
)
from app.repositories.personajes import (
    FiltrosPersonajes,
    RepositorioPersonajes,
    RepositorioPersonajesPostgreSQL,
)
from app.schemas.personaje import (
    PersonajeActualizacion,
    PersonajeAlta,
    PersonajeParche,
)
from app.schemas.ubicacion import UbicacionEsquema
from app.xml.complemento import ComplementoXML


class ServicioPersonajes:
    """Coordina fichas, complementos XML y las reglas de la ficha."""

    def __init__(
        self,
        personajes: RepositorioPersonajes,
        complementos: RepositorioComplementos,
        multimedia: RepositorioMultimedia | None = None,
    ) -> None:
        self._personajes = personajes
        self._complementos = complementos
        self._multimedia = multimedia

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
        return await self._personajes.insertar(personaje)

    async def reemplazar(
        self,
        identificador: UUID,
        datos: PersonajeActualizacion,
        *,
        version_esperada: int | None = None,
    ) -> Personaje:
        """Reemplaza la ficha completa; los campos ausentes quedan vacíos."""
        actual = await self._obtener_existente(identificador)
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
        return await self._personajes.actualizar(personaje, version)

    async def parchear(
        self,
        identificador: UUID,
        datos: PersonajeParche,
        *,
        version_esperada: int | None = None,
    ) -> Personaje:
        """Modifica solo los campos enviados; un `null` explícito los borra."""
        actual = await self._obtener_existente(identificador)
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
        return await self._personajes.actualizar(personaje, version)

    async def eliminar(self, identificador: UUID) -> None:
        """Da de baja la ficha; el complemento XML se elimina en R3-20."""
        await self._obtener_existente(identificador)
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
        version = self._version(actual, version_esperada)
        nueva: Ubicacion | None = ubicacion.a_dominio() if ubicacion is not None else None
        return await self._personajes.actualizar(actual.asignar_ubicacion(nueva), version)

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


def construir_servicio_personajes(configuracion: Configuracion) -> ServicioPersonajes:
    """Crea el servicio con los repositorios reales de PostgreSQL y BaseX."""
    return ServicioPersonajes(
        personajes=RepositorioPersonajesPostgreSQL(configuracion),
        complementos=RepositorioComplementosBaseX(AdaptadorBaseX(configuracion)),
        multimedia=RepositorioMultimediaPostgreSQL(configuracion),
    )
