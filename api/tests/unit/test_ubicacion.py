"""Pruebas del esquema Pydantic de la ubicación GPS."""

from __future__ import annotations

from decimal import Decimal

import pytest
from app.schemas.ubicacion import UbicacionEsquema
from pydantic import ValidationError


def test_acepta_coordenadas_limite() -> None:
    ubicacion = UbicacionEsquema(
        latitud=Decimal("-90"), longitud=Decimal("180"), nombre_lugar="Límite"
    )

    assert ubicacion.latitud == Decimal("-90")
    assert ubicacion.longitud == Decimal("180")


@pytest.mark.parametrize(
    ("latitud", "longitud"),
    [(Decimal("90.000001"), Decimal("0")), (Decimal("0"), Decimal("-180.000001"))],
)
def test_rechaza_coordenadas_fuera_de_rango(latitud: Decimal, longitud: Decimal) -> None:
    with pytest.raises(ValidationError):
        UbicacionEsquema(latitud=latitud, longitud=longitud, nombre_lugar="Fuera")


@pytest.mark.parametrize("nombre", ["", "   ", "x" * 101])
def test_rechaza_nombres_invalidos(nombre: str) -> None:
    with pytest.raises(ValidationError):
        UbicacionEsquema(latitud=Decimal("40"), longitud=Decimal("-3"), nombre_lugar=nombre)


def test_recorta_espacios_del_nombre() -> None:
    ubicacion = UbicacionEsquema(
        latitud=Decimal("40"), longitud=Decimal("-3"), nombre_lugar="  Madrid  "
    )

    assert ubicacion.nombre_lugar == "Madrid"


def test_convierte_al_dominio_con_decimales() -> None:
    esquema = UbicacionEsquema(latitud=40.5, longitud=-3.25, nombre_lugar="Madrid")

    dominio = esquema.a_dominio()

    assert dominio.latitud == Decimal("40.5")
    assert dominio.longitud == Decimal("-3.25")
    assert dominio.nombre_lugar == "Madrid"


def test_rechaza_campos_desconocidos() -> None:
    with pytest.raises(ValidationError):
        UbicacionEsquema(latitud=40, longitud=-3, nombre_lugar="Madrid", altitud=600)
