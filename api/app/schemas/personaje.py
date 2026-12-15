"""Esquemas Pydantic de la ficha de personaje.

`PersonajeAlta` y `PersonajeActualizacion` describen una escritura completa;
`PersonajeParche` mantiene todos los campos opcionales y conserva qué envió el
cliente (`model_fields_set`), que es lo que permite distinguir un campo omitido
de un `null` explícito. El servicio es quien usa esa diferencia.
"""

from __future__ import annotations

from collections.abc import Iterable
from datetime import date, datetime
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

from app.models.casa import NombreCasa
from app.models.multimedia import Imagen, Video
from app.models.personaje import (
    MAXIMO_ALIAS,
    MAXIMO_GENERO,
    MAXIMO_IMAGEN_URL,
    MAXIMO_NACIONALIDAD,
    MAXIMO_NOMBRE,
    MAXIMO_ROL,
    MAXIMO_SLUG,
    PATRON_SLUG,
    Personaje,
    normalizar_texto,
)
from app.schemas.complemento import ComplementoEsquema
from app.schemas.multimedia import (
    ImagenEsquema,
    MultimediaEsquema,
    VideoEsquema,
    url_contenido,
)
from app.schemas.ubicacion import UbicacionEsquema
from app.xml.complemento import ComplementoXML


class PersonajeParche(BaseModel):
    """Campos editables; `None` solo borra el valor si el campo se envía."""

    model_config = ConfigDict(extra="forbid")

    nombre: str | None = Field(default=None, max_length=MAXIMO_NOMBRE)
    slug: str | None = Field(default=None, pattern=PATRON_SLUG.pattern, max_length=MAXIMO_SLUG)
    casa: NombreCasa | None = None
    rol: str | None = Field(default=None, max_length=MAXIMO_ROL)
    descripcion: str | None = None
    nacimiento: date | None = None
    nacimiento_provisional: str | None = Field(default=None, max_length=60)
    nacionalidad: list[str] = Field(default_factory=list)
    nacionalidad_provisional: str | None = Field(default=None, max_length=MAXIMO_NACIONALIDAD)
    alias: list[str] = Field(default_factory=list)
    especie: str | None = Field(default=None, max_length=60)
    genero: str | None = Field(default=None, max_length=MAXIMO_GENERO)
    imagen_url: str | None = Field(default=None, max_length=MAXIMO_IMAGEN_URL)
    ubicacion_muggle: UbicacionEsquema | None = None

    @field_validator(
        "nombre",
        "slug",
        "rol",
        "descripcion",
        "nacimiento_provisional",
        "nacionalidad_provisional",
        "especie",
        "genero",
        "imagen_url",
        mode="before",
    )
    @classmethod
    def _recortar(cls, valor: object) -> object:
        return valor.strip() if isinstance(valor, str) else valor

    @field_validator("nacionalidad")
    @classmethod
    def _normalizar_nacionalidades(cls, valores: list[str]) -> list[str]:
        limpias: list[str] = []
        vistas: set[str] = set()
        for valor in valores:
            limpia = valor.strip()
            if not limpia:
                raise ValueError("Las nacionalidades no pueden estar vacías.")
            if len(limpia) > MAXIMO_NACIONALIDAD:
                raise ValueError(
                    f"Cada nacionalidad no puede superar {MAXIMO_NACIONALIDAD} caracteres."
                )
            clave = limpia.casefold()
            if clave not in vistas:
                vistas.add(clave)
                limpias.append(limpia)
        return limpias

    @field_validator("alias")
    @classmethod
    def _normalizar_alias(cls, valores: list[str]) -> list[str]:
        limpias: list[str] = []
        vistas: set[str] = set()
        for valor in valores:
            limpia = valor.strip()
            if not limpia:
                raise ValueError("Los alias no pueden estar vacíos.")
            if len(limpia) > MAXIMO_ALIAS:
                raise ValueError(f"Cada alias no puede superar {MAXIMO_ALIAS} caracteres.")
            clave = normalizar_texto(limpia)
            if clave not in vistas:
                vistas.add(clave)
                limpias.append(limpia)
        return limpias

    @model_validator(mode="after")
    def _rechazar_nulos_obligatorios(self) -> PersonajeParche:
        enviados = self.model_fields_set
        if "nombre" in enviados and self.nombre is None:
            raise ValueError("El nombre no puede ser nulo.")
        if "slug" in enviados and self.slug is None:
            raise ValueError("El slug no puede ser nulo; omitelo para generarlo.")
        return self


class PersonajeAlta(PersonajeParche):
    """Cuerpo de `POST /api/v1/personajes`."""

    nombre: str = Field(
        min_length=1, max_length=MAXIMO_NOMBRE, description="Nombre visible del personaje."
    )


class PersonajeActualizacion(PersonajeAlta):
    """Cuerpo de `PUT /api/v1/personajes/{id}`: reemplaza la ficha completa."""


def imagen_del_personaje(
    personaje: Personaje, *, base: str = "", retrato: Imagen | None = None
) -> str | None:
    """Imagen visible de la ficha: el retrato subido manda sobre el del catálogo."""
    if retrato is not None and retrato.id is not None:
        return url_contenido(retrato.id, base)
    return personaje.imagen_url


class PersonajeResumen(BaseModel):
    """Datos mínimos de un personaje en los listados."""

    id: UUID
    nombre: str
    slug: str
    casa: NombreCasa | None = None
    rol: str | None = None
    especie: str | None = None
    imagen_url: str | None = Field(
        default=None,
        description=(
            "Imagen que representa al personaje: el retrato subido (`perfil`) si "
            "existe; si no, la imagen del catálogo."
        ),
    )
    version: int

    @classmethod
    def desde_dominio(
        cls, personaje: Personaje, *, base: str = "", retrato: Imagen | None = None
    ) -> PersonajeResumen:
        """Convierte la entidad en su representación de listado."""
        if personaje.id is None:
            raise ValueError("El personaje debe tener identificador para serializarse.")
        return cls(
            id=personaje.id,
            nombre=personaje.nombre,
            slug=personaje.slug,
            casa=personaje.casa.nombre if personaje.casa is not None else None,
            rol=personaje.rol,
            especie=personaje.especie,
            imagen_url=imagen_del_personaje(personaje, base=base, retrato=retrato),
            version=personaje.version,
        )


class PersonajeDetalle(PersonajeResumen):
    """Ficha completa: PostgreSQL, complemento XML y multimedia."""

    descripcion: str | None = None
    nacimiento: date | None = None
    nacimiento_provisional: str | None = None
    nacionalidad: list[str] = Field(default_factory=list)
    nacionalidad_provisional: str | None = None
    alias: list[str] = Field(default_factory=list)
    genero: str | None = None
    ubicacion_muggle: UbicacionEsquema | None = None
    magia: ComplementoEsquema | None = None
    multimedia: MultimediaEsquema = Field(default_factory=MultimediaEsquema)
    creado_en: datetime | None = None
    actualizado_en: datetime | None = None

    @classmethod
    def desde_dominio(
        cls,
        personaje: Personaje,
        complemento: ComplementoXML | None = None,
        imagenes: Iterable[Imagen] = (),
        videos: Iterable[Video] = (),
        *,
        base: str = "",
    ) -> PersonajeDetalle:
        """Combina la ficha, su complemento y sus medios, que comparten UUID."""
        if personaje.id is None:
            raise ValueError("El personaje debe tener identificador para serializarse.")
        coleccion = list(imagenes)
        retrato = next((imagen for imagen in coleccion if imagen.tipo == "perfil"), None)
        return cls(
            id=personaje.id,
            nombre=personaje.nombre,
            slug=personaje.slug,
            casa=personaje.casa.nombre if personaje.casa is not None else None,
            rol=personaje.rol,
            especie=personaje.especie,
            imagen_url=imagen_del_personaje(personaje, base=base, retrato=retrato),
            version=personaje.version,
            descripcion=personaje.descripcion,
            nacimiento=personaje.nacimiento,
            nacimiento_provisional=personaje.nacimiento_provisional,
            nacionalidad=list(personaje.nacionalidad),
            nacionalidad_provisional=personaje.nacionalidad_provisional,
            alias=list(personaje.alias),
            genero=personaje.genero,
            ubicacion_muggle=(
                UbicacionEsquema.desde_dominio(personaje.ubicacion_muggle)
                if personaje.ubicacion_muggle is not None
                else None
            ),
            magia=(
                ComplementoEsquema.desde_complemento(complemento)
                if complemento is not None
                else None
            ),
            multimedia=MultimediaEsquema(
                imagenes=[ImagenEsquema.desde_dominio(imagen, base=base) for imagen in coleccion],
                videos=[VideoEsquema.desde_dominio(video, base=base) for video in videos],
            ),
            creado_en=personaje.creado_en,
            actualizado_en=personaje.actualizado_en,
        )


class PaginaPersonajes(BaseModel):
    """Página de resultados del listado, con el total real de coincidencias."""

    items: list[PersonajeResumen] = Field(default_factory=list)
    page: int
    size: int
    total: int
    total_pages: int

    @classmethod
    def desde_dominio(
        cls,
        personajes: list[Personaje],
        total: int,
        pagina: int,
        tamano: int,
        *,
        base: str = "",
        retratos: dict[UUID, Imagen] | None = None,
    ) -> PaginaPersonajes:
        """Construye la página a partir de las entidades y el total."""
        vigentes = retratos or {}
        return cls(
            items=[
                PersonajeResumen.desde_dominio(
                    personaje,
                    base=base,
                    retrato=vigentes.get(personaje.id) if personaje.id is not None else None,
                )
                for personaje in personajes
            ],
            page=pagina,
            size=tamano,
            total=total,
            total_pages=(total + tamano - 1) // tamano,
        )
