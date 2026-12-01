"""Pruebas del servicio de personajes con repositorios sustituidos."""

from __future__ import annotations

import asyncio
from dataclasses import replace
from decimal import Decimal
from uuid import uuid4

import pytest
from app.core.exceptions import (
    ConflictoDatosException,
    DatosInvalidosException,
    PersonajeNoEncontradoException,
)
from app.models.personaje import normalizar_texto
from app.repositories.personajes import FiltrosPersonajes
from app.schemas.personaje import PersonajeActualizacion, PersonajeAlta, PersonajeParche
from app.schemas.ubicacion import UbicacionEsquema
from app.services.personajes import ServicioPersonajes
from tests.fixtures.personajes import (
    ID_PERSONAJE,
    ID_PERSONAJE_SIN_COMPLEMENTO,
    personaje_de_ejemplo,
)
from tests.fixtures.repositorios import RepositorioPersonajesMemoria


def test_listar_delega_en_el_repositorio(servicio_personajes: ServicioPersonajes) -> None:
    personajes, total = asyncio.run(servicio_personajes.listar(FiltrosPersonajes()))

    assert total == 1
    assert personajes[0].id == ID_PERSONAJE


def test_obtener_combina_ficha_y_complemento_por_uuid(
    servicio_personajes: ServicioPersonajes,
) -> None:
    personaje, complemento = asyncio.run(servicio_personajes.obtener(ID_PERSONAJE))

    assert complemento is not None
    assert complemento.id == personaje.id == ID_PERSONAJE


def test_obtener_sin_complemento_devuelve_none(
    servicio_personajes: ServicioPersonajes,
    repositorio_personajes: RepositorioPersonajesMemoria,
) -> None:
    sin_complemento = replace(
        personaje_de_ejemplo(),
        id=ID_PERSONAJE_SIN_COMPLEMENTO,
        nombre="Draco Malfoy",
        slug="draco-malfoy",
    )
    asyncio.run(repositorio_personajes.insertar(sin_complemento))

    personaje, complemento = asyncio.run(servicio_personajes.obtener(ID_PERSONAJE_SIN_COMPLEMENTO))

    assert personaje.id == ID_PERSONAJE_SIN_COMPLEMENTO
    assert complemento is None


def test_obtener_inexistente_devuelve_404(servicio_personajes: ServicioPersonajes) -> None:
    with pytest.raises(PersonajeNoEncontradoException):
        asyncio.run(servicio_personajes.obtener(uuid4()))


def test_crear_genera_slug_y_normaliza_la_ubicacion(
    servicio_personajes: ServicioPersonajes,
) -> None:
    creado = asyncio.run(
        servicio_personajes.crear(
            PersonajeAlta(
                nombre="Hermione Granger",
                casa="Gryffindor",
                ubicacion_muggle=UbicacionEsquema(
                    latitud=Decimal("51.507351"),
                    longitud=Decimal("-0.127758"),
                    nombre_lugar="Londres",
                ),
            )
        )
    )

    assert creado.slug == "hermione-granger"
    assert creado.version == 1
    assert creado.casa is not None
    assert creado.casa.nombre == "Gryffindor"
    assert creado.ubicacion_muggle is not None
    assert creado.ubicacion_muggle.nombre_lugar == "Londres"


def test_parchear_distingue_campo_omitido_de_nulo_explicito(
    servicio_personajes: ServicioPersonajes,
) -> None:
    actualizado = asyncio.run(servicio_personajes.parchear(ID_PERSONAJE, PersonajeParche(rol=None)))

    assert actualizado.rol is None
    assert actualizado.especie == "Humano"


def test_parchear_sin_campos_rechaza_la_peticion(
    servicio_personajes: ServicioPersonajes,
) -> None:
    with pytest.raises(DatosInvalidosException):
        asyncio.run(servicio_personajes.parchear(ID_PERSONAJE, PersonajeParche()))


def test_parchear_con_version_antigua_devuelve_conflicto(
    servicio_personajes: ServicioPersonajes,
) -> None:
    with pytest.raises(ConflictoDatosException):
        asyncio.run(
            servicio_personajes.parchear(
                ID_PERSONAJE,
                PersonajeParche(especie="Mago"),
                version_esperada=99,
            )
        )


def test_reemplazar_limpia_los_campos_ausentes(
    servicio_personajes: ServicioPersonajes,
) -> None:
    actualizado = asyncio.run(
        servicio_personajes.reemplazar(ID_PERSONAJE, PersonajeActualizacion(nombre="Harry Potter"))
    )

    assert actualizado.casa is None
    assert actualizado.rol is None
    assert actualizado.nacionalidad == ()
    assert actualizado.ubicacion_muggle is None


def test_guardar_y_eliminar_ubicacion(servicio_personajes: ServicioPersonajes) -> None:
    madrid = UbicacionEsquema(latitud=40.416775, longitud=-3.703790, nombre_lugar="Madrid")

    con_ubicacion = asyncio.run(servicio_personajes.guardar_ubicacion(ID_PERSONAJE, madrid))
    sin_ubicacion = asyncio.run(servicio_personajes.guardar_ubicacion(ID_PERSONAJE, None))

    assert con_ubicacion.ubicacion_muggle is not None
    assert con_ubicacion.ubicacion_muggle.nombre_lugar == "Madrid"
    assert sin_ubicacion.ubicacion_muggle is None


def test_eliminar_inexistente_devuelve_404(servicio_personajes: ServicioPersonajes) -> None:
    with pytest.raises(PersonajeNoEncontradoException):
        asyncio.run(servicio_personajes.eliminar(uuid4()))


def test_eliminar_ficha_existente(
    servicio_personajes: ServicioPersonajes,
    repositorio_personajes: RepositorioPersonajesMemoria,
) -> None:
    asyncio.run(servicio_personajes.eliminar(ID_PERSONAJE))

    assert asyncio.run(repositorio_personajes.obtener(ID_PERSONAJE)) is None


def test_crear_normaliza_y_deduplica_alias(servicio_personajes: ServicioPersonajes) -> None:
    creado = asyncio.run(
        servicio_personajes.crear(
            PersonajeAlta(nombre="Nymphadora Tonks", alias=["Tonks", " tonks ", "Dora"])
        )
    )

    assert creado.alias == ("Tonks", "Dora")


def test_parchear_reemplaza_los_alias(servicio_personajes: ServicioPersonajes) -> None:
    actualizado = asyncio.run(
        servicio_personajes.parchear(ID_PERSONAJE, PersonajeParche(alias=["El Elegido"]))
    )

    assert actualizado.alias == ("El Elegido",)


def test_normalizar_texto_quita_tildes_y_mayusculas() -> None:
    assert normalizar_texto("El Niño que VIVIÓ") == "el nino que vivio"
