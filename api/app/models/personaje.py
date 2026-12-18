"""Entidad de dominio de la ficha de un personaje.

La ficha combina la información estructurada de PostgreSQL (identidad, casa,
rol, fechas y GPS) con el complemento mágico de BaseX, que comparte el mismo
UUID. La entidad es inmutable: `actualizar()` y `asignar_ubicacion()` devuelven
una copia validada, de modo que ninguna capa modifica un objeto ya publicado.
"""

from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass, fields, replace
from datetime import date, datetime
from typing import Any
from uuid import UUID

from app.core.exceptions import DatosInvalidosException
from app.models.casa import Casa
from app.models.ubicacion import Ubicacion

PATRON_SLUG = re.compile(r"^[a-z0-9]+(?:-[a-z0-9]+)*$")
MAXIMO_NOMBRE = 160
MAXIMO_SLUG = 160
MAXIMO_ROL = 40
MAXIMO_ESPECIE = 60
MAXIMO_GENERO = 40
MAXIMO_NACIONALIDAD = 60
MAXIMO_ALIAS = 160
MAXIMO_IMAGEN_URL = 2048


def _a_uuid(valor: UUID | str | None, campo: str) -> UUID | None:
    """Convierte un UUID o su texto y rechaza el resto."""
    if valor is None:
        return None
    try:
        return UUID(str(valor))
    except (AttributeError, TypeError, ValueError) as exc:
        raise DatosInvalidosException(f"El campo '{campo}' debe ser un UUID válido.") from exc


def _texto_opcional(valor: str | None) -> str | None:
    """Recorta el texto y convierte la cadena vacía en ausencia de valor."""
    if valor is None:
        return None
    limpio = valor.strip()
    return limpio or None


def normalizar_texto(texto: str) -> str:
    """Pasa el texto a minúsculas y le quita las tildes.

    Es la misma regla que aplica PostgreSQL con `unaccent(lower(...))` en la
    búsqueda del listado, así los dobles en memoria responden igual que la base.
    """
    return "".join(
        caracter
        for caracter in unicodedata.normalize("NFKD", texto.casefold())
        if not unicodedata.combining(caracter)
    )


def generar_slug(nombre: str) -> str:
    """Genera un slug estable a partir del nombre, sin tildes ni signos."""
    slug = re.sub(r"[^a-z0-9]+", "-", normalizar_texto(nombre)).strip("-")
    if not slug:
        raise DatosInvalidosException("El nombre no permite generar un slug válido.")
    return slug[:MAXIMO_SLUG].strip("-")


@dataclass(frozen=True, slots=True)
class Personaje:
    """Ficha estructurada de un personaje del Anuario."""

    nombre: str
    slug: str
    id: UUID | None = None
    fuente_id: UUID | None = None
    casa: Casa | None = None
    rol: str | None = None
    descripcion: str | None = None
    nacimiento: date | None = None
    nacimiento_provisional: str | None = None
    nacionalidad: tuple[str, ...] = ()
    nacionalidad_provisional: str | None = None
    alias: tuple[str, ...] = ()
    especie: str | None = None
    genero: str | None = None
    imagen_url: str | None = None
    ubicacion_muggle: Ubicacion | None = None
    version: int = 1
    creado_en: datetime | None = None
    actualizado_en: datetime | None = None

    def __post_init__(self) -> None:
        object.__setattr__(self, "id", _a_uuid(self.id, "id"))
        object.__setattr__(self, "fuente_id", _a_uuid(self.fuente_id, "fuente_id"))
        object.__setattr__(self, "nombre", self.nombre.strip())
        object.__setattr__(self, "slug", self.slug.strip())
        object.__setattr__(self, "rol", _texto_opcional(self.rol))
        object.__setattr__(self, "descripcion", _texto_opcional(self.descripcion))
        object.__setattr__(
            self, "nacimiento_provisional", _texto_opcional(self.nacimiento_provisional)
        )
        object.__setattr__(
            self, "nacionalidad", tuple(_texto_opcional(n) or "" for n in self.nacionalidad)
        )
        object.__setattr__(
            self, "nacionalidad_provisional", _texto_opcional(self.nacionalidad_provisional)
        )
        object.__setattr__(
            self, "alias", tuple(_texto_opcional(valor) or "" for valor in self.alias)
        )
        object.__setattr__(self, "especie", _texto_opcional(self.especie))
        object.__setattr__(self, "genero", _texto_opcional(self.genero))
        object.__setattr__(self, "imagen_url", _texto_opcional(self.imagen_url))

    def validar(self) -> None:
        """Comprueba las reglas que comparten la API, el dominio y PostgreSQL."""
        if not self.nombre:
            raise DatosInvalidosException("El nombre del personaje no puede estar vacío.")
        if len(self.nombre) > MAXIMO_NOMBRE:
            raise DatosInvalidosException(f"El nombre no puede superar {MAXIMO_NOMBRE} caracteres.")
        if len(self.slug) > MAXIMO_SLUG or not PATRON_SLUG.match(self.slug):
            raise DatosInvalidosException(
                "El slug debe tener minúsculas, números y guiones simples."
            )
        if isinstance(self.version, bool) or not isinstance(self.version, int) or self.version < 1:
            raise DatosInvalidosException("La versión del personaje debe ser un entero positivo.")
        if self.casa is not None:
            self.casa.validar()
        if self.ubicacion_muggle is not None:
            self.ubicacion_muggle.validar()
        if self.nacimiento is not None and self.nacimiento_provisional is not None:
            raise DatosInvalidosException(
                "Una fecha confirmada no puede convivir con la fecha provisional."
            )
        self._validar_alias()
        self._validar_nacionalidades()
        self._validar_longitudes()
        if self.imagen_url is not None and not self.imagen_url.startswith(("http://", "https://")):
            raise DatosInvalidosException(
                "La URL de la imagen debe comenzar por http:// o https://."
            )

    def _validar_nacionalidades(self) -> None:
        if any(not nacionalidad for nacionalidad in self.nacionalidad):
            raise DatosInvalidosException("Las nacionalidades no pueden estar vacías.")
        if any(len(nacionalidad) > MAXIMO_NACIONALIDAD for nacionalidad in self.nacionalidad):
            raise DatosInvalidosException(
                f"Cada nacionalidad no puede superar {MAXIMO_NACIONALIDAD} caracteres."
            )
        normalizadas = [nacionalidad.casefold() for nacionalidad in self.nacionalidad]
        if len(set(normalizadas)) != len(normalizadas):
            raise DatosInvalidosException("No se puede repetir la misma nacionalidad.")
        if (
            self.nacionalidad_provisional
            and len(self.nacionalidad_provisional) > MAXIMO_NACIONALIDAD
        ):
            raise DatosInvalidosException(
                f"La nacionalidad provisional no puede superar {MAXIMO_NACIONALIDAD} caracteres."
            )

    def _validar_alias(self) -> None:
        """Comprueba que los alias no estén vacíos, no se repitan y quepan."""
        if any(not alias for alias in self.alias):
            raise DatosInvalidosException("Los alias no pueden estar vacíos.")
        if any(len(alias) > MAXIMO_ALIAS for alias in self.alias):
            raise DatosInvalidosException(f"Cada alias no puede superar {MAXIMO_ALIAS} caracteres.")
        normalizados = [normalizar_texto(alias) for alias in self.alias]
        if len(set(normalizados)) != len(normalizados):
            raise DatosInvalidosException("No se puede repetir el mismo alias.")

    def _validar_longitudes(self) -> None:
        limites = (
            ("rol", self.rol, MAXIMO_ROL),
            ("especie", self.especie, MAXIMO_ESPECIE),
            ("género", self.genero, MAXIMO_GENERO),
            ("URL de imagen", self.imagen_url, MAXIMO_IMAGEN_URL),
        )
        for nombre, valor, maximo in limites:
            if valor is not None and len(valor) > maximo:
                raise DatosInvalidosException(
                    f"El campo '{nombre}' no puede superar {maximo} caracteres."
                )

    def actualizar(self, **cambios: Any) -> Personaje:
        """Devuelve una copia validada con los campos indicados cambiados."""
        conocidos = {campo.name for campo in fields(self)}
        desconocidos = set(cambios) - conocidos
        if desconocidos:
            raise DatosInvalidosException(
                "No se pueden actualizar campos desconocidos: " + ", ".join(sorted(desconocidos))
            )
        actualizado = replace(self, **cambios)
        actualizado.validar()
        return actualizado

    def asignar_ubicacion(self, ubicacion: Ubicacion | None) -> Personaje:
        """Devuelve una copia con la ubicación GPS reemplazada o eliminada."""
        actualizado = replace(self, ubicacion_muggle=ubicacion)
        actualizado.validar()
        return actualizado
