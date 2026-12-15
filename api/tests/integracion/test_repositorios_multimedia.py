"""Pruebas reales del repositorio PostgreSQL de medios.

Se ejecutan sobre la base desechable de la sesión y se omiten si PostgreSQL no
está levantado. Usan UUID y rutas únicos y borran lo que crean.
"""

from __future__ import annotations

import asyncio
from datetime import UTC, datetime
from functools import partial
from uuid import UUID, uuid4

import pytest
from app.core.config import Configuracion
from app.models.multimedia import Imagen
from app.models.personaje import Personaje
from app.repositories.multimedia import RepositorioMultimediaPostgreSQL
from app.repositories.personajes import RepositorioPersonajesPostgreSQL

pytestmark = pytest.mark.integracion

_ejecutar = partial(asyncio.run, loop_factory=asyncio.SelectorEventLoop)


@pytest.fixture
def repositorio_personajes(
    configuracion_pruebas: Configuracion,
) -> RepositorioPersonajesPostgreSQL:
    """Repositorio de fichas conectado a la base de pruebas."""
    return RepositorioPersonajesPostgreSQL(configuracion_pruebas)


@pytest.fixture
def repositorio_medios(
    configuracion_pruebas: Configuracion,
) -> RepositorioMultimediaPostgreSQL:
    """Repositorio de medios conectado a la base de pruebas."""
    return RepositorioMultimediaPostgreSQL(configuracion_pruebas)


def _imagen(personaje_id: UUID, tipo: str = "galeria", **cambios: object) -> Imagen:
    datos: dict[str, object] = {
        "personaje_id": personaje_id,
        "tipo": tipo,
        "mime": "image/png",
        "bytes": 128,
        "ruta": f"medios/{personaje_id}/{uuid4().hex}.png",
        "ancho": 640,
        "alto": 480,
        "fecha": datetime.now(UTC),
    }
    datos.update(cambios)
    return Imagen(**datos)


def _crear_personaje(repositorio: RepositorioPersonajesPostgreSQL) -> Personaje:
    sufijo = uuid4().hex[:10]
    return _ejecutar(
        repositorio.insertar(Personaje(nombre=f"Personaje {sufijo}", slug=f"personaje-{sufijo}"))
    )


def test_guarda_lista_y_lee_los_medios_de_una_ficha(
    repositorio_personajes: RepositorioPersonajesPostgreSQL,
    repositorio_medios: RepositorioMultimediaPostgreSQL,
) -> None:
    personaje = _crear_personaje(repositorio_personajes)
    assert personaje.id is not None

    try:
        perfil, anterior = _ejecutar(
            repositorio_medios.guardar(_imagen(personaje.id, tipo="perfil"))
        )
        galeria, _ = _ejecutar(repositorio_medios.guardar(_imagen(personaje.id)))

        assert anterior is None
        assert perfil.id is not None
        assert perfil.tipo == "perfil"
        assert perfil.ancho == 640

        leido = _ejecutar(repositorio_medios.obtener(perfil.id))
        assert leido is not None
        assert leido.ruta == perfil.ruta
        assert leido.mime == "image/png"

        medios = _ejecutar(repositorio_medios.listar(personaje.id))
        assert [(medio.tipo, medio.id) for medio in medios] == [
            ("perfil", perfil.id),
            ("galeria", galeria.id),
        ]
    finally:
        _ejecutar(repositorio_personajes.eliminar(personaje.id))


def test_reemplazar_el_retrato_conserva_uno_solo_y_devuelve_la_ruta_anterior(
    repositorio_personajes: RepositorioPersonajesPostgreSQL,
    repositorio_medios: RepositorioMultimediaPostgreSQL,
) -> None:
    personaje = _crear_personaje(repositorio_personajes)
    assert personaje.id is not None

    try:
        primero, _ = _ejecutar(repositorio_medios.guardar(_imagen(personaje.id, tipo="perfil")))
        segundo, anterior = _ejecutar(
            repositorio_medios.guardar(_imagen(personaje.id, tipo="perfil"))
        )

        assert anterior == primero.ruta
        assert _ejecutar(repositorio_medios.obtener(primero.id)) is None

        retratos = [
            medio
            for medio in _ejecutar(repositorio_medios.listar(personaje.id))
            if medio.tipo == "perfil"
        ]
        assert [medio.id for medio in retratos] == [segundo.id]
    finally:
        _ejecutar(repositorio_personajes.eliminar(personaje.id))


def test_eliminar_un_medio_borra_solo_su_fila_y_devuelve_la_ruta(
    repositorio_personajes: RepositorioPersonajesPostgreSQL,
    repositorio_medios: RepositorioMultimediaPostgreSQL,
) -> None:
    personaje = _crear_personaje(repositorio_personajes)
    assert personaje.id is not None

    try:
        perfil, _ = _ejecutar(repositorio_medios.guardar(_imagen(personaje.id, tipo="perfil")))
        galeria, _ = _ejecutar(repositorio_medios.guardar(_imagen(personaje.id)))

        ruta = _ejecutar(repositorio_medios.eliminar(galeria.id))

        assert ruta == galeria.ruta
        assert _ejecutar(repositorio_medios.eliminar(galeria.id)) is None
        assert _ejecutar(repositorio_medios.obtener(galeria.id)) is None
        assert _ejecutar(repositorio_medios.obtener(perfil.id)) is not None
    finally:
        _ejecutar(repositorio_personajes.eliminar(personaje.id))


def test_borrar_la_ficha_elimina_sus_medios_en_cascada(
    repositorio_personajes: RepositorioPersonajesPostgreSQL,
    repositorio_medios: RepositorioMultimediaPostgreSQL,
) -> None:
    personaje = _crear_personaje(repositorio_personajes)
    assert personaje.id is not None

    creado, _ = _ejecutar(repositorio_medios.guardar(_imagen(personaje.id, tipo="perfil")))

    assert _ejecutar(repositorio_personajes.eliminar(personaje.id))
    assert _ejecutar(repositorio_medios.obtener(creado.id)) is None
    assert _ejecutar(repositorio_medios.listar(personaje.id)) == []
