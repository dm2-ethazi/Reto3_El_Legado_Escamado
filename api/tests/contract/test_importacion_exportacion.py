"""Pruebas de contrato de la importación HTTP y la exportación CSV."""

from __future__ import annotations

from datetime import UTC, datetime
from pathlib import Path
from typing import Any
from uuid import uuid4

from app.models.sincronizacion import Lote, RecuentoLote
from app.services.importacion import ArtefactosLote, ResultadoImportacion
from fastapi.testclient import TestClient

from tests.fixtures.personajes import ID_PERSONAJE


class _ServicioImportacionFalso:
    """Devuelve un lote completado y anota las opciones recibidas."""

    def __init__(self) -> None:
        self.opciones: dict[str, Any] = {}
        self.lote = Lote(
            id=uuid4(),
            origen="potterdb",
            estado="completado",
            secuencia=3,
            recuento=RecuentoLote(paginas=1, registros=2, aceptados=2, rechazados=0),
            confirmado_en=datetime.now(UTC),
        )

    async def importar(self, **opciones: Any) -> ResultadoImportacion:
        """Simula un lote confirmado con los parámetros indicados."""
        self.opciones = opciones
        return ResultadoImportacion(
            lote=self.lote,
            personajes=(),
            rechazos=(),
            artefactos=ArtefactosLote(carpeta=Path(".")),
        )


def test_exportar_csv_devuelve_las_cinco_columnas_de_las_fichas_actuales(
    cliente_con_personajes: TestClient,
) -> None:
    respuesta = cliente_con_personajes.get("/api/v1/exportaciones/csv")

    assert respuesta.status_code == 200
    assert respuesta.headers["content-type"].startswith("text/csv")
    assert "attachment" in respuesta.headers["content-disposition"]
    lineas = respuesta.text.splitlines()
    assert lineas[0] == "id,nombre,casa,rol,descripcion"
    assert lineas[1] == (f"{ID_PERSONAJE},Harry Potter,Gryffindor,Estudiante,El niño que vivió.")


def test_importar_por_http_devuelve_el_resumen_del_lote(cliente: TestClient) -> None:
    falso = _ServicioImportacionFalso()
    cliente.app.state.servicio_importacion = falso

    respuesta = cliente.post(
        "/api/v1/importaciones", params={"maximo_paginas": 2, "tamano_pagina": 50}
    )

    assert respuesta.status_code == 201
    cuerpo = respuesta.json()
    assert cuerpo["id"] == str(falso.lote.id)
    assert cuerpo["estado"] == "completado"
    assert cuerpo["secuencia"] == 3
    assert cuerpo["aceptados"] == 2
    assert falso.opciones == {"maximo_paginas": 2, "tamano_pagina": 50}


def test_openapi_publica_importacion_y_exportacion(cliente: TestClient) -> None:
    rutas = cliente.get("/openapi.json").json()["paths"]

    assert "post" in rutas["/api/v1/importaciones"]
    assert "get" in rutas["/api/v1/exportaciones/csv"]
