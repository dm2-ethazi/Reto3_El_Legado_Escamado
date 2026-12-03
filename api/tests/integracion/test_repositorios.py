"""Pruebas reales del repositorio PostgreSQL de personajes.

Se ejecutan sobre la base desechable de la sesión y se omiten si PostgreSQL no
está levantado. Cada prueba usa slugs únicos y limpia lo que crea.
"""

from __future__ import annotations

import asyncio
from dataclasses import replace
from decimal import Decimal
from functools import partial
from uuid import UUID, uuid4

import pytest
from app.core.config import Configuracion
from app.core.exceptions import ConflictoDatosException
from app.models.casa import Casa
from app.models.personaje import Personaje
from app.models.ubicacion import Ubicacion
from app.repositories.personajes import (
    FiltrosPersonajes,
    RepositorioPersonajesPostgreSQL,
)

pytestmark = pytest.mark.integracion

_ejecutar = partial(asyncio.run, loop_factory=asyncio.SelectorEventLoop)


@pytest.fixture
def repositorio(configuracion_pruebas: Configuracion) -> RepositorioPersonajesPostgreSQL:
    """Repositorio conectado a la base de pruebas de la sesión."""
    return RepositorioPersonajesPostgreSQL(configuracion_pruebas)


def _personaje(**cambios: object) -> Personaje:
    sufijo = uuid4().hex[:10]
    datos: dict[str, object] = {
        "nombre": f"Personaje {sufijo}",
        "slug": f"personaje-{sufijo}",
    }
    datos.update(cambios)
    return Personaje(**datos)


def _borrar(repositorio: RepositorioPersonajesPostgreSQL, identificador: UUID | None) -> None:
    if identificador is not None:
        _ejecutar(repositorio.eliminar(identificador))


def test_insertar_y_leer_ficha_completa(
    repositorio: RepositorioPersonajesPostgreSQL,
) -> None:
    personaje = _personaje(
        casa=Casa(nombre="Ravenclaw"),
        rol="Estudiante",
        nacionalidad=("británica", "irlandesa"),
        ubicacion_muggle=Ubicacion(Decimal("51.507351"), Decimal("-0.127758"), "Londres"),
    )
    creado = _ejecutar(repositorio.insertar(personaje))

    try:
        assert creado.id is not None
        assert creado.version == 1
        assert creado.casa is not None
        assert creado.casa.nombre == "Ravenclaw"
        assert creado.nacionalidad == ("británica", "irlandesa")
        assert creado.ubicacion_muggle is not None
        assert creado.ubicacion_muggle.nombre_lugar == "Londres"

        leido = _ejecutar(repositorio.obtener(creado.id))
        assert leido == creado
    finally:
        _borrar(repositorio, creado.id)


def test_listar_filtra_ordena_y_pagina(
    repositorio: RepositorioPersonajesPostgreSQL,
) -> None:
    sufijo = uuid4().hex[:8]
    primero = _personaje(
        nombre=f"Albus {sufijo}",
        rol="Profesor",
        especie="Humano",
        casa=Casa(nombre="Gryffindor"),
    )
    segundo = _personaje(nombre=f"Zoe {sufijo}", especie="Fantasma")
    creados = [
        _ejecutar(repositorio.insertar(primero)),
        _ejecutar(repositorio.insertar(segundo)),
    ]

    try:
        pagina, total = _ejecutar(repositorio.listar(FiltrosPersonajes(nombre=sufijo)))
        assert total == 2
        assert [personaje.nombre for personaje in pagina] == [
            f"Albus {sufijo}",
            f"Zoe {sufijo}",
        ]

        primera_pagina, _ = _ejecutar(
            repositorio.listar(FiltrosPersonajes(nombre=sufijo, pagina=1, tamano=1))
        )
        segunda_pagina, _ = _ejecutar(
            repositorio.listar(FiltrosPersonajes(nombre=sufijo, pagina=2, tamano=1))
        )
        assert [personaje.nombre for personaje in primera_pagina] == [f"Albus {sufijo}"]
        assert [personaje.nombre for personaje in segunda_pagina] == [f"Zoe {sufijo}"]

        por_casa, _ = _ejecutar(
            repositorio.listar(FiltrosPersonajes(nombre=sufijo, casa="Gryffindor"))
        )
        assert [personaje.nombre for personaje in por_casa] == [f"Albus {sufijo}"]

        por_rol, _ = _ejecutar(repositorio.listar(FiltrosPersonajes(nombre=sufijo, rol="profesor")))
        assert [personaje.nombre for personaje in por_rol] == [f"Albus {sufijo}"]

        por_especie, _ = _ejecutar(
            repositorio.listar(FiltrosPersonajes(nombre=sufijo, especie="FANTASMA"))
        )
        assert [personaje.nombre for personaje in por_especie] == [f"Zoe {sufijo}"]
    finally:
        for creado in creados:
            _borrar(repositorio, creado.id)


def test_actualizar_incrementa_version_y_persiste_cambios(
    repositorio: RepositorioPersonajesPostgreSQL,
) -> None:
    creado = _ejecutar(repositorio.insertar(_personaje(nacionalidad=("británica",))))
    try:
        modificado = replace(
            creado,
            nombre="Nombre actualizado",
            ubicacion_muggle=Ubicacion(Decimal("40.416775"), Decimal("-3.703790"), "Madrid"),
        )

        actualizado = _ejecutar(repositorio.actualizar(modificado, creado.version))

        assert actualizado.version == creado.version + 1
        assert actualizado.nombre == "Nombre actualizado"
        assert actualizado.ubicacion_muggle is not None
        assert actualizado.ubicacion_muggle.nombre_lugar == "Madrid"
    finally:
        _borrar(repositorio, creado.id)


def test_rechaza_version_desactualizada(repositorio: RepositorioPersonajesPostgreSQL) -> None:
    creado = _ejecutar(repositorio.insertar(_personaje()))
    try:
        _ejecutar(repositorio.actualizar(replace(creado, nombre="Primera"), creado.version))

        with pytest.raises(ConflictoDatosException):
            _ejecutar(repositorio.actualizar(replace(creado, nombre="Segunda"), creado.version))
    finally:
        _borrar(repositorio, creado.id)


def test_rechaza_slug_duplicado(repositorio: RepositorioPersonajesPostgreSQL) -> None:
    primero = _personaje()
    creado = _ejecutar(repositorio.insertar(primero))
    try:
        with pytest.raises(ConflictoDatosException):
            _ejecutar(repositorio.insertar(_personaje(slug=primero.slug)))
    finally:
        _borrar(repositorio, creado.id)


def test_eliminar_devuelve_si_existia(repositorio: RepositorioPersonajesPostgreSQL) -> None:
    creado = _ejecutar(repositorio.insertar(_personaje()))

    assert _ejecutar(repositorio.eliminar(creado.id)) is True
    assert _ejecutar(repositorio.eliminar(creado.id)) is False


def test_alias_y_busqueda_sin_tildes(repositorio: RepositorioPersonajesPostgreSQL) -> None:
    creado = _ejecutar(
        repositorio.insertar(_personaje(nombre="Álvaro Núñez", alias=("El Niño", "Alvarito")))
    )

    try:
        leido = _ejecutar(repositorio.obtener(creado.id))
        assert leido is not None
        assert leido.alias == ("Alvarito", "El Niño")

        por_nombre, _ = _ejecutar(repositorio.listar(FiltrosPersonajes(nombre="alvaro")))
        assert [personaje.id for personaje in por_nombre] == [creado.id]

        nombre_no_busca_alias, _ = _ejecutar(repositorio.listar(FiltrosPersonajes(nombre="nino")))
        assert nombre_no_busca_alias == []

        por_alias, _ = _ejecutar(repositorio.listar(FiltrosPersonajes(alias="nino")))
        assert [personaje.id for personaje in por_alias] == [creado.id]

        filtrado, _ = _ejecutar(repositorio.listar(FiltrosPersonajes(alias="EL NINO")))
        assert [personaje.id for personaje in filtrado] == [creado.id]

        sin_coincidencias, _ = _ejecutar(repositorio.listar(FiltrosPersonajes(alias="Elegido")))
        assert sin_coincidencias == []

        actualizado = _ejecutar(repositorio.actualizar(replace(leido, alias=("El Elegido",)), 1))
        assert actualizado.alias == ("El Elegido",)

        por_alias_parcial, _ = _ejecutar(repositorio.listar(FiltrosPersonajes(alias="elegi")))
        assert [personaje.id for personaje in por_alias_parcial] == [creado.id]
    finally:
        _borrar(repositorio, creado.id)
