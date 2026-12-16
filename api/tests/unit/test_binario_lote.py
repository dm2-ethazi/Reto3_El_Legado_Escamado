"""Pruebas del binario MessagePack del lote y de su firma HMAC (R3-15 y R3-25)."""

from __future__ import annotations

import hashlib
import hmac
import struct
from pathlib import Path
from uuid import UUID, uuid4

import pytest
from app.importacion import binario
from app.importacion.binario import BinarioLoteError, verificar, verificar_lote
from app.importacion.huellas import huella_bytes
from app.importacion.msgpack_lote import MsgPackError, desempaquetar, empaquetar
from app.models.sincronizacion import Lote, RecuentoLote
from tests.fixtures.importacion import personaje_importado


def datetime_now():
    """Instante UTC para el lote de pruebas."""
    from datetime import UTC, datetime

    return datetime.now(UTC)


CLAVE = "clave-de-pruebas"
LOTE = Lote(
    id=UUID("6f1c3a52-0d1e-4b7a-9f00-123456789abc"),
    origen="potterdb",
    estado="completado",
    secuencia=7,
    recuento=RecuentoLote(paginas=1, registros=2, aceptados=2, rechazados=0),
    confirmado_en=datetime_now(),
)


def _personajes() -> list:
    return [
        personaje_importado(nombre="Harry Potter", identificador=uuid4()),
        personaje_importado(nombre="Ron Weasley", identificador=uuid4()),
    ]


def _serializar() -> bytes:
    """Serializa dos fichas con el lote fijo."""
    return binario.serializar(_personajes(), CLAVE, lote=LOTE)


def test_ida_y_vuelta_con_firma(tmp_path: Path) -> None:
    ruta = tmp_path / "lote.anubin"
    personajes = _personajes()

    contenido, huella = binario.escribir_binario(ruta, personajes, CLAVE, lote=LOTE)

    assert huella == huella_bytes(contenido)
    assert ruta.read_bytes().startswith(binario.MAGIC)
    mapa = verificar(ruta.read_bytes(), CLAVE)
    assert mapa["version"] == binario.VERSION
    assert mapa["lote_id"] == str(LOTE.id)
    assert mapa["secuencia"] == 7
    assert mapa["recuento"] == 2
    assert [ficha["nombre"] for ficha in mapa["personajes"]] == [
        "Harry Potter",
        "Ron Weasley",
    ]
    assert binario.leer_cabecera(contenido, CLAVE) == binario.CabeceraLote(
        version=binario.VERSION,
        lote=LOTE.id,
        secuencia=7,
        registros=2,
        longitud=len(contenido) - binario.TAMANO_MINIMO,
    )


def test_verificar_lote_reconstruye_las_fichas_y_comprueba_lote_y_recuento() -> None:
    contenido = _serializar()

    personajes, cabecera = verificar_lote(contenido, CLAVE, lote=LOTE.id, registros=2)

    assert [personaje.nombre for personaje in personajes] == ["Harry Potter", "Ron Weasley"]
    assert cabecera.secuencia == 7
    assert cabecera.registros == 2


def test_rechaza_el_binario_de_otro_lote() -> None:
    with pytest.raises(BinarioLoteError) as error:
        verificar_lote(_serializar(), CLAVE, lote=uuid4())

    assert "pertenece al lote" in error.value.mensaje


def test_rechaza_un_recuento_distinto_al_firmado() -> None:
    with pytest.raises(BinarioLoteError) as error:
        verificar_lote(_serializar(), CLAVE, lote=LOTE.id, registros=3)

    assert "fichas" in error.value.mensaje


def test_rechaza_una_version_no_soportada() -> None:
    contenido = _serializar()
    alterado = contenido[:6] + bytes([99]) + contenido[7:]

    with pytest.raises(BinarioLoteError) as error:
        verificar(alterado, CLAVE)

    assert "versión" in error.value.mensaje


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
    cabecera = struct.pack(">6sB16sQIQ", b"OTROMU", binario.VERSION, uuid4().bytes, 1, 0, 0)
    firma = hmac.new(CLAVE.encode(), cabecera, hashlib.sha256).digest()

    with pytest.raises(BinarioLoteError) as error:
        verificar(cabecera + firma, CLAVE)

    assert "firma esperada" in error.value.mensaje


def test_rechaza_un_cuerpo_que_no_es_messagepack() -> None:
    cuerpo = b"esto no es messagepack"
    cabecera = struct.pack(
        ">6sB16sQIQ", binario.MAGIC, binario.VERSION, LOTE.id.bytes, 7, 2, len(cuerpo)
    )
    firma = hmac.new(CLAVE.encode(), cabecera + cuerpo, hashlib.sha256).digest()

    with pytest.raises(BinarioLoteError) as error:
        verificar(cabecera + cuerpo + firma, CLAVE)

    assert "MessagePack" in error.value.mensaje


def test_exige_la_clave_de_firma(tmp_path: Path) -> None:
    with pytest.raises(BinarioLoteError) as error:
        binario.escribir_binario(tmp_path / "lote.anubin", _personajes(), "   ", lote=LOTE)

    assert "CLAVE_HMAC" in error.value.mensaje
    assert not (tmp_path / "lote.anubin").exists()


def test_exige_secuencia_en_el_lote() -> None:
    from dataclasses import replace

    with pytest.raises(BinarioLoteError) as error:
        binario.serializar(_personajes(), CLAVE, lote=replace(LOTE, secuencia=None))

    assert "secuencia" in error.value.mensaje


def test_messagepack_ida_y_vuelta_de_todos_los_tipos() -> None:
    valor = {
        "texto": "niño que vivió",
        "entero": 42,
        "negativo": -7,
        "grande": 70000,
        "real": 1.5,
        "verdad": True,
        "nada": None,
        "lista": [1, "dos", {"tres": 3}],
        "bytes": b"\x00\x01\xff",
    }

    assert desempaquetar(empaquetar(valor)) == valor


def test_messagepack_rechaza_bytes_truncados() -> None:
    datos = empaquetar({"clave": "valor muy largo" * 30})

    with pytest.raises(MsgPackError):
        desempaquetar(datos[:-3])
