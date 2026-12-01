"""Pruebas reales del repositorio de complementos sobre BaseX.

Se omiten si BaseX no está levantado. La base XML de pruebas la crea y la borra
la fixture de sesión de R3-05.
"""

from __future__ import annotations

import asyncio
from uuid import uuid4

import pytest
from app.core.exceptions import ComplementoXMLNoEncontradoException
from app.db.basex import AdaptadorBaseX
from app.repositories.complementos import RepositorioComplementosBaseX
from app.xml.complemento import CambiosComplemento

pytestmark = pytest.mark.integracion


def test_ciclo_completo_del_complemento(adaptador_basex: AdaptadorBaseX) -> None:
    repositorio = RepositorioComplementosBaseX(adaptador_basex)
    identificador = uuid4()

    creado = asyncio.run(
        repositorio.crear(
            identificador,
            patronus="Fénix",
            historia="Renació de sus cenizas.",
            varitas=("Saúco y pluma de fénix",),
        )
    )
    assert creado.id == identificador
    assert creado.revision == 1

    try:
        assert asyncio.run(repositorio.existe(identificador)) is True
        leido = asyncio.run(repositorio.obtener(identificador))
        assert leido.patronus == "Fénix"

        actualizado = asyncio.run(
            repositorio.actualizar(
                identificador,
                CambiosComplemento(patronus="Ciervo", historia="Historia revisada."),
                revision_esperada=1,
            )
        )
        assert actualizado.revision == 2
        assert actualizado.patronus == "Ciervo"
        assert actualizado.varitas == ("Saúco y pluma de fénix",)
    finally:
        asyncio.run(repositorio.eliminar(identificador))

    assert asyncio.run(repositorio.existe(identificador)) is False
    with pytest.raises(ComplementoXMLNoEncontradoException):
        asyncio.run(repositorio.obtener(identificador))
