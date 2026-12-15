"""Pruebas reales del esquema PostgreSQL de R3-04.

Cubren los criterios de aceptación del issue: ficha sin casa, rechazo de una FK
inválida, inserción/lectura/actualización/filtrado del compuesto GPS, borrado de
los valores provisionales al confirmar y persistencia de las migraciones.
"""

from __future__ import annotations

from datetime import date
from decimal import Decimal
from uuid import UUID, uuid4

import psycopg
import pytest
from app.core.config import Configuracion
from app.db.migrador import aplicar_migraciones
from app.db.tipos import Ubicacion

pytestmark = pytest.mark.integracion


def _crear_personaje(conexion: psycopg.Connection, **campos: object) -> UUID:
    """Inserta un personaje mínimo y devuelve su identificador interno."""
    identificador = uuid4()
    datos: dict[str, object] = {
        "id": identificador,
        "slug": f"personaje-{identificador.hex[:12]}",
        "nombre": "Personaje de prueba",
    }
    datos.update(campos)
    columnas = ", ".join(datos)
    marcadores = ", ".join(["%s"] * len(datos))
    conexion.execute(
        f"INSERT INTO personajes ({columnas}) VALUES ({marcadores})", list(datos.values())
    )
    return identificador


def test_migraciones_iniciales_crean_las_cuatro_casas(conexion: psycopg.Connection) -> None:
    filas = conexion.execute("SELECT nombre FROM casas ORDER BY nombre").fetchall()

    assert [fila[0] for fila in filas] == [
        "Gryffindor",
        "Hufflepuff",
        "Ravenclaw",
        "Slytherin",
    ]


def test_migraciones_son_idempotentes(configuracion_pruebas: Configuracion) -> None:
    assert aplicar_migraciones(configuracion_pruebas) == []


def test_admite_personaje_sin_casa(conexion: psycopg.Connection) -> None:
    identificador = _crear_personaje(conexion)

    casa = conexion.execute("SELECT casa_id FROM personajes WHERE id = %s", (identificador,))

    assert casa.fetchone() == (None,)


def test_rechaza_clave_foranea_de_casa_inexistente(conexion: psycopg.Connection) -> None:
    with pytest.raises(psycopg.errors.ForeignKeyViolation), conexion.transaction():
        _crear_personaje(conexion, casa_id=uuid4())


def test_fuente_id_es_unica(conexion: psycopg.Connection) -> None:
    fuente = uuid4()
    _crear_personaje(conexion, fuente_id=fuente)

    with pytest.raises(psycopg.errors.UniqueViolation), conexion.transaction():
        _crear_personaje(conexion, fuente_id=fuente)


def test_gps_insertar_leer_actualizar_filtrar_y_eliminar(conexion: psycopg.Connection) -> None:
    madrid = Ubicacion(Decimal("40.416775"), Decimal("-3.703790"), "Madrid")
    londres = Ubicacion(Decimal("51.507351"), Decimal("-0.127758"), "Londres")
    identificador = _crear_personaje(conexion, nombre="Madrid", ubicacion_muggle=madrid)
    identificador_londres = _crear_personaje(conexion, nombre="Londres", ubicacion_muggle=londres)
    _crear_personaje(conexion, nombre="Sin ubicación")

    subcampos = conexion.execute(
        """
        SELECT (ubicacion_muggle).latitud, (ubicacion_muggle).longitud,
               (ubicacion_muggle).nombre_lugar
          FROM personajes WHERE id = %s
        """,
        (identificador,),
    ).fetchone()
    assert subcampos == (Decimal("40.416775"), Decimal("-3.703790"), "Madrid")

    compuesta = conexion.execute(
        "SELECT ubicacion_muggle FROM personajes WHERE id = %s", (identificador,)
    ).fetchone()[0]
    assert compuesta == madrid

    conexion.execute(
        "UPDATE personajes SET ubicacion_muggle = %s WHERE id = %s",
        (Ubicacion(Decimal("41.387397"), Decimal("2.168568"), "Barcelona"), identificador),
    )
    actualizada = conexion.execute(
        "SELECT (ubicacion_muggle).nombre_lugar FROM personajes WHERE id = %s", (identificador,)
    ).fetchone()[0]
    assert actualizada == "Barcelona"

    cercanos = conexion.execute(
        """
        SELECT nombre FROM personajes
         WHERE (ubicacion_muggle).latitud BETWEEN %s AND %s
           AND (ubicacion_muggle).longitud BETWEEN %s AND %s
         ORDER BY nombre
        """,
        (Decimal("35"), Decimal("45"), Decimal("-5"), Decimal("5")),
    ).fetchall()
    assert [fila[0] for fila in cercanos] == ["Madrid"]

    conexion.execute(
        "UPDATE personajes SET ubicacion_muggle = NULL WHERE id = %s", (identificador_londres,)
    )
    eliminada = conexion.execute(
        "SELECT ubicacion_muggle FROM personajes WHERE id = %s", (identificador_londres,)
    ).fetchone()[0]
    assert eliminada is None


@pytest.mark.parametrize(
    "ubicacion",
    [
        Ubicacion(Decimal("40"), None, "Madrid"),
        Ubicacion(Decimal("40"), Decimal("-3"), "   "),
        Ubicacion(Decimal("91"), Decimal("0"), "Fuera de rango"),
        Ubicacion(Decimal("0"), Decimal("-181"), "Fuera de rango"),
    ],
)
def test_rechaza_ubicaciones_incompletas_o_invalidas(
    conexion: psycopg.Connection, ubicacion: Ubicacion
) -> None:
    with pytest.raises(psycopg.errors.CheckViolation), conexion.transaction():
        _crear_personaje(conexion, ubicacion_muggle=ubicacion)


def test_distingue_compuesto_nulo_de_compuesto_parcial(conexion: psycopg.Connection) -> None:
    todo_nulo, parcial = conexion.execute(
        """
        SELECT ROW(NULL, NULL, NULL, NULL, NULL)::tipo_ubicacion IS NULL,
               ROW(NULL, 1, 'Sitio', NULL, 'local')::tipo_ubicacion IS NULL
        """
    ).fetchone()

    assert todo_nulo is True
    assert parcial is False


def test_confirmar_fecha_elimina_la_provisional(conexion: psycopg.Connection) -> None:
    identificador = _crear_personaje(conexion, fechanac_provisional="c. 1980")

    conexion.execute(
        "UPDATE personajes SET fechanac_confirmada = %s WHERE id = %s",
        (date(1980, 7, 31), identificador),
    )

    provisional, confirmada = conexion.execute(
        "SELECT fechanac_provisional, fechanac_confirmada FROM personajes WHERE id = %s",
        (identificador,),
    ).fetchone()
    assert provisional is None
    assert confirmada == date(1980, 7, 31)


def test_confirmar_fecha_al_insertar_elimina_la_provisional(
    conexion: psycopg.Connection,
) -> None:
    identificador = _crear_personaje(
        conexion, fechanac_provisional="1980", fechanac_confirmada=date(1980, 7, 31)
    )

    provisional = conexion.execute(
        "SELECT fechanac_provisional FROM personajes WHERE id = %s", (identificador,)
    ).fetchone()[0]

    assert provisional is None


def test_nacionalidades_multiples_y_borrado_de_la_provisional(
    conexion: psycopg.Connection,
) -> None:
    identificador = _crear_personaje(conexion, nacionalidad_provisional="británica")

    conexion.execute(
        "INSERT INTO nacionalidades_confirmadas (personaje_id, nacionalidad) VALUES (%s, %s)",
        (identificador, "británica"),
    )
    provisional = conexion.execute(
        "SELECT nacionalidad_provisional FROM personajes WHERE id = %s", (identificador,)
    ).fetchone()[0]
    assert provisional is None

    conexion.execute(
        "INSERT INTO nacionalidades_confirmadas (personaje_id, nacionalidad) VALUES (%s, %s)",
        (identificador, "irlandesa"),
    )
    confirmadas = conexion.execute(
        """
        SELECT nacionalidad FROM nacionalidades_confirmadas
         WHERE personaje_id = %s ORDER BY nacionalidad
        """,
        (identificador,),
    ).fetchall()
    assert [fila[0] for fila in confirmadas] == ["británica", "irlandesa"]


def test_rechaza_nacionalidad_duplicada_sin_distinguir_mayusculas(
    conexion: psycopg.Connection,
) -> None:
    identificador = _crear_personaje(conexion)
    conexion.execute(
        "INSERT INTO nacionalidades_confirmadas (personaje_id, nacionalidad) VALUES (%s, %s)",
        (identificador, "británica"),
    )

    with pytest.raises(psycopg.errors.UniqueViolation), conexion.transaction():
        conexion.execute(
            "INSERT INTO nacionalidades_confirmadas (personaje_id, nacionalidad) VALUES (%s, %s)",
            (identificador, "BRITÁNICA"),
        )


def test_version_y_marca_de_actualizacion_se_gestionan_solas(
    conexion: psycopg.Connection,
) -> None:
    identificador = _crear_personaje(conexion)
    inicial = conexion.execute(
        "SELECT version, actualizado_en FROM personajes WHERE id = %s", (identificador,)
    ).fetchone()

    conexion.execute(
        "UPDATE personajes SET nombre = %s WHERE id = %s", ("Otro nombre", identificador)
    )
    final = conexion.execute(
        "SELECT version, actualizado_en FROM personajes WHERE id = %s", (identificador,)
    ).fetchone()

    assert inicial[0] == 1
    assert final[0] == 2
    assert final[1] > inicial[1]
