"""Pruebas del binario versionado del lote y de su firma HMAC (R3-15)."""

from __future__ import annotations

import hashlib
import hmac
import struct
from pathlib import Path

import pytest
from app.importacion import binario
from app.importacion.binario import BinarioLoteError, verificar
from app.importacion.huellas import huella_bytes

DOCUMENTO = '<personajes lote="x" registros="0" generado="2026-12-03T10:00:00Z"/>'
CLAVE = "clave-de-pruebas"


def test_ida_y_vuelta_con_firma(tmp_path: Path) -> None:
    ruta = tmp_path / "lote.anubin"

    contenido, huella = binario.escribir_binario(ruta, DOCUMENTO, CLAVE)

    assert huella == huella_bytes(contenido)
    assert verificar(ruta.read_bytes(), CLAVE) == DOCUMENTO
    assert ruta.read_bytes().startswith(binario.MAGIC)


def test_detecta_un_byte_alterado() -> None:
    alterado = bytearray(binario.serializar(DOCUMENTO, CLAVE))
    alterado[-1] ^= 0xFF

    with pytest.raises(BinarioLoteError) as error:
        verificar(bytes(alterado), CLAVE)

    assert "se alteró" in error.value.mensaje


def test_detecta_una_clave_distinta() -> None:
    with pytest.raises(BinarioLoteError):
        verificar(binario.serializar(DOCUMENTO, CLAVE), "otra-clave")


def test_rechaza_un_binario_incompleto() -> None:
    with pytest.raises(BinarioLoteError) as error:
        verificar(b"ANUBIN", CLAVE)

    assert "incompleto" in error.value.mensaje


def test_rechaza_una_longitud_incoherente() -> None:
    contenido = binario.serializar(DOCUMENTO, CLAVE)

    with pytest.raises(BinarioLoteError) as error:
        verificar(contenido[:-1], CLAVE)

    assert "longitud" in error.value.mensaje


def test_rechaza_una_cabecera_desconocida() -> None:
    with pytest.raises(BinarioLoteError) as error:
        verificar(struct.pack(">6sBQ", b"OTROMU", 1, 0) + b"\x00" * 32, CLAVE)

    assert "firma esperada" in error.value.mensaje


def test_rechaza_una_version_no_soportada() -> None:
    cabecera = struct.pack(">6sBQ", binario.MAGIC, 99, 0)
    firma = hmac.new(CLAVE.encode(), cabecera, hashlib.sha256).digest()

    with pytest.raises(BinarioLoteError) as error:
        verificar(cabecera + firma, CLAVE)

    assert "versión" in error.value.mensaje


def test_rechaza_un_cuerpo_que_no_es_utf8() -> None:
    cuerpo = b"\xff\xfe"
    cabecera = struct.pack(">6sBQ", binario.MAGIC, binario.VERSION, len(cuerpo))
    firma = hmac.new(CLAVE.encode(), cabecera + cuerpo, hashlib.sha256).digest()

    with pytest.raises(BinarioLoteError) as error:
        verificar(cabecera + cuerpo + firma, CLAVE)

    assert "UTF-8" in error.value.mensaje


def test_exige_la_clave_de_firma(tmp_path: Path) -> None:
    with pytest.raises(BinarioLoteError) as error:
        binario.escribir_binario(tmp_path / "lote.anubin", DOCUMENTO, "   ")

    assert "CLAVE_HMAC" in error.value.mensaje
    assert not (tmp_path / "lote.anubin").exists()
