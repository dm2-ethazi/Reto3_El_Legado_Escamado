"""Pruebas del CSV del lote: ida y vuelta exacta y cabecera inválida (R3-15)."""

from __future__ import annotations

from pathlib import Path

import pytest
from app.importacion.csv_lote import (
    COLUMNAS_PUBLICAS,
    CSVLoteInvalidoError,
    comprobar_csv_tecnico,
    escribir_csv_publico,
    escribir_csv_tecnico,
    escribir_rechazos,
    leer_csv_publico,
    leer_csv_tecnico,
    leer_rechazos,
)
from app.importacion.huellas import huella_bytes
from tests.fixtures.importacion import personaje_importado, rechazo


def _personaje_con_texto_dificil():
    return personaje_importado(
        nombre='Hermione "la listísima", Granger',
        descripcion="Primera línea\nSegunda, con coma; ¿tildes? áéíóú ñ",
        rol="Estudiante, brillante",
        alias=("La más lista de su año", "Nacida muggles, dicen"),
    )


def test_ida_y_vuelta_conserva_tildes_comillas_comas_y_saltos(tmp_path: Path) -> None:
    original = _personaje_con_texto_dificil()
    ruta = tmp_path / "personajes.csv"

    huella = escribir_csv_tecnico(ruta, [original])

    assert huella == huella_bytes(ruta.read_bytes())
    (leido,) = leer_csv_tecnico(ruta)
    assert leido == original
    assert leido.descripcion == original.descripcion
    assert leido.alias == original.alias


def test_cabecera_distinta_impide_leer_el_lote(tmp_path: Path) -> None:
    ruta = tmp_path / "personajes.csv"
    ruta.write_text("id,nombre\nalgo,Alguien\n", encoding="utf-8")

    with pytest.raises(CSVLoteInvalidoError) as error:
        leer_csv_tecnico(ruta)

    assert "cabecera" in error.value.mensaje


def test_fila_con_menos_columnas_impide_leer_el_lote(tmp_path: Path) -> None:
    original = personaje_importado()
    ruta = tmp_path / "personajes.csv"
    escribir_csv_tecnico(ruta, [original])
    lineas = ruta.read_text(encoding="utf-8").splitlines()
    ruta.write_text("\n".join([lineas[0], "solo-una-columna"]) + "\n", encoding="utf-8")

    with pytest.raises(CSVLoteInvalidoError):
        leer_csv_tecnico(ruta)


def test_comprobar_csv_detecta_recuento_distinto(tmp_path: Path) -> None:
    ruta = tmp_path / "personajes.csv"
    escribir_csv_tecnico(ruta, [personaje_importado()])

    with pytest.raises(CSVLoteInvalidoError):
        comprobar_csv_tecnico(ruta, [personaje_importado(), personaje_importado()])


def test_csv_publico_tiene_cinco_columnas(tmp_path: Path) -> None:
    ruta = tmp_path / "personajes-publico.csv"
    original = _personaje_con_texto_dificil()

    huella = escribir_csv_publico(ruta, [original])

    assert huella == huella_bytes(ruta.read_bytes())
    assert ruta.read_text(encoding="utf-8").splitlines()[0] == ",".join(COLUMNAS_PUBLICAS)
    (fila,) = leer_csv_publico(ruta)
    assert set(fila) == set(COLUMNAS_PUBLICAS)
    assert fila["nombre"] == original.nombre
    assert fila["casa"] == "Gryffindor"
    assert fila["descripcion"] == original.descripcion


def test_csv_de_rechazos_conserva_motivo_y_fuente(tmp_path: Path) -> None:
    ruta = tmp_path / "rechazos.csv"
    original = rechazo('El registro no tiene nombre; "motivo" con coma, y tilde: ñ')

    escribir_rechazos(ruta, [original])

    (fila,) = leer_rechazos(ruta)
    assert fila["motivo"] == original.motivo
    assert fila["fuente_id"] == original.fuente_id
