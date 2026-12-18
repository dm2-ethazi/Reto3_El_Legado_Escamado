"""Pruebas de las reglas de las entidades del dominio."""

from __future__ import annotations

from dataclasses import replace
from datetime import date
from decimal import Decimal

import pytest
from app.core.exceptions import DatosInvalidosException
from app.models.casa import Casa
from app.models.personaje import MAXIMO_SLUG, Personaje, generar_slug
from app.models.ubicacion import Ubicacion


def _personaje(**cambios: object) -> Personaje:
    datos: dict[str, object] = {"nombre": "Harry Potter", "slug": "harry-potter"}
    datos.update(cambios)
    return Personaje(**datos)


def test_permite_personaje_sin_casa() -> None:
    personaje = _personaje()

    personaje.validar()

    assert personaje.casa is None


def test_rechaza_casa_fuera_de_las_cuatro() -> None:
    with pytest.raises(DatosInvalidosException):
        Casa(nombre="Durmstrang")


@pytest.mark.parametrize(
    "slug", ["Harry-Potter", "harry potter", "harry_potter", "-harry", "harry-"]
)
def test_rechaza_slugs_invalidos(slug: str) -> None:
    with pytest.raises(DatosInvalidosException):
        _personaje(slug=slug).validar()


def test_generar_slug_quita_tildes_y_signos() -> None:
    assert generar_slug("  José Álvarez-Núñez  ") == "jose-alvarez-nunez"
    assert generar_slug("Hermione Granger") == "hermione-granger"


def test_generar_slug_no_supera_el_maximo() -> None:
    assert len(generar_slug("a" * 400)) <= MAXIMO_SLUG


def test_ubicacion_incompleta_no_es_valida() -> None:
    with pytest.raises(DatosInvalidosException):
        Ubicacion(Decimal("40"), None, "Madrid").validar()


@pytest.mark.parametrize(
    ("latitud", "longitud", "nombre"),
    [
        (Decimal("90.1"), Decimal("0"), "Fuera"),
        (Decimal("0"), Decimal("-180.1"), "Fuera"),
        (Decimal("0"), Decimal("0"), "   "),
        (Decimal("0"), Decimal("0"), "x" * 101),
        (Decimal("NaN"), Decimal("0"), "No finita"),
    ],
)
def test_ubicacion_valida_rangos_y_nombre(latitud: Decimal, longitud: Decimal, nombre: str) -> None:
    with pytest.raises(DatosInvalidosException):
        Ubicacion(latitud, longitud, nombre).validar()


def test_actualizar_devuelve_una_copia_validada() -> None:
    original = _personaje()

    actualizado = original.actualizar(rol="Profesor")

    assert actualizado.rol == "Profesor"
    assert original.rol is None
    assert actualizado is not original


def test_actualizar_rechaza_campos_desconocidos() -> None:
    with pytest.raises(DatosInvalidosException):
        _personaje().actualizar(altura=180)


def test_asignar_ubicacion_reemplaza_y_elimina() -> None:
    personaje = _personaje()
    madrid = Ubicacion(Decimal("40.416775"), Decimal("-3.703790"), "Madrid")

    con_ubicacion = personaje.asignar_ubicacion(madrid)
    sin_ubicacion = con_ubicacion.asignar_ubicacion(None)

    assert con_ubicacion.ubicacion_muggle == madrid
    assert sin_ubicacion.ubicacion_muggle is None
    assert personaje.ubicacion_muggle is None


def test_rechaza_fecha_confirmada_y_provisional_a_la_vez() -> None:
    with pytest.raises(DatosInvalidosException):
        _personaje(
            nacimiento=date(1980, 7, 31),
            nacimiento_provisional="31 de julio de 1980",
        ).validar()


def test_rechaza_nacionalidad_repetida_sin_distinguir_mayusculas() -> None:
    with pytest.raises(DatosInvalidosException):
        _personaje(nacionalidad=("británica", "BRITÁNICA")).validar()


def test_rechaza_url_de_imagen_no_http() -> None:
    with pytest.raises(DatosInvalidosException):
        _personaje(imagen_url="javascript:alert(1)").validar()


def test_normaliza_textos_opcionales() -> None:
    personaje = _personaje(rol="  Estudiante  ", descripcion="   ")

    assert personaje.rol == "Estudiante"
    assert personaje.descripcion is None


def test_reemplazo_conserva_identidad() -> None:
    personaje = _personaje()
    copia = replace(personaje, nombre="Otro nombre")

    assert copia.slug == personaje.slug
    assert copia.nombre == "Otro nombre"
