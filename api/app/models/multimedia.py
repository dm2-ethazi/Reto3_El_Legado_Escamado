"""Jerarquía de dominio de los archivos multimedia.

`Multimedia` concentra las reglas comunes (UUID del personaje, ruta segura,
MIME real admitido, tamaño, huella y fecha) y las especializaciones añaden lo
propio de cada formato. `Imagen` distingue la fotografía de perfil de la galería
y `Video` comprueba que la duración real no supera los 60 segundos. `Medio` es
la unión de ambos, que es lo que guarda la tabla `medios`.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from pathlib import PurePosixPath
from typing import ClassVar
from uuid import UUID

from app.core.exceptions import (
    ArchivoDemasiadoGrandeException,
    ArchivoInvalidoException,
    VideoDuracionException,
)

MAXIMO_BYTES_IMAGEN = 25 * 1024 * 1024
MAXIMO_BYTES_VIDEO = 50 * 1024 * 1024
DURACION_MAXIMA_SEGUNDOS = 60.0
TIPOS_IMAGEN = ("perfil", "galeria")


def _a_uuid(valor: UUID | str, campo: str) -> UUID:
    """Convierte un UUID o su texto y rechaza el resto."""
    try:
        return UUID(str(valor))
    except (AttributeError, TypeError, ValueError) as exc:
        raise ArchivoInvalidoException(f"El campo '{campo}' debe ser un UUID.") from exc


@dataclass(frozen=True, slots=True, kw_only=True)
class Multimedia:
    """Archivo asociado a un personaje, sin importar su formato."""

    personaje_id: UUID
    ruta: str
    mime: str
    bytes: int
    fecha: datetime
    id: UUID | None = None
    huella: str | None = None
    revision: int = 1

    MIMES_ADMITIDOS: ClassVar[frozenset[str]] = frozenset()
    # Cada especialización fija su tope; la base no se instancia.
    MAXIMO_BYTES: ClassVar[int | None] = None

    def __post_init__(self) -> None:
        object.__setattr__(self, "personaje_id", _a_uuid(self.personaje_id, "personaje_id"))
        if self.id is not None:
            object.__setattr__(self, "id", _a_uuid(self.id, "id"))
        object.__setattr__(self, "mime", self.mime.strip().lower())
        object.__setattr__(self, "ruta", self.ruta.strip())
        self.validar()

    def validar(self) -> None:
        """Aplica las reglas comunes y las de la especialización."""
        self._validar_comun()
        self._validar_especifico()

    def _validar_comun(self) -> None:
        if not self.ruta:
            raise ArchivoInvalidoException("La ruta del archivo no puede estar vacía.")
        ruta = PurePosixPath(self.ruta.replace("\\", "/"))
        if ruta.is_absolute() or ".." in ruta.parts:
            raise ArchivoInvalidoException("La ruta del archivo no es segura.")
        if self.mime not in self.MIMES_ADMITIDOS:
            raise ArchivoInvalidoException(f"El formato '{self.mime}' no está admitido.")
        if isinstance(self.bytes, bool) or self.bytes <= 0:
            raise ArchivoInvalidoException("El tamaño del archivo debe ser positivo.")
        maximo = self.MAXIMO_BYTES
        if maximo is not None and self.bytes > maximo:
            raise ArchivoDemasiadoGrandeException(f"El archivo supera el límite de {maximo} bytes.")
        if not isinstance(self.fecha, datetime):
            raise ArchivoInvalidoException("La fecha del archivo no es válida.")
        if (
            isinstance(self.revision, bool)
            or not isinstance(self.revision, int)
            or self.revision < 1
        ):
            raise ArchivoInvalidoException("La revisión del medio debe ser un entero positivo.")
        if self.huella is not None:
            huella = self.huella.strip().lower()
            object.__setattr__(self, "huella", huella)
            if len(huella) != 64 or any(caracter not in "0123456789abcdef" for caracter in huella):
                raise ArchivoInvalidoException(
                    "La huella del archivo debe ser un SHA-256 en hexadecimal."
                )

    def _validar_especifico(self) -> None:
        """Gancho de validación que sobrescriben las especializaciones."""


@dataclass(frozen=True, slots=True, kw_only=True)
class Imagen(Multimedia):
    """Imagen JPG o PNG, de perfil o de galería."""

    tipo: str = "galeria"
    ancho: int | None = None
    alto: int | None = None

    MIMES_ADMITIDOS: ClassVar[frozenset[str]] = frozenset({"image/jpeg", "image/png"})
    MAXIMO_BYTES: ClassVar[int] = MAXIMO_BYTES_IMAGEN

    def _validar_especifico(self) -> None:
        if self.tipo not in TIPOS_IMAGEN:
            raise ArchivoInvalidoException(
                f"El tipo de imagen debe ser uno de: {', '.join(TIPOS_IMAGEN)}."
            )
        for nombre, valor in (("ancho", self.ancho), ("alto", self.alto)):
            if valor is not None and (isinstance(valor, bool) or valor <= 0):
                raise ArchivoInvalidoException(f"El campo '{nombre}' debe ser positivo.")


@dataclass(frozen=True, slots=True, kw_only=True)
class Video(Multimedia):
    """Vídeo MP4 o WebM con una duración real máxima de 60 segundos."""

    duracion_segundos: float

    MIMES_ADMITIDOS: ClassVar[frozenset[str]] = frozenset({"video/mp4", "video/webm"})
    MAXIMO_BYTES: ClassVar[int] = MAXIMO_BYTES_VIDEO

    def comprobar_duracion(self) -> None:
        """Rechaza duraciones no positivas o superiores al máximo del contrato."""
        duracion = self.duracion_segundos
        if isinstance(duracion, bool) or not isinstance(duracion, int | float) or duracion <= 0:
            raise ArchivoInvalidoException("La duración del vídeo debe ser un número positivo.")
        if duracion > DURACION_MAXIMA_SEGUNDOS:
            raise VideoDuracionException(
                f"El vídeo dura {duracion:.1f} s y el máximo son {DURACION_MAXIMA_SEGUNDOS:.0f} s."
            )

    def _validar_especifico(self) -> None:
        self.comprobar_duracion()


Medio = Imagen | Video
"""Un medio publicado de la ficha: una imagen o un vídeo."""
