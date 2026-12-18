"""Pruebas de la orden `python -m app.importacion.cli` (R3-15)."""

from __future__ import annotations

from datetime import UTC, datetime
from pathlib import Path
from typing import Any
from uuid import uuid4

import pytest
from app.core.config import Configuracion
from app.importacion import cli
from app.models.sincronizacion import Lote, RecuentoLote
from app.services.importacion import ArtefactosLote, ResultadoImportacion


def _configuracion(tmp_path: Path, **cambios: Any) -> Configuracion:
    return Configuracion(
        entorno="pruebas",
        nivel_log="CRITICAL",
        directorio_almacenamiento=tmp_path,
        _env_file=None,
        **cambios,
    )


def test_sin_clave_hmac_devuelve_error(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(cli, "obtener_configuracion", lambda: _configuracion(tmp_path))

    assert cli.main([]) == 1


def test_importacion_correcta_devuelve_cero(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    lote = Lote(
        id=uuid4(),
        origen="potterdb",
        estado="completado",
        recuento=RecuentoLote(paginas=1, registros=2, aceptados=2, rechazados=0),
        ruta_binario="importaciones/x/lote.anubin",
        confirmado_en=datetime.now(UTC),
    )
    resultado = ResultadoImportacion(
        lote=lote,
        personajes=(),
        rechazos=(),
        artefactos=ArtefactosLote(carpeta=tmp_path),
    )
    recibido: dict[str, object] = {}

    class _ServicioFalso:
        async def importar(self, **opciones: object) -> ResultadoImportacion:
            recibido.update(opciones)
            return resultado

    monkeypatch.setattr(cli, "obtener_configuracion", lambda: _configuracion(tmp_path))
    monkeypatch.setattr(cli, "construir_servicio_importacion", lambda _: _ServicioFalso())

    assert cli.main(["--maximo-paginas", "1", "--tamano-pagina", "50"]) == 0
    assert recibido == {"maximo_paginas": 1, "tamano_pagina": 50}
