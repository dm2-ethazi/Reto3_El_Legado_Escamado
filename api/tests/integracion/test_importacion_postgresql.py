"""Pruebas reales del repositorio de importación sobre PostgreSQL (R3-15).

Cubren lo que no se puede comprobar con dobles: el upsert por `fuente_id`, que
reimportar conserve el UUID y no duplique, que no se pisen los cambios locales y
que un lote fallido no deje fichas escritas. Cada prueba borra lo que crea para
no interferir con las búsquedas de otras pruebas de la sesión.
"""

from __future__ import annotations

import asyncio
from collections.abc import Iterator
from dataclasses import replace
from datetime import UTC, date, datetime
from functools import partial
from typing import Any
from uuid import UUID, uuid4

import psycopg
import pytest
from app.core.config import Configuracion
from app.core.exceptions import DatosInvalidosException, PersistenciaException
from app.models.sincronizacion import (
    Lote,
    PaginaDescargada,
    PersonajeImportado,
    RecuentoLote,
)
from app.repositories.importacion import RepositorioImportacionPostgreSQL
from app.repositories.personajes import RepositorioPersonajesPostgreSQL

pytestmark = pytest.mark.integracion

# psycopg asíncrono no admite el ProactorEventLoop que Windows usa por defecto.
_ejecutar = partial(asyncio.run, loop_factory=asyncio.SelectorEventLoop)


class _Rastro:
    """Anota lo que crea cada prueba para borrarlo al terminar."""

    def __init__(self, conexion: psycopg.Connection) -> None:
        self._conexion = conexion
        self.fuentes: list[UUID] = []
        self.lotes: list[UUID] = []

    def limpiar(self) -> None:
        """Borra fichas (con sus alias y sincronizaciones) y lotes creados."""
        if self.fuentes:
            self._conexion.execute(
                "DELETE FROM identidades WHERE fuente_id = ANY(%s)", (self.fuentes,)
            )
            self._conexion.execute(
                "DELETE FROM personajes WHERE fuente_id = ANY(%s)", (self.fuentes,)
            )
        if self.lotes:
            self._conexion.execute("DELETE FROM lotes WHERE id = ANY(%s)", (self.lotes,))
        self._conexion.commit()


@pytest.fixture
def rastro(conexion: psycopg.Connection) -> Iterator[_Rastro]:
    """Deja la base de pruebas como estaba al terminar cada prueba."""
    anotador = _Rastro(conexion)
    yield anotador
    anotador.limpiar()


@pytest.fixture
def repositorio(configuracion_pruebas: Configuracion) -> RepositorioImportacionPostgreSQL:
    return RepositorioImportacionPostgreSQL(configuracion_pruebas)


def _personaje(**campos: Any) -> PersonajeImportado:
    """Ficha importada mínima con valores del origen."""
    datos: dict[str, Any] = {
        "fuente_id": uuid4(),
        "id": uuid4(),
        "nombre": "Harry Potter",
        "slug": f"personaje-{uuid4().hex[:12]}",
        "casa": "Gryffindor",
        "rol": "Student",
        "nacimiento_provisional": "31 July 1980",
        "nacionalidad_provisional": "English",
        "alias": ("The Boy Who Lived",),
        "especie": "Human",
        "genero": "Male",
        "imagen_url": "https://potterdb.example/harry.png",
        "huella": "a" * 64,
    }
    datos.update(campos)
    return PersonajeImportado(**datos)


def _pagina(registros: int) -> PaginaDescargada:
    """Página descargada mínima, con huella válida para la restricción."""
    return PaginaDescargada(
        numero=1,
        url="https://api.potterdb.com/v1/characters?page[number]=1",
        registros=registros,
        huella="b" * 64,
        contenido={"data": []},
    )


def _confirmar(
    repositorio: RepositorioImportacionPostgreSQL,
    personajes: list[PersonajeImportado],
    rastro: _Rastro | None = None,
) -> Lote:
    """Crea el lote y lo confirma con los personajes indicados."""
    lote = Lote(id=uuid4(), origen="potterdb")
    lote = _ejecutar(repositorio.crear_lote(lote))
    if rastro is not None:
        rastro.lotes.append(lote.id)
        rastro.fuentes.extend(personaje.fuente_id for personaje in personajes)
    confirmado = replace(
        lote,
        estado="completado",
        recuento=RecuentoLote(
            paginas=1,
            registros=len(personajes),
            aceptados=len(personajes),
            rechazados=0,
        ),
        huella_paginas="c" * 64,
        huella_csv="d" * 64,
        huella_xml="e" * 64,
        huella_binario="f" * 64,
        ruta_binario=f"importaciones/{lote.id}/lote.anubin",
        confirmado_en=datetime.now(UTC),
    )
    _ejecutar(repositorio.confirmar_lote(confirmado, [_pagina(len(personajes))], personajes))
    return confirmado


def test_confirmar_lote_escribe_ficha_alias_paginas_y_sincronizacion(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    personaje = _personaje()

    lote = _confirmar(repositorio, [personaje], rastro)

    fila = conexion.execute(
        """
        SELECT p.id, p.nombre, c.nombre, p.rol, p.fechanac_provisional,
               p.nacionalidad_provisional, p.version, p.slug
          FROM personajes p LEFT JOIN casas c ON c.id = p.casa_id
         WHERE p.fuente_id = %s
        """,
        (personaje.fuente_id,),
    ).fetchone()
    assert fila is not None
    assert fila[0] == personaje.id
    assert fila[1] == "Harry Potter"
    assert fila[2] == "Gryffindor"
    assert fila[3] == "Student"
    assert fila[4] == "31 July 1980"
    assert fila[5] == "English"
    assert fila[6] == 1
    assert fila[7] == personaje.slug

    alias = conexion.execute(
        "SELECT alias FROM alias_personajes WHERE personaje_id = %s", (personaje.id,)
    ).fetchall()
    assert [fila_alias[0] for fila_alias in alias] == ["The Boy Who Lived"]

    sincronizacion = conexion.execute(
        "SELECT lote_id, huella FROM sincronizaciones_fichas WHERE fuente_id = %s",
        (personaje.fuente_id,),
    ).fetchone()
    assert sincronizacion == (lote.id, "a" * 64)

    cabecera = conexion.execute(
        "SELECT estado, insertados, actualizados, errores FROM sincronizaciones "
        "WHERE secuencia = %s",
        (lote.secuencia,),
    ).fetchone()
    assert cabecera == ("completado", 1, 0, 0)

    control = conexion.execute(
        "SELECT campo, modificado_localmente, secuencia_externa FROM control_campos "
        "WHERE personaje_id = %s ORDER BY campo",
        (personaje.id,),
    ).fetchall()
    assert ("nombre", False, lote.secuencia) in control

    identidad = conexion.execute(
        "SELECT baja_en FROM identidades WHERE fuente_id = %s", (personaje.fuente_id,)
    ).fetchone()
    assert identidad == (None,)

    paginas = conexion.execute(
        "SELECT numero, registros FROM lote_paginas WHERE lote_id = %s", (lote.id,)
    ).fetchall()
    assert paginas == [(1, 1)]

    estado = conexion.execute(
        "SELECT estado, aceptados, rechazados, ruta_binario FROM lotes WHERE id = %s", (lote.id,)
    ).fetchone()
    assert estado == ("completado", 1, 0, lote.ruta_binario)


def test_reimportar_conserva_el_uuid_y_no_duplica(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    primero = _personaje()
    _confirmar(repositorio, [primero], rastro)

    segundo = _personaje(
        fuente_id=primero.fuente_id,
        id=uuid4(),
        nombre="Harry James Potter",
        slug=f"otro-{uuid4().hex[:12]}",
    )
    _confirmar(repositorio, [segundo], rastro)

    filas = conexion.execute(
        "SELECT id, nombre, slug, version FROM personajes WHERE fuente_id = %s",
        (primero.fuente_id,),
    ).fetchall()
    assert len(filas) == 1
    assert filas[0][0] == primero.id
    assert filas[0][1] == "Harry James Potter"
    assert filas[0][2] == primero.slug
    assert filas[0][3] == 2


def test_reimportar_conserva_la_ficha_si_el_origen_cambia_de_id(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    original = _personaje(slug=f"harry-{uuid4().hex[:10]}")
    _confirmar(repositorio, [original], rastro)
    nuevo_id = uuid4()
    reimportado = _personaje(
        fuente_id=nuevo_id,
        id=uuid4(),
        nombre="Harry Potter",
        slug=original.slug,
        rol="Profesor",
    )

    _confirmar(repositorio, [reimportado], rastro)

    filas = conexion.execute(
        "SELECT id, fuente_id, slug, rol, version FROM personajes WHERE slug = %s",
        (original.slug,),
    ).fetchall()
    assert len(filas) == 1
    assert filas[0][0] == original.id
    assert filas[0][1] == nuevo_id
    assert filas[0][2] == original.slug
    assert filas[0][3] == "Profesor"
    assert filas[0][4] == 3
    assert conexion.execute(
        "SELECT personaje_id FROM sincronizaciones_fichas WHERE fuente_id = %s", (nuevo_id,)
    ).fetchall() == [(original.id,)]
    assert (
        conexion.execute(
            "SELECT count(*) FROM identidades WHERE fuente_id = %s", (original.fuente_id,)
        ).fetchone()[0]
        == 0
    )
    assert conexion.execute(
        "SELECT personaje_id FROM identidades WHERE fuente_id = %s", (nuevo_id,)
    ).fetchone() == (original.id,)


def test_mapa_identificadores_encuentra_por_slug_tras_cambiar_el_id(
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    original = _personaje()
    _confirmar(repositorio, [original], rastro)
    nuevo_id = uuid4()
    reimportado = _personaje(
        fuente_id=nuevo_id, id=uuid4(), slug=original.slug, nombre=original.nombre
    )

    identificadores = _ejecutar(repositorio.mapa_identificadores([reimportado]))

    assert identificadores == {nuevo_id: original.id}


def test_reimportar_conserva_la_ficha_si_cambia_el_slug(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    original = _personaje(
        nombre="Cedrella Weasley (née Black)",
        nacimiento_provisional="Between 1915 and 1919",
    )
    _confirmar(repositorio, [original], rastro)
    nuevo_id = uuid4()
    reimportado = _personaje(
        fuente_id=nuevo_id,
        id=uuid4(),
        nombre=original.nombre,
        slug=f"cedrella-{uuid4().hex[:8]}",
        nacimiento_provisional=original.nacimiento_provisional,
        imagen_url="https://potterdb.example/otra-imagen.png",
    )

    _confirmar(repositorio, [reimportado], rastro)

    filas = conexion.execute(
        "SELECT id, fuente_id, slug FROM personajes WHERE nombre = %s",
        (original.nombre,),
    ).fetchall()
    assert len(filas) == 1
    assert filas[0] == (original.id, nuevo_id, original.slug)


def test_el_upsert_conserva_los_cambios_locales(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    personaje = _personaje()
    _confirmar(repositorio, [personaje], rastro)
    sufijo = uuid4().hex[:6]

    conexion.execute(
        """
        UPDATE personajes
           SET descripcion = 'Descripción escrita a mano',
               rol = 'Profesor',
               casa_id = (SELECT id FROM casas WHERE nombre = 'Slytherin'),
               ubicacion_muggle = ROW(
                   51.507351, -0.127758, 'Londres', now(), 'local'
               )::tipo_ubicacion,
               fechanac_confirmada = DATE '1980-07-31'
         WHERE fuente_id = %s
        """,
        (personaje.fuente_id,),
    )
    conexion.execute(
        "INSERT INTO nacionalidades_confirmadas (personaje_id, nacionalidad) VALUES (%s, %s)",
        (personaje.id, "británica"),
    )
    conexion.execute(
        "INSERT INTO alias_personajes (personaje_id, alias) VALUES (%s, %s)",
        (personaje.id, f"Mote local {sufijo}"),
    )
    conexion.execute(
        """
        INSERT INTO control_campos (
            personaje_id, campo, modificado_localmente, modificado_en, version, estado_valor
        )         VALUES
            (%s, 'rol', true, now(), 1, 'presente'),
            (%s, 'casa', true, now(), 1, 'presente'),
            (%s, 'descripcion', true, now(), 1, 'presente'),
            (%s, 'ubicacion_muggle', true, now(), 1, 'presente')
        ON CONFLICT (personaje_id, campo) DO UPDATE SET
            modificado_localmente = true,
            modificado_en = now(),
            estado_valor = 'presente'
        """,
        (personaje.id, personaje.id, personaje.id, personaje.id),
    )
    conexion.commit()

    reimportado = _personaje(
        fuente_id=personaje.fuente_id,
        id=uuid4(),
        casa="Gryffindor",
        rol="Student",
        nacimiento_provisional="c. 1980",
        nacionalidad_provisional="English",
        alias=("The Boy Who Lived", f"Otro alias {sufijo}"),
        especie=None,
        genero=None,
        imagen_url=None,
        huella="9" * 64,
    )
    _confirmar(repositorio, [reimportado], rastro)

    fila = conexion.execute(
        """
        SELECT p.descripcion, p.rol, c.nombre, p.fechanac_confirmada,
               p.fechanac_provisional, p.nacionalidad_provisional,
               (p.ubicacion_muggle).nombre_lugar
          FROM personajes p LEFT JOIN casas c ON c.id = p.casa_id
         WHERE p.fuente_id = %s
        """,
        (personaje.fuente_id,),
    ).fetchone()
    assert fila == (
        "Descripción escrita a mano",
        "Profesor",
        "Slytherin",
        date(1980, 7, 31),
        None,
        None,
        "Londres",
    )

    alias = conexion.execute(
        "SELECT alias FROM alias_personajes WHERE personaje_id = %s ORDER BY alias",
        (personaje.id,),
    ).fetchall()
    assert {fila_alias[0] for fila_alias in alias} == {
        "The Boy Who Lived",
        f"Otro alias {sufijo}",
        f"Mote local {sufijo}",
    }


def test_marcar_fallido_no_escribe_ninguna_ficha(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    lote = Lote(id=uuid4(), origen="potterdb")
    lote = _ejecutar(repositorio.crear_lote(lote))
    rastro.lotes.append(lote.id)

    _ejecutar(repositorio.marcar_fallido(lote.id, "APIExternaException: sin red"))

    estado = conexion.execute(
        "SELECT estado, detalle, confirmado_en FROM lotes WHERE id = %s", (lote.id,)
    ).fetchone()
    assert estado == ("fallido", "APIExternaException: sin red", None)
    for tabla in ("sincronizaciones_fichas", "lote_paginas"):
        total = conexion.execute(
            f"SELECT count(*) FROM {tabla} WHERE lote_id = %s", (lote.id,)
        ).fetchone()[0]
        assert total == 0
    sincronizacion = conexion.execute(
        "SELECT estado, errores FROM sincronizaciones WHERE secuencia = %s",
        (lote.secuencia,),
    ).fetchone()
    assert sincronizacion == ("fallido", 1)


def test_un_lote_confirmado_no_se_puede_confirmar_dos_veces(
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    personaje = _personaje()
    lote = _confirmar(repositorio, [personaje], rastro)

    with pytest.raises(PersistenciaException):
        _ejecutar(repositorio.confirmar_lote(lote, [_pagina(1)], [personaje]))


def test_mapa_de_identificadores_y_slugs_ocupados(
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    personaje = _personaje()
    _confirmar(repositorio, [personaje], rastro)

    identificadores = _ejecutar(repositorio.mapa_identificadores([personaje]))
    slugs = _ejecutar(repositorio.slugs_ocupados())

    assert identificadores == {personaje.fuente_id: personaje.id}
    assert slugs[personaje.slug] == personaje.fuente_id


def test_obtener_lote_devuelve_recuentos_y_huellas(
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    lote = _confirmar(repositorio, [_personaje()], rastro)

    recuperado = _ejecutar(repositorio.obtener_lote(lote.id))

    assert recuperado is not None
    assert recuperado.id == lote.id
    assert recuperado.estado == "completado"
    assert recuperado.recuento == lote.recuento
    assert recuperado.huella_binario == lote.huella_binario
    assert recuperado.iniciado_en is not None


def test_resuelve_la_casa_por_nombre_y_falla_si_no_existe(
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    inexistente = _personaje(casa="Durmstrang", fuente_id=UUID(int=0))

    with pytest.raises(DatosInvalidosException) as error:
        _confirmar(repositorio, [inexistente], rastro)

    assert "Durmstrang" in error.value.mensaje


def test_la_marca_local_protege_el_campo_al_reimportar(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    configuracion_pruebas: Configuracion,
    rastro: _Rastro,
) -> None:
    personaje = _personaje(rol="Estudiante")
    _confirmar(repositorio, [personaje], rastro)
    personajes = RepositorioPersonajesPostgreSQL(configuracion_pruebas)
    _ejecutar(personajes.registrar_cambios_locales(personaje.id, {"rol"}))

    reimportado = _personaje(fuente_id=personaje.fuente_id, id=personaje.id, rol="Profesor")
    _confirmar(repositorio, [reimportado], rastro)

    rol = conexion.execute(
        "SELECT rol FROM personajes WHERE fuente_id = %s", (personaje.fuente_id,)
    ).fetchone()[0]
    assert rol == "Estudiante"


def test_una_baja_persistente_no_se_resucita_al_reimportar(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    configuracion_pruebas: Configuracion,
    rastro: _Rastro,
) -> None:
    personaje = _personaje()
    _confirmar(repositorio, [personaje], rastro)
    personajes = RepositorioPersonajesPostgreSQL(configuracion_pruebas)

    assert _ejecutar(personajes.eliminar(personaje.id)) is True
    _confirmar(repositorio, [personaje], rastro)

    filas = conexion.execute(
        "SELECT count(*) FROM personajes WHERE fuente_id = %s", (personaje.fuente_id,)
    ).fetchone()[0]
    assert filas == 0
    baja = conexion.execute(
        "SELECT baja_en FROM identidades WHERE fuente_id = %s", (personaje.fuente_id,)
    ).fetchone()[0]
    assert baja is not None


def test_no_inventa_ubicacion_si_el_origen_no_la_trae(
    conexion: psycopg.Connection,
    repositorio: RepositorioImportacionPostgreSQL,
    rastro: _Rastro,
) -> None:
    personaje = _personaje()

    _confirmar(repositorio, [personaje], rastro)

    ubicacion = conexion.execute(
        "SELECT ubicacion_muggle FROM personajes WHERE fuente_id = %s", (personaje.fuente_id,)
    ).fetchone()[0]
    assert ubicacion is None
