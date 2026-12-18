"""Pruebas del esquema Pydantic y del dominio de la ubicación GPS (R3-25)."""

from __future__ import annotations

from datetime import UTC, datetime
from decimal import Decimal

import pytest
from app.core.exceptions import DatosInvalidosException
from app.models.ubicacion import Ubicacion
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


def test_la_api_fija_la_fecha_y_el_origen_al_escribir() -> None:
    esquema = UbicacionEsquema(latitud=40, longitud=-3, nombre_lugar="Madrid", origen="importacion")
    momento = datetime(2026, 12, 10, 8, 0, tzinfo=UTC)

    dominio = esquema.a_dominio(momento=momento)

    assert dominio.origen == "local"
    assert dominio.actualizada_en == momento


def test_la_respuesta_publica_la_fecha_y_el_origen() -> None:
    momento = datetime(2026, 12, 10, 8, 0, tzinfo=UTC)
    ubicacion = Ubicacion(
        Decimal("40.4"), Decimal("-3.7"), "Madrid", actualizada_en=momento, origen="local"
    )

    esquema = UbicacionEsquema.desde_dominio(ubicacion)

    assert esquema.actualizada_en == momento
    assert esquema.origen == "local"


def test_el_dominio_rechaza_un_origen_desconocido() -> None:
    with pytest.raises(DatosInvalidosException):
        Ubicacion(latitud=40, longitud=-3, nombre_lugar="Madrid", origen="satelite").validar()


def test_el_dominio_serializa_los_cinco_campos_del_compuesto() -> None:
    momento = datetime(2026, 12, 10, 8, 0, tzinfo=UTC)
    ubicacion = Ubicacion(40, -3, "Madrid", momento, "local")

    assert ubicacion.a_secuencia() == [Decimal("40"), Decimal("-3"), "Madrid", momento, "local"]
