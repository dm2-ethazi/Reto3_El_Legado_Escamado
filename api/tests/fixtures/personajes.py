"""Fichas y complementos de ejemplo para las pruebas sin bases de datos."""

from __future__ import annotations

from decimal import Decimal
from uuid import UUID

from app.models.casa import Casa
from app.models.personaje import Personaje
from app.models.ubicacion import Ubicacion
from app.xml.complemento import ComplementoXML

ID_PERSONAJE = UUID("5b1f0d2a-1111-4a1e-9c3d-000000000001")
ID_PERSONAJE_SIN_COMPLEMENTO = UUID("5b1f0d2a-2222-4a1e-9c3d-000000000002")


def personaje_de_ejemplo() -> Personaje:
    """Devuelve una ficha completa y válida de Harry Potter."""
    return Personaje(
        id=ID_PERSONAJE,
        nombre="Harry Potter",
        slug="harry-potter",
        casa=Casa(nombre="Gryffindor"),
        rol="Estudiante",
        descripcion="El niño que vivió.",
        nacimiento_provisional="31 de julio de 1980",
        nacionalidad=("británica",),
        alias=("El niño que vivió",),
        especie="Humano",
        genero="Masculino",
        imagen_url="https://potterdb.example/harry.png",
        ubicacion_muggle=Ubicacion(Decimal("51.507351"), Decimal("-0.127758"), "Londres"),
        version=1,
    )


def complemento_de_ejemplo() -> ComplementoXML:
    """Devuelve el complemento XML del mismo UUID que la ficha."""
    return ComplementoXML(
        id=ID_PERSONAJE,
        patronus="Ciervo",
        historia="Hijo de Lily y James Potter.",
        varitas=("Acebo y pluma de fénix",),
        revision=1,
    )
