"""Pruebas de la recuperación de un lote y de la conciliación de almacenes (R3-25).

El lote se genera con el flujo real de importación sobre un cliente y unos
almacenes dobles; después se devuelve a `en_curso` para simular un proceso que
murió antes de confirmar. La recuperación solo puede usar los artefactos.
"""

from __future__ import annotations

import asyncio
from dataclasses import replace
from functools import partial
from pathlib import Path
from uuid import UUID

import pytest
from app.core.config import Configuracion
from app.importacion.recuperacion import (
    LoteNoRecuperableError,
    ServicioRecuperacion,
)
from app.services.importacion import ServicioImportacion
from tests.fixtures.importacion import (
    AlmacenXMLFalso,
    ClienteOrigenFalso,
    RepositorioImportacionMemoria,
    pagina,
    registro,
)

_ejecutar = partial(asyncio.run, loop_factory=asyncio.SelectorEventLoop)


def _lote_en_curso(
    tmp_path: Path,
) -> tuple[Configuracion, RepositorioImportacionMemoria, AlmacenXMLFalso, UUID]:
    """Genera un lote completo y lo deja en `en_curso`, como tras un corte."""
    configuracion = Configuracion(
        entorno="pruebas",
        nivel_log="WARNING",
        directorio_almacenamiento=tmp_path,
        clave_hmac="clave-de-pruebas",
        _env_file=None,
    )
    repositorio = RepositorioImportacionMemoria()
    almacen = AlmacenXMLFalso()
    servicio = ServicioImportacion(
        configuracion,
        ClienteOrigenFalso(
            [
                pagina(
                    1,
                    [
                        registro(nombre="Harry Potter", casa="Gryffindor"),
                        registro(nombre="Ron Weasley", casa="Gryffindor"),
                    ],
                )
            ]
        ),
        repositorio,
        almacen,
    )
    resultado = _ejecutar(servicio.importar())
    lote_id = resultado.lote.id
    repositorio.confirmaciones.clear()
    repositorio.lotes[lote_id] = replace(
        repositorio.lotes[lote_id], estado="en_curso", confirmado_en=None, detalle=None
    )
    return configuracion, repositorio, almacen, lote_id


def _binario(tmp_path: Path, lote_id: UUID) -> Path:
    """Ruta del binario firmado del lote."""
    return tmp_path / "importaciones" / str(lote_id) / "lote.anubin"


def test_reanuda_un_lote_en_curso_sin_perder_ni_duplicar_fichas(tmp_path: Path) -> None:
    configuracion, repositorio, almacen, lote_id = _lote_en_curso(tmp_path)
    servicio = ServicioRecuperacion(configuracion, repositorio, almacen)

    informe = _ejecutar(servicio.reanudar(lote_id))

    assert informe.reanudado is True
    assert informe.lote.estado == "completado"
    assert informe.lote.confirmado_en is not None
    assert informe.lote.recuento.aceptados == 2
    assert informe.lote.recuento.paginas == 1
    assert len(informe.personajes) == 2
    assert len({personaje.fuente_id for personaje in informe.personajes}) == 2
    assert lote_id in almacen.documentos
    assert len(repositorio.confirmaciones) == 1


def test_reanudar_dos_veces_es_idempotente(tmp_path: Path) -> None:
    configuracion, repositorio, almacen, lote_id = _lote_en_curso(tmp_path)
    servicio = ServicioRecuperacion(configuracion, repositorio, almacen)

    primera = _ejecutar(servicio.reanudar(lote_id))
    segunda = _ejecutar(servicio.reanudar(lote_id))

    assert primera.reanudado is True
    assert segunda.reanudado is False
    assert segunda.lote.estado == "completado"
    assert [personaje.fuente_id for personaje in segunda.personajes] == [
        personaje.fuente_id for personaje in primera.personajes
    ]


def test_rechaza_un_binario_manipulado_antes_de_deserializar(tmp_path: Path) -> None:
    configuracion, repositorio, almacen, lote_id = _lote_en_curso(tmp_path)
    ruta = _binario(tmp_path, lote_id)
    alterado = bytearray(ruta.read_bytes())
    alterado[-1] ^= 0xFF
    ruta.write_bytes(bytes(alterado))
    servicio = ServicioRecuperacion(configuracion, repositorio, almacen)

    with pytest.raises(LoteNoRecuperableError) as error:
        _ejecutar(servicio.reanudar(lote_id))

    assert "se alteró" in error.value.mensaje
    assert repositorio.confirmaciones == []
    assert repositorio.lotes[lote_id].estado == "en_curso"


def test_rechaza_un_lote_sin_sus_artefactos(tmp_path: Path) -> None:
    configuracion, repositorio, almacen, lote_id = _lote_en_curso(tmp_path)
    (tmp_path / "importaciones" / str(lote_id) / "lote.xml").unlink()
    servicio = ServicioRecuperacion(configuracion, repositorio, almacen)

    with pytest.raises(LoteNoRecuperableError) as error:
        _ejecutar(servicio.reanudar(lote_id))

    assert "lote.xml" in error.value.mensaje
    assert repositorio.confirmaciones == []


def test_rechaza_un_lote_inexistente(tmp_path: Path) -> None:
    configuracion, repositorio, almacen, _ = _lote_en_curso(tmp_path)
    servicio = ServicioRecuperacion(configuracion, repositorio, almacen)

    with pytest.raises(LoteNoRecuperableError) as error:
        _ejecutar(servicio.reanudar(UUID("00000000-0000-4000-8000-000000000000")))

    assert "No existe el lote" in error.value.mensaje


def test_no_reanuda_un_lote_marcado_como_fallido(tmp_path: Path) -> None:
    configuracion, repositorio, almacen, lote_id = _lote_en_curso(tmp_path)
    repositorio.lotes[lote_id] = replace(
        repositorio.lotes[lote_id], estado="fallido", detalle="corte simulado"
    )
    servicio = ServicioRecuperacion(configuracion, repositorio, almacen)

    with pytest.raises(LoteNoRecuperableError) as error:
        _ejecutar(servicio.reanudar(lote_id))

    assert "fallido" in error.value.mensaje


def test_concilia_las_fichas_por_uuid_entre_csv_postgresql_y_basex(tmp_path: Path) -> None:
    configuracion, repositorio, almacen, lote_id = _lote_en_curso(tmp_path)
    servicio = ServicioRecuperacion(configuracion, repositorio, almacen)

    antes = _ejecutar(servicio.reconciliar(lote_id))

    assert antes.fichas == 2
    assert len(antes.faltan_en_postgresql) == 2
    assert antes.sobran_en_postgresql == ()
    assert antes.xml_en_basex is True
    assert antes.conciliado is False

    _ejecutar(servicio.reanudar(lote_id))
    despues = _ejecutar(servicio.reconciliar(lote_id))

    assert despues.faltan_en_postgresql == ()
    assert despues.sobran_en_postgresql == ()
    assert despues.conciliado is True
