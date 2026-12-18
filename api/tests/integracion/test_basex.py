"""Pruebas reales del adaptador BaseX y del esquema XSD (R3-05).

Cubren los criterios del issue: el adaptador escribe y consulta el complemento
por UUID, un documento que incumple el XSD se rechaza con diagnóstico, una
actualización persiste y los ejemplos del esquema se validan de verdad.
"""

from __future__ import annotations

import asyncio
from pathlib import Path
from typing import Any
from uuid import uuid4

import pytest
from app.core.config import Configuracion
from app.core.exceptions import (
    ComplementoXMLNoEncontradoException,
    ConflictoDatosException,
    DatosInvalidosException,
    DocumentoXMLInvalidoException,
    ServicioNoDisponibleException,
)
from app.db.basex import AdaptadorBaseX
from app.xml.complemento import CambiosComplemento
from app.xml.esquema import DIRECTORIO_XSD

pytestmark = pytest.mark.integracion

DIRECTORIO_EJEMPLOS = DIRECTORIO_XSD / "ejemplos"
EJEMPLOS_VALIDOS = sorted((DIRECTORIO_EJEMPLOS / "validos").glob("*.xml"))
EJEMPLOS_INVALIDOS = sorted((DIRECTORIO_EJEMPLOS / "invalidos").glob("*.xml"))


def ejecutar(coroutine: Any) -> Any:
    """Ejecuta una corrutina en un bucle nuevo; el proyecto no usa pytest-asyncio."""
    return asyncio.run(coroutine)


def _leer(ruta: Path) -> str:
    return ruta.read_text(encoding="utf-8")


def test_escribe_y_consulta_el_complemento_por_uuid(adaptador_basex: AdaptadorBaseX) -> None:
    identificador = uuid4()

    async def escenario() -> None:
        creado = await adaptador_basex.crear(
            identificador,
            patronus="Ciervo",
            varitas=("Acebo y pluma de fénix",),
            historia="Historia ampliada de prueba.",
        )
        assert creado.revision == 1
        assert await adaptador_basex.existe(identificador)
        assert await adaptador_basex.obtener(identificador) == creado

    ejecutar(escenario())


def test_rechaza_crear_dos_veces_el_mismo_complemento(
    adaptador_basex: AdaptadorBaseX,
) -> None:
    identificador = uuid4()

    async def escenario() -> None:
        await adaptador_basex.crear(
            identificador, patronus="Ciervo", historia="Historia de prueba."
        )
        with pytest.raises(ConflictoDatosException):
            await adaptador_basex.crear(identificador, patronus="Fénix", historia="Otra historia.")

    ejecutar(escenario())


def test_actualizacion_aumenta_la_revision_y_guarda_los_cambios(
    adaptador_basex: AdaptadorBaseX,
) -> None:
    identificador = uuid4()

    async def escenario() -> None:
        await adaptador_basex.crear(
            identificador,
            patronus="Ciervo",
            varitas=("Sauce",),
            historia="Historia inicial.",
        )
        actualizado = await adaptador_basex.actualizar(
            identificador,
            CambiosComplemento(
                patronus="Fénix",
                varitas=("Acebo y pluma de fénix", "Espino y fibra de unicornio"),
                historia="Historia corregida.",
            ),
            revision_esperada=1,
        )

        assert actualizado.revision == 2
        leido = await adaptador_basex.obtener(identificador)
        assert leido.revision == 2
        assert leido.patronus == "Fénix"
        assert leido.varitas == ("Acebo y pluma de fénix", "Espino y fibra de unicornio")
        assert leido.historia == "Historia corregida."

    ejecutar(escenario())


def test_actualizacion_parcial_conserva_los_demas_campos(
    adaptador_basex: AdaptadorBaseX,
) -> None:
    identificador = uuid4()

    async def escenario() -> None:
        original = await adaptador_basex.crear(
            identificador,
            patronus="Ciervo",
            varitas=("Sauce",),
            historia="Historia que no cambia.",
        )
        await adaptador_basex.actualizar(identificador, CambiosComplemento(varitas=("Espino",)))

        leido = await adaptador_basex.obtener(identificador)
        assert leido.patronus == original.patronus
        assert leido.historia == original.historia
        assert leido.varitas == ("Espino",)
        assert leido.revision == original.revision + 1

    ejecutar(escenario())


def test_rechaza_actualizar_con_una_revision_esperada_distinta(
    adaptador_basex: AdaptadorBaseX,
) -> None:
    identificador = uuid4()

    async def escenario() -> None:
        await adaptador_basex.crear(
            identificador, patronus="Ciervo", historia="Historia de prueba."
        )
        with pytest.raises(ConflictoDatosException):
            await adaptador_basex.actualizar(
                identificador,
                CambiosComplemento(patronus="Fénix"),
                revision_esperada=7,
            )

    ejecutar(escenario())


def test_rechaza_una_actualizacion_sin_campos(adaptador_basex: AdaptadorBaseX) -> None:
    identificador = uuid4()

    async def escenario() -> None:
        await adaptador_basex.crear(
            identificador, patronus="Ciervo", historia="Historia de prueba."
        )
        with pytest.raises(DatosInvalidosException):
            await adaptador_basex.actualizar(identificador, CambiosComplemento())

    ejecutar(escenario())


def test_elimina_el_complemento_y_luego_devuelve_404(
    adaptador_basex: AdaptadorBaseX,
) -> None:
    identificador = uuid4()

    async def escenario() -> None:
        await adaptador_basex.crear(
            identificador, patronus="Ciervo", historia="Historia de prueba."
        )
        await adaptador_basex.eliminar(identificador)

        assert not await adaptador_basex.existe(identificador)
        with pytest.raises(ComplementoXMLNoEncontradoException):
            await adaptador_basex.obtener(identificador)
        with pytest.raises(ComplementoXMLNoEncontradoException):
            await adaptador_basex.eliminar(identificador)

    ejecutar(escenario())


def test_existe_devuelve_falso_si_la_base_no_existe(
    configuracion_basex: Configuracion,
) -> None:
    configuracion = configuracion_basex.model_copy(update={"basex_bd": "anuario_base_ausente"})
    adaptador = AdaptadorBaseX(configuracion)

    try:
        existe = ejecutar(adaptador.existe(uuid4()))
    except ServicioNoDisponibleException as exc:
        pytest.skip(f"BaseX no disponible (docker compose up -d basex): {exc}")

    assert existe is False


def test_rechaza_un_documento_que_incumple_el_esquema_con_diagnostico(
    adaptador_basex: AdaptadorBaseX,
) -> None:
    documento = _leer(DIRECTORIO_EJEMPLOS / "invalidos" / "sin_varitas.xml")

    with pytest.raises(DocumentoXMLInvalidoException) as error:
        ejecutar(adaptador_basex.validar_documento(documento))

    assert "cvc-complex-type" in error.value.mensaje


def test_rechaza_un_documento_mal_formado(adaptador_basex: AdaptadorBaseX) -> None:
    with pytest.raises(DocumentoXMLInvalidoException):
        ejecutar(adaptador_basex.validar_documento("<personaje"))


@pytest.mark.parametrize("ruta", EJEMPLOS_VALIDOS, ids=lambda ruta: ruta.name)
def test_los_ejemplos_validos_cumplen_el_esquema(
    adaptador_basex: AdaptadorBaseX, ruta: Path
) -> None:
    ejecutar(adaptador_basex.validar_documento(_leer(ruta)))


@pytest.mark.parametrize("ruta", EJEMPLOS_INVALIDOS, ids=lambda ruta: ruta.name)
def test_los_ejemplos_invalidos_se_rechazan(adaptador_basex: AdaptadorBaseX, ruta: Path) -> None:
    with pytest.raises(DocumentoXMLInvalidoException) as error:
        ejecutar(adaptador_basex.validar_documento(_leer(ruta)))

    assert "cvc-" in error.value.mensaje


def test_los_valores_no_se_concatenan_en_el_xquery(
    adaptador_basex: AdaptadorBaseX,
) -> None:
    identificador = uuid4()
    intento = 'Ciervo"; db:drop("anuario_pruebas"); "'

    async def escenario() -> None:
        await adaptador_basex.crear(
            identificador, patronus="Ciervo", historia="Historia de prueba."
        )
        await adaptador_basex.actualizar(identificador, CambiosComplemento(patronus=intento))

        assert await adaptador_basex.existe(identificador)
        assert (await adaptador_basex.obtener(identificador)).patronus == intento

    ejecutar(escenario())
