"""Recuperación de un lote real sobre PostgreSQL y BaseX (R3-25).

Crea un lote con el flujo de importación sobre los almacenes reales de la sesión,
borra sus fichas y lo devuelve a `en_curso`, como si el proceso hubiera muerto
antes de confirmar. Después lo reanuda solo con los artefactos del disco.
"""

from __future__ import annotations

import asyncio
from functools import partial
from pathlib import Path
from uuid import UUID

import psycopg
import pytest
from app.core.config import Configuracion
from app.db.basex import AdaptadorBaseX
from app.importacion.recuperacion import ServicioRecuperacion
from app.repositories.importacion import AlmacenXMLLoteBaseX, RepositorioImportacionPostgreSQL
from app.services.importacion import ServicioImportacion
from pydantic import SecretStr
from tests.fixtures.importacion import ClienteOrigenFalso, pagina, registro

pytestmark = pytest.mark.integracion

_ejecutar = partial(asyncio.run, loop_factory=asyncio.SelectorEventLoop)


def _lote_sin_confirmar(
    tmp_path: Path,
    configuracion_pruebas: Configuracion,
    configuracion_basex: Configuracion,
) -> tuple[Configuracion, UUID, list[UUID]]:
    """Importa un lote real y lo deja como si la transacción no hubiera llegado."""
    configuracion = configuracion_pruebas.model_copy(
        update={
            "directorio_almacenamiento": tmp_path,
            "clave_hmac": SecretStr("clave-de-pruebas"),
            "basex_url": configuracion_basex.basex_url,
            "basex_bd": configuracion_basex.basex_bd,
        }
    )
    fuentes = [UUID(int=indice) for indice in (11, 12)]
    servicio = ServicioImportacion(
        configuracion,
        ClienteOrigenFalso(
            [
                pagina(
                    1,
                    [
                        registro(identificador=fuentes[0], nombre="Prueba Recupera Uno"),
                        registro(identificador=fuentes[1], nombre="Prueba Recupera Dos"),
                    ],
                )
            ]
        ),
        RepositorioImportacionPostgreSQL(configuracion),
        AlmacenXMLLoteBaseX(AdaptadorBaseX(configuracion)),
    )
    resultado = _ejecutar(servicio.importar())

    with psycopg.connect(**configuracion.parametros_postgres, autocommit=True) as conexion:
        conexion.execute("DELETE FROM personajes WHERE fuente_id = ANY(%s)", (fuentes,))
        conexion.execute(
            "UPDATE lotes SET estado = 'en_curso', confirmado_en = NULL WHERE id = %s",
            (resultado.lote.id,),
        )
    return configuracion, resultado.lote.id, fuentes


def _fichas(configuracion: Configuracion, fuentes: list[UUID]) -> int:
    """Cuenta las fichas de esos `fuente_id` en PostgreSQL."""
    with psycopg.connect(**configuracion.parametros_postgres) as conexion:
        fila = conexion.execute(
            "SELECT count(*) FROM personajes WHERE fuente_id = ANY(%s)", (fuentes,)
        ).fetchone()
    return int(fila[0]) if fila is not None else 0


def test_reanuda_un_lote_real_sin_perder_ni_duplicar_fichas(
    tmp_path: Path,
    configuracion_pruebas: Configuracion,
    configuracion_basex: Configuracion,
) -> None:
    configuracion, lote_id, fuentes = _lote_sin_confirmar(
        tmp_path, configuracion_pruebas, configuracion_basex
    )
    servicio = ServicioRecuperacion(
        configuracion,
        RepositorioImportacionPostgreSQL(configuracion),
        AlmacenXMLLoteBaseX(AdaptadorBaseX(configuracion)),
    )

    try:
        assert _fichas(configuracion, fuentes) == 0

        informe = _ejecutar(servicio.reanudar(lote_id))

        assert informe.reanudado is True
        assert informe.lote.estado == "completado"
        assert _fichas(configuracion, fuentes) == 2

        _ejecutar(servicio.reanudar(lote_id))
        assert _fichas(configuracion, fuentes) == 2

        conciliacion = _ejecutar(servicio.reconciliar(lote_id))

        assert conciliacion.fichas == 2
        assert conciliacion.faltan_en_postgresql == ()
        assert conciliacion.sobran_en_postgresql == ()
        assert conciliacion.xml_en_basex is True
        assert conciliacion.conciliado is True
    finally:
        with psycopg.connect(**configuracion.parametros_postgres, autocommit=True) as conexion:
            conexion.execute("DELETE FROM identidades WHERE fuente_id = ANY(%s)", (fuentes,))
            conexion.execute("DELETE FROM personajes WHERE fuente_id = ANY(%s)", (fuentes,))
            conexion.execute("DELETE FROM lotes WHERE id = %s", (lote_id,))
