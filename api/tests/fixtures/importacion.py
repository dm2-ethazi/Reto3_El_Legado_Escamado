"""Dobles y constructores de datos para las pruebas de la importación (R3-15)."""

from __future__ import annotations

import json
from collections.abc import Mapping, Sequence
from dataclasses import replace
from datetime import UTC, datetime
from pathlib import Path
from typing import Any
from uuid import UUID, uuid4

from app.importacion.huellas import escribir_atomico, huella_texto
from app.models.personaje import normalizar_texto
from app.models.sincronizacion import (
    Lote,
    PaginaDescargada,
    PersonajeImportado,
    Rechazo,
)


def registro(
    *,
    identificador: UUID | None = None,
    nombre: str = "Harry Potter",
    casa: str | None = "Gryffindor",
    **atributos: Any,
) -> dict[str, Any]:
    """Construye un registro JSON:API como los que devuelve PotterDB."""
    datos: dict[str, Any] = {
        "name": nombre,
        "slug": None,
        "house": casa,
        "species": "Human",
        "gender": "Male",
        "born": "31 July 1980",
        "nationality": "English",
        "alias_names": ["The Boy Who Lived"],
        "jobs": ["Student"],
        "image": "https://potterdb.example/harry.png",
    }
    datos.update(atributos)
    identificador = identificador or uuid4()
    return {
        "id": str(identificador),
        "type": "character",
        "attributes": datos,
        "links": {"self": f"https://api.potterdb.com/v1/characters/{identificador}"},
    }


def pagina(
    numero: int,
    registros: Sequence[Mapping[str, Any]],
    *,
    siguiente: int | None = None,
) -> PaginaDescargada:
    """Construye una página descargada con su contenido y su huella."""
    contenido: dict[str, Any] = {
        "data": list(registros),
        "meta": {"pagination": {"current": numero, "next": siguiente, "last": numero}},
    }
    return PaginaDescargada(
        numero=numero,
        url=f"https://api.potterdb.com/v1/characters?page[number]={numero}",
        registros=len(registros),
        huella=huella_texto(json.dumps(contenido, ensure_ascii=False)),
        contenido=contenido,
    )


def personaje_importado(
    *,
    fuente_id: UUID | None = None,
    identificador: UUID | None = None,
    nombre: str = "Harry Potter",
    slug: str = "harry-potter",
    **campos: Any,
) -> PersonajeImportado:
    """Ficha importada ya normalizada para los dobles."""
    datos: dict[str, Any] = {
        "fuente_id": fuente_id or uuid4(),
        "nombre": nombre,
        "slug": slug,
        "id": identificador or uuid4(),
        "casa": "Gryffindor",
        "rol": "Student",
        "nacimiento_provisional": "31 July 1980",
        "nacionalidad_provisional": "English",
        "alias": ("The Boy Who Lived",),
        "especie": "Human",
        "genero": "Male",
        "huella": huella_texto(nombre),
    }
    datos.update(campos)
    return PersonajeImportado(**datos)


class ClienteOrigenFalso:
    """Devuelve páginas prefijadas y opcionalmente falla al descargar."""

    def __init__(
        self,
        paginas: Sequence[PaginaDescargada] = (),
        *,
        error: Exception | None = None,
    ) -> None:
        self._paginas = list(paginas)
        self._error = error
        self.llamadas = 0

    async def descargar(
        self,
        directorio: Path,
        *,
        maximo_paginas: int | None = None,
        tamano_pagina: int = 100,
    ) -> list[PaginaDescargada]:
        """Simula la descarga escribiendo el JSON de cada página."""
        self.llamadas += 1
        if self._error is not None:
            raise self._error
        paginas = self._paginas[:maximo_paginas] if maximo_paginas else self._paginas
        for item in paginas:
            escribir_atomico(
                directorio / f"pagina-{item.numero:03d}.json",
                json.dumps(item.contenido, ensure_ascii=False).encode("utf-8"),
            )
        return list(paginas)


class AlmacenXMLFalso:
    """Guarda los documentos del lote en memoria y puede fallar a propósito."""

    def __init__(self, *, error: Exception | None = None) -> None:
        self.documentos: dict[UUID, str] = {}
        self._error = error

    async def guardar_lote(self, lote_id: UUID, documento: str) -> None:
        """Registra el documento o lanza el error configurado."""
        if self._error is not None:
            raise self._error
        self.documentos[lote_id] = documento

    async def existe_lote(self, lote_id: UUID) -> bool:
        """Indica si el documento del lote está guardado."""
        return lote_id in self.documentos


class RepositorioImportacionMemoria:
    """Repositorio en memoria con las mismas garantías que el real."""

    def __init__(
        self,
        *,
        fallo_al_crear: Exception | None = None,
        fallo_al_confirmar: Exception | None = None,
    ) -> None:
        self.lotes: dict[UUID, Lote] = {}
        self.personajes: dict[UUID, PersonajeImportado] = {}
        self.paginas: dict[UUID, list[PaginaDescargada]] = {}
        self.confirmaciones: list[
            tuple[Lote, list[PaginaDescargada], list[PersonajeImportado]]
        ] = []
        self.fallos: list[tuple[UUID, str]] = []
        self._fallo_al_crear = fallo_al_crear
        self._fallo_al_confirmar = fallo_al_confirmar
        self._secuencia = 0

    async def crear_lote(self, lote: Lote) -> Lote:
        """Registra el lote con una secuencia y rechaza un segundo lote activo."""
        if self._fallo_al_crear is not None:
            raise self._fallo_al_crear
        if await self.lote_activo() is not None:
            from app.core.exceptions import ConflictoDatosException

            raise ConflictoDatosException("Ya hay un lote de importación activo.")
        self._secuencia += 1
        creado = replace(lote, iniciado_en=datetime.now(UTC), secuencia=self._secuencia)
        self.lotes[creado.id] = creado
        return creado

    async def lote_activo(self) -> Lote | None:
        """Devuelve el lote en curso del doble, si existe."""
        for lote in self.lotes.values():
            if lote.estado == "en_curso":
                return lote
        return None

    async def mapa_identificadores(
        self, personajes: Sequence[PersonajeImportado]
    ) -> dict[UUID, UUID]:
        """Devuelve las fichas ya importadas por fuente, slug o datos estables."""
        encontrados: dict[UUID, UUID] = {}
        for personaje in personajes:
            existente = self.personajes.get(personaje.fuente_id)
            if existente is None:
                existente = next(
                    (p for p in self.personajes.values() if p.slug == personaje.slug), None
                )
            if existente is None:
                nombre = normalizar_texto(personaje.nombre)
                existente = next(
                    (
                        p
                        for p in self.personajes.values()
                        if normalizar_texto(p.nombre) == nombre
                        and (
                            (
                                personaje.nacimiento_provisional
                                and p.nacimiento_provisional == personaje.nacimiento_provisional
                            )
                            or (personaje.imagen_url and p.imagen_url == personaje.imagen_url)
                        )
                    ),
                    None,
                )
            if existente is not None and existente.id is not None:
                encontrados[personaje.fuente_id] = existente.id
        return encontrados

    async def slugs_ocupados(self) -> dict[str, UUID | None]:
        """Devuelve los slugs en uso con su `fuente_id`."""
        return {personaje.slug: personaje.fuente_id for personaje in self.personajes.values()}

    async def confirmar_lote(
        self,
        lote: Lote,
        paginas: Sequence[PaginaDescargada],
        personajes: Sequence[PersonajeImportado],
    ) -> None:
        """Confirma el lote o lanza el fallo configurado."""
        if self._fallo_al_confirmar is not None:
            raise self._fallo_al_confirmar
        self.confirmaciones.append((lote, list(paginas), list(personajes)))
        self.paginas[lote.id] = list(paginas)
        for personaje in personajes:
            self.personajes[personaje.fuente_id] = personaje
        self.lotes[lote.id] = lote

    async def marcar_fallido(self, lote_id: UUID, motivo: str) -> None:
        """Anota el fallo del lote."""
        self.fallos.append((lote_id, motivo))
        actual = self.lotes.get(lote_id)
        if actual is not None:
            self.lotes[lote_id] = replace(actual, estado="fallido", detalle=motivo)

    async def obtener_lote(self, lote_id: UUID) -> Lote | None:
        """Devuelve el lote registrado."""
        return self.lotes.get(lote_id)

    async def identificadores_del_lote(self, lote_id: UUID) -> set[UUID]:
        """Devuelve los UUID que el lote confirmó en el doble."""
        for lote, _paginas, personajes in self.confirmaciones:
            if lote.id == lote_id:
                return {personaje.id for personaje in personajes if personaje.id is not None}
        return set()


def rechazo(motivo: str = "motivo") -> Rechazo:
    """Rechazo de ejemplo."""
    return Rechazo(fuente_id=str(uuid4()), motivo=motivo)
