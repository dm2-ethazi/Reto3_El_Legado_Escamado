"""Pruebas del binario versionado del lote y de su firma HMAC (R3-15 y R3-25)."""

from __future__ import annotations

import hashlib
import hmac
import struct
from pathlib import Path
from uuid import UUID, uuid4

import pytest
from app.importacion import binario
from app.importacion.binario import BinarioLoteError, verificar
from app.importacion.huellas import huella_bytes

DOCUMENTO = '<personajes lote="x" registros="0" generado="2026-12-03T10:00:00Z"/>'
CLAVE = "clave-de-pruebas"
LOTE = UUID("6f1c3a52-0d1e-4b7a-9f00-123456789abc")


def _serializar(registros: int = 0) -> bytes:
    """Serializa el documento de pruebas con el lote fijo."""
    return binario.serializar(DOCUMENTO, CLAVE, lote=LOTE, registros=registros)


def test_ida_y_vuelta_con_firma(tmp_path: Path) -> None:
    ruta = tmp_path / "lote.anubin"

    contenido, huella = binario.escribir_binario(ruta, DOCUMENTO, CLAVE, lote=LOTE, registros=0)

    assert huella == huella_bytes(contenido)
    assert verificar(ruta.read_bytes(), CLAVE) == DOCUMENTO
    assert ruta.read_bytes().startswith(binario.MAGIC)
    assert binario.leer_cabecera(contenido, CLAVE) == binario.CabeceraLote(
        version=binario.VERSION,
        lote=LOTE,
        registros=0,
        longitud=len(DOCUMENTO.encode("utf-8")),
    )


def test_verificar_lote_comprueba_lote_y_recuento() -> None:
    contenido = _serializar(registros=2)

    documento, registros = binario.verificar_lote(contenido, CLAVE, lote=LOTE, registros=2)

    assert documento == DOCUMENTO
    assert registros == 2


def test_rechaza_el_binario_de_otro_lote() -> None:
    with pytest.raises(BinarioLoteError) as error:
        binario.verificar_lote(_serializar(), CLAVE, lote=uuid4())

    assert "pertenece al lote" in error.value.mensaje


def test_rechaza_un_recuento_distinto_al_firmado() -> None:
    with pytest.raises(BinarioLoteError) as error:
        binario.verificar_lote(_serializar(registros=2), CLAVE, lote=LOTE, registros=3)

    assert "fichas" in error.value.mensaje


def test_la_version_1_se_lee_pero_no_se_recupera() -> None:
    cuerpo = DOCUMENTO.encode("utf-8")
    cabecera = struct.pack(">6sBQ", binario.MAGIC, 1, len(cuerpo))
    firma = hmac.new(CLAVE.encode(), cabecera + cuerpo, hashlib.sha256).digest()
    contenido = cabecera + cuerpo + firma

    assert verificar(contenido, CLAVE) == DOCUMENTO
    with pytest.raises(BinarioLoteError) as error:
        binario.verificar_lote(contenido, CLAVE, lote=LOTE)

    assert "versión 1" in error.value.mensaje


def test_detecta_un_byte_alterado() -> None:
    alterado = bytearray(_serializar())
    alterado[-1] ^= 0xFF

    with pytest.raises(BinarioLoteError) as error:
        verificar(bytes(alterado), CLAVE)

    assert "se alteró" in error.value.mensaje


def test_detecta_una_clave_distinta() -> None:
    with pytest.raises(BinarioLoteError):
        verificar(_serializar(), "otra-clave")


def test_rechaza_un_binario_incompleto() -> None:
    with pytest.raises(BinarioLoteError) as error:
        verificar(b"ANUBIN", CLAVE)

    assert "incompleto" in error.value.mensaje


def test_rechaza_una_longitud_incoherente() -> None:
    contenido = _serializar()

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
    cabecera = struct.pack(">6sBQ", binario.MAGIC, 1, len(cuerpo))
    firma = hmac.new(CLAVE.encode(), cabecera + cuerpo, hashlib.sha256).digest()

    with pytest.raises(BinarioLoteError) as error:
        verificar(cabecera + cuerpo + firma, CLAVE)

    assert "UTF-8" in error.value.mensaje


def test_exige_la_clave_de_firma(tmp_path: Path) -> None:
    with pytest.raises(BinarioLoteError) as error:
        binario.escribir_binario(tmp_path / "lote.anubin", DOCUMENTO, "   ", lote=LOTE, registros=0)

    assert "CLAVE_HMAC" in error.value.mensaje
    assert not (tmp_path / "lote.anubin").exists()
