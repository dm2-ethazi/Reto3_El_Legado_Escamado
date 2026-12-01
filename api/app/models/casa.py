"""Entidad de dominio de una casa de Hogwarts.

Solo existen las cuatro casas del contrato. La pertenencia de un personaje es
opcional, pero cuando existe debe ser una de ellas.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Literal, get_args
from uuid import UUID

from app.core.exceptions import DatosInvalidosException

NOMBRES_CASA = ("Gryffindor", "Hufflepuff", "Ravenclaw", "Slytherin")

NombreCasa = Literal["Gryffindor", "Hufflepuff", "Ravenclaw", "Slytherin"]


@dataclass(frozen=True, slots=True)
class Casa:
    """Casa de Hogwarts a la que puede pertenecer un personaje."""

    nombre: str
    id: UUID | None = None

    def __post_init__(self) -> None:
        if isinstance(self.id, str):
            try:
                object.__setattr__(self, "id", UUID(self.id))
            except ValueError as exc:
                raise DatosInvalidosException("El identificador de la casa no es un UUID.") from exc
        self.validar()

    def validar(self) -> None:
        """Comprueba que el nombre es una de las cuatro casas admitidas."""
        if self.nombre not in NOMBRES_CASA:
            admitidas = ", ".join(NOMBRES_CASA)
            raise DatosInvalidosException(
                f"La casa '{self.nombre}' no es válida; debe ser una de: {admitidas}."
            )

    @classmethod
    def nombres(cls) -> tuple[str, ...]:
        """Devuelve las casas admitidas según el tipo `NombreCasa`."""
        return tuple(get_args(NombreCasa)) or NOMBRES_CASA
