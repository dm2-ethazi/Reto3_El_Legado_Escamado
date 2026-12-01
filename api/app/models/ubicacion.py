"""Entidad de dominio de la ubicación GPS de un personaje.

La ubicación es un atributo compuesto de la ficha: o está completa, o no
existe. La clase normaliza los valores, expone `validar()` con las mismas
reglas que la restricción `personajes_ubicacion_valida` y `a_secuencia()` para
que psycopg serialice el tipo compuesto `tipo_ubicacion`.
"""

from __future__ import annotations

from dataclasses import dataclass
from decimal import Decimal, InvalidOperation

from app.core.exceptions import DatosInvalidosException

MAXIMA_LATITUD = Decimal("90")
MAXIMA_LONGITUD = Decimal("180")
MAXIMO_NOMBRE_LUGAR = 100


def _a_decimal(valor: Decimal | int | float | str | None) -> Decimal | None:
    """Convierte el valor a Decimal sin perder precisión; `None` se conserva."""
    if valor is None:
        return None
    if isinstance(valor, bool):
        raise DatosInvalidosException("Las coordenadas deben ser numéricas.")
    try:
        return Decimal(str(valor))
    except (InvalidOperation, ValueError) as exc:
        raise DatosInvalidosException("Las coordenadas deben ser numéricas.") from exc


@dataclass(frozen=True, slots=True)
class Ubicacion:
    """Ubicación GPS de un personaje.

    Se permite construirla con componentes nulos porque también adapta el
    compuesto que devuelve psycopg; `validar()` es quien exige que, cuando la
    ubicación existe, estén los tres campos y dentro de rango.
    """

    latitud: Decimal | None = None
    longitud: Decimal | None = None
    nombre_lugar: str | None = None

    def __post_init__(self) -> None:
        object.__setattr__(self, "latitud", _a_decimal(self.latitud))
        object.__setattr__(self, "longitud", _a_decimal(self.longitud))
        if self.nombre_lugar is not None:
            object.__setattr__(self, "nombre_lugar", self.nombre_lugar.strip())

    def validar(self) -> None:
        """Comprueba que los tres componentes existen y están en rango."""
        latitud, longitud, nombre = self.latitud, self.longitud, self.nombre_lugar
        if latitud is None or longitud is None or nombre is None:
            raise DatosInvalidosException(
                "La ubicación debe tener latitud, longitud y nombre del lugar."
            )
        if not latitud.is_finite() or not longitud.is_finite():
            raise DatosInvalidosException("Las coordenadas deben ser números finitos.")
        if not -MAXIMA_LATITUD <= latitud <= MAXIMA_LATITUD:
            raise DatosInvalidosException("La latitud debe estar entre -90 y 90.")
        if not -MAXIMA_LONGITUD <= longitud <= MAXIMA_LONGITUD:
            raise DatosInvalidosException("La longitud debe estar entre -180 y 180.")
        if not nombre:
            raise DatosInvalidosException("El nombre del lugar no puede estar vacío.")
        if len(nombre) > MAXIMO_NOMBRE_LUGAR:
            raise DatosInvalidosException(
                f"El nombre del lugar no puede superar {MAXIMO_NOMBRE_LUGAR} caracteres."
            )

    def a_secuencia(self) -> list[object]:
        """Devuelve los campos en el orden en que los declara PostgreSQL."""
        return [self.latitud, self.longitud, self.nombre_lugar]
