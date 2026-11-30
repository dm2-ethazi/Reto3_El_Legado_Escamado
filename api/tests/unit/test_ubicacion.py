"""Pruebas del esquema Pydantic de la ubicación GPS."""

from __future__ import annotations

from decimal import Decimal

import pytest
from app.schemas.ubicacion import Ubicacion
from pydantic import ValidationError


def test_acepta_coordenadas_limite() -> None:
    ubicacion = Ubicacion(latitud=Decimal("-90"), longitud=Decimal("180"), nombre_lugar="Límite")

    assert ubicacion.latitud == Decimal("-90")
    assert ubicacion.longitud == Decimal("180")


@pytest.mark.parametrize(
    ("latitud", "longitud"),
    [(Decimal("90.000001"), Decimal("0")), (Decimal("0"), Decimal("-180.000001"))],
)
def test_rechaza_coordenadas_fuera_de_rango(latitud: Decimal, longitud: Decimal) -> None:
    with pytest.raises(ValidationError):
        Ubicacion(latitud=latitud, longitud=longitud, nombre_lugar="Fuera")


@pytest.mark.parametrize("nombre", ["", "   ", "x" * 101])
def test_rechaza_nombres_invalidos(nombre: str) -> None:
    with pytest.raises(ValidationError):
        Ubicacion(latitud=Decimal("40"), longitud=Decimal("-3"), nombre_lugar=nombre)


def test_recorta_espacios_del_nombre() -> None:
    ubicacion = Ubicacion(latitud=Decimal("40"), longitud=Decimal("-3"), nombre_lugar="  Madrid  ")

    assert ubicacion.nombre_lugar == "Madrid"
