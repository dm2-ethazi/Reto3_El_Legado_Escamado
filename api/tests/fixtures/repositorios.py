"""Dobles en memoria de los repositorios para pruebas sin bases de datos."""

from __future__ import annotations

from collections.abc import Iterable
from dataclasses import replace
from datetime import UTC, datetime
from uuid import UUID, uuid4

from app.core.exceptions import (
    ComplementoXMLNoEncontradoException,
    ConflictoDatosException,
    PersonajeNoEncontradoException,
)
from app.models.multimedia import Imagen, Medio
from app.models.personaje import Personaje, normalizar_texto
from app.repositories.personajes import FiltrosPersonajes
from app.xml.complemento import CambiosComplemento, ComplementoXML


def _ahora() -> datetime:
    """Instante UTC para las marcas de las entidades del doble."""
    return datetime.now(UTC)


class RepositorioPersonajesMemoria:
    """Guarda fichas en un diccionario y respeta el bloqueo optimista."""

    def __init__(self, personajes: Iterable[Personaje] = ()) -> None:
        self._personajes: dict[UUID, Personaje] = {
            personaje.id: personaje for personaje in personajes if personaje.id is not None
        }
        self.controles: dict[tuple[UUID, str], dict[str, str]] = {}

    async def listar(self, filtros: FiltrosPersonajes) -> tuple[list[Personaje], int]:
        """Filtra, ordena y pagina como el repositorio real."""
        items = [
            personaje
            for personaje in self._personajes.values()
            if self._coincide(personaje, filtros)
        ]
        items.sort(key=lambda personaje: (personaje.nombre.lower(), str(personaje.id)))
        inicio = (filtros.pagina - 1) * filtros.tamano
        return items[inicio : inicio + filtros.tamano], len(items)

    async def obtener(self, identificador: UUID) -> Personaje | None:
        """Devuelve la ficha guardada, si existe."""
        return self._personajes.get(identificador)

    async def insertar(self, personaje: Personaje) -> Personaje:
        """Asigna identidad y versión inicial a la ficha."""
        creado = replace(
            personaje,
            id=personaje.id or uuid4(),
            version=1,
            creado_en=_ahora(),
            actualizado_en=_ahora(),
        )
        assert creado.id is not None
        self._personajes[creado.id] = creado
        return creado

    async def actualizar(self, personaje: Personaje, version_esperada: int) -> Personaje:
        """Comprueba la versión y guarda una copia con la versión incrementada."""
        if personaje.id is None:
            raise PersonajeNoEncontradoException()
        actual = self._personajes.get(personaje.id)
        if actual is None:
            raise PersonajeNoEncontradoException()
        if actual.version != version_esperada:
            raise ConflictoDatosException(
                f"La versión esperada era {version_esperada} y la actual es {actual.version}."
            )
        actualizado = replace(
            personaje,
            version=actual.version + 1,
            creado_en=actual.creado_en,
            actualizado_en=_ahora(),
        )
        self._personajes[personaje.id] = actualizado
        return actualizado

    async def eliminar(self, identificador: UUID) -> bool:
        """Elimina la ficha y devuelve si existía."""
        return self._personajes.pop(identificador, None) is not None

    async def registrar_cambios_locales(
        self,
        personaje_id: UUID,
        campos: Iterable[str],
        estados: dict[str, str] | None = None,
    ) -> None:
        """Anota los campos editados localmente en el doble."""
        if personaje_id not in self._personajes:
            raise PersonajeNoEncontradoException()
        for campo in campos:
            self.controles[(personaje_id, campo)] = {
                "estado": (estados or {}).get(campo, "presente")
            }

    async def listar_todos(self) -> list[Personaje]:
        """Devuelve todas las fichas ordenadas como el repositorio real."""
        return sorted(
            self._personajes.values(),
            key=lambda personaje: (personaje.nombre.lower(), str(personaje.id)),
        )

    @staticmethod
    def _coincide(personaje: Personaje, filtros: FiltrosPersonajes) -> bool:
        if filtros.nombre is not None and (
            normalizar_texto(filtros.nombre) not in normalizar_texto(personaje.nombre)
        ):
            return False
        if filtros.alias is not None and not any(
            normalizar_texto(filtros.alias) in normalizar_texto(valor) for valor in personaje.alias
        ):
            return False
        if filtros.casa is not None and (
            personaje.casa is None or personaje.casa.nombre != filtros.casa
        ):
            return False
        if filtros.rol is not None and (personaje.rol or "").casefold() != filtros.rol.casefold():
            return False
        return filtros.especie is None or (
            (personaje.especie or "").casefold() == filtros.especie.casefold()
        )


class RepositorioMultimediaMemoria:
    """Guarda metadatos de medios y mantiene un único retrato por ficha."""

    def __init__(self, medios: Iterable[Medio] = ()) -> None:
        self._medios: dict[UUID, Medio] = {
            medio.id: medio for medio in medios if medio.id is not None
        }

    async def listar(self, personaje_id: UUID) -> list[Medio]:
        """Lista los medios de la ficha con el retrato vigente primero."""
        medios = [medio for medio in self._medios.values() if medio.personaje_id == personaje_id]
        medios.sort(
            key=lambda medio: (
                getattr(medio, "tipo", "video") != "perfil",
                medio.fecha,
                str(medio.id),
            )
        )
        return medios

    async def obtener(self, medio_id: UUID) -> Medio | None:
        """Devuelve los metadatos guardados, si existen."""
        return self._medios.get(medio_id)

    async def rutas(self) -> set[str]:
        """Devuelve las rutas registradas del doble."""
        return {medio.ruta for medio in self._medios.values()}

    async def eliminar(self, medio_id: UUID) -> str | None:
        """Borra el medio del diccionario y devuelve su ruta si existía."""
        medio = self._medios.pop(medio_id, None)
        return None if medio is None else medio.ruta

    async def retratos(self, personajes: Iterable[UUID]) -> dict[UUID, Imagen]:
        """Devuelve el retrato vigente de cada ficha pedida."""
        buscados = set(personajes)
        return {
            medio.personaje_id: medio
            for medio in self._medios.values()
            if isinstance(medio, Imagen)
            and medio.tipo == "perfil"
            and medio.personaje_id in buscados
        }

    async def guardar(self, imagen: Medio) -> tuple[Medio, str | None]:
        """Inserta el medio y devuelve la ruta del retrato que sustituye."""
        anterior: str | None = None
        if isinstance(imagen, Imagen) and imagen.tipo == "perfil":
            for identificador, medio in list(self._medios.items()):
                if medio.personaje_id == imagen.personaje_id and medio.tipo == "perfil":
                    anterior = medio.ruta
                    del self._medios[identificador]
        guardada = replace(imagen, id=imagen.id or uuid4())
        assert guardada.id is not None
        self._medios[guardada.id] = guardada
        return guardada, anterior


class RepositorioComplementosMemoria:
    """Guarda complementos en un diccionario manteniendo la revisión."""

    def __init__(self, complementos: Iterable[ComplementoXML] = ()) -> None:
        self._documentos: dict[UUID, ComplementoXML] = {
            complemento.id: complemento for complemento in complementos
        }

    async def existe(self, identificador: UUID) -> bool:
        """Indica si el personaje tiene complemento."""
        return identificador in self._documentos

    async def obtener(self, identificador: UUID) -> ComplementoXML:
        """Devuelve el complemento o el 404 del contrato."""
        complemento = self._documentos.get(identificador)
        if complemento is None:
            raise ComplementoXMLNoEncontradoException(
                f"No existe complemento XML para el personaje {identificador}."
            )
        return complemento

    async def crear(
        self,
        identificador: UUID,
        *,
        patronus: str,
        historia: str,
        varitas: tuple[str, ...] = (),
        operacion: UUID | None = None,
    ) -> ComplementoXML:
        """Crea el complemento con revisión 1."""
        if identificador in self._documentos:
            raise ConflictoDatosException("Ya existe un complemento XML para ese personaje.")
        complemento = ComplementoXML(
            id=identificador,
            patronus=patronus,
            historia=historia,
            varitas=varitas,
            revision=1,
            operacion=operacion or uuid4(),
        )
        self._documentos[identificador] = complemento
        return complemento

    async def actualizar(
        self,
        identificador: UUID,
        cambios: CambiosComplemento,
        *,
        operacion: UUID | None = None,
        revision_esperada: int | None = None,
    ) -> ComplementoXML:
        """Aplica los cambios y aumenta la revisión."""
        actual = await self.obtener(identificador)
        if revision_esperada is not None and revision_esperada != actual.revision:
            raise ConflictoDatosException(
                f"La revisión esperada era {revision_esperada} y la actual es {actual.revision}."
            )
        nuevo = ComplementoXML(
            id=actual.id,
            patronus=actual.patronus if cambios.patronus is None else cambios.patronus,
            historia=actual.historia if cambios.historia is None else cambios.historia,
            varitas=actual.varitas if cambios.varitas is None else cambios.varitas,
            revision=actual.revision + 1,
            operacion=operacion or uuid4(),
        )
        self._documentos[identificador] = nuevo
        return nuevo

    async def eliminar(self, identificador: UUID) -> None:
        """Da de baja el complemento."""
        if self._documentos.pop(identificador, None) is None:
            raise ComplementoXMLNoEncontradoException(
                f"No existe complemento XML para el personaje {identificador}."
            )
