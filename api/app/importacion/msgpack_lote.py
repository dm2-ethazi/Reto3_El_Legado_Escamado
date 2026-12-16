"""Codificador y decodificador mínimo de MessagePack para el binario del lote.

Cubre los tipos que usa la instantánea normalizada: nulo, booleano, enteros,
flotantes, texto, bytes, listas y mapas. Se implementa aquí para no añadir una
dependencia externa y para limitar la decodificación a un subconjunto conocido.
"""

from __future__ import annotations

import struct
from collections.abc import Mapping, Sequence
from typing import Any


class MsgPackError(ValueError):
    """El contenido no es un MessagePack válido o usa un tipo no admitido."""


def _codificar_entero(valor: int) -> bytes:
    """Codifica un entero con el formato más pequeño de MessagePack."""
    if 0 <= valor <= 0x7F:
        return bytes([valor])
    if -32 <= valor < 0:
        return bytes([valor & 0xFF])
    if valor >= 0:
        if valor <= 0xFF:
            return b"\xcc" + bytes([valor])
        if valor <= 0xFFFF:
            return b"\xcd" + struct.pack(">H", valor)
        if valor <= 0xFFFFFFFF:
            return b"\xce" + struct.pack(">I", valor)
        if valor <= 0xFFFFFFFFFFFFFFFF:
            return b"\xcf" + struct.pack(">Q", valor)
    else:
        if valor >= -128:
            return b"\xd0" + struct.pack(">b", valor)
        if valor >= -32768:
            return b"\xd1" + struct.pack(">h", valor)
        if valor >= -2147483648:
            return b"\xd2" + struct.pack(">i", valor)
        if valor >= -9223372036854775808:
            return b"\xd3" + struct.pack(">q", valor)
    raise MsgPackError("El entero no cabe en MessagePack.")


def _codificar_texto(valor: str) -> bytes:
    """Codifica un texto UTF-8 con su longitud."""
    datos = valor.encode("utf-8")
    largo = len(datos)
    if largo <= 31:
        return bytes([0xA0 | largo]) + datos
    if largo <= 0xFF:
        return b"\xd9" + struct.pack(">B", largo) + datos
    if largo <= 0xFFFF:
        return b"\xda" + struct.pack(">H", largo) + datos
    return b"\xdb" + struct.pack(">I", largo) + datos


def _codificar(valor: Any) -> bytes:
    """Codifica un valor del subconjunto admitido."""
    if valor is None:
        return b"\xc0"
    if isinstance(valor, bool):
        return b"\xc3" if valor else b"\xc2"
    if isinstance(valor, int):
        return _codificar_entero(valor)
    if isinstance(valor, float):
        return b"\xcb" + struct.pack(">d", valor)
    if isinstance(valor, str):
        return _codificar_texto(valor)
    if isinstance(valor, bytes | bytearray):
        datos = bytes(valor)
        largo = len(datos)
        if largo <= 0xFF:
            return b"\xc4" + struct.pack(">B", largo) + datos
        if largo <= 0xFFFF:
            return b"\xc5" + struct.pack(">H", largo) + datos
        return b"\xc6" + struct.pack(">I", largo) + datos
    if isinstance(valor, Mapping):
        piezas = [_codificar(len(valor))]
        if len(valor) <= 15:
            piezas[0] = bytes([0x80 | len(valor)])
        elif len(valor) <= 0xFFFF:
            piezas[0] = b"\xde" + struct.pack(">H", len(valor))
        else:
            piezas[0] = b"\xdf" + struct.pack(">I", len(valor))
        for clave, elemento in valor.items():
            piezas.append(_codificar(clave))
            piezas.append(_codificar(elemento))
        return b"".join(piezas)
    if isinstance(valor, Sequence):
        largo = len(valor)
        if largo <= 15:
            cabecera = bytes([0x90 | largo])
        elif largo <= 0xFFFF:
            cabecera = b"\xdc" + struct.pack(">H", largo)
        else:
            cabecera = b"\xdd" + struct.pack(">I", largo)
        return cabecera + b"".join(_codificar(elemento) for elemento in valor)
    raise MsgPackError(f"Tipo no admitido en MessagePack: {type(valor).__name__}.")


def empaquetar(valor: Any) -> bytes:
    """Serializa un valor del subconjunto admitido."""
    return _codificar(valor)


class _Lector:
    """Cursor de lectura sobre los bytes de un MessagePack."""

    def __init__(self, datos: bytes) -> None:
        self._datos = datos
        self._pos = 0

    def _leer(self, cantidad: int) -> bytes:
        if cantidad < 0 or self._pos + cantidad > len(self._datos):
            raise MsgPackError("El MessagePack está truncado.")
        trozo = self._datos[self._pos : self._pos + cantidad]
        self._pos += cantidad
        return trozo

    def _entero(self, formato: str) -> int:
        return int(struct.unpack(formato, self._leer(struct.calcsize(formato)))[0])

    def leer(self) -> Any:
        """Lee el siguiente valor y avanza el cursor."""
        codigo = self._leer(1)[0]
        if codigo <= 0x7F:
            return codigo
        if codigo >= 0xE0:
            return codigo - 0x100
        if 0x80 <= codigo <= 0x8F:
            return self._mapa(codigo & 0x0F)
        if 0x90 <= codigo <= 0x9F:
            return self._lista(codigo & 0x0F)
        if 0xA0 <= codigo <= 0xBF:
            return self._texto(codigo & 0x1F)
        if codigo == 0xC0:
            return None
        if codigo == 0xC2:
            return False
        if codigo == 0xC3:
            return True
        if codigo == 0xC4:
            return self._binario(self._entero(">B"))
        if codigo == 0xC5:
            return self._binario(self._entero(">H"))
        if codigo == 0xC6:
            return self._binario(self._entero(">I"))
        if codigo == 0xCB:
            return float(struct.unpack(">d", self._leer(8))[0])
        if codigo == 0xCC:
            return self._entero(">B")
        if codigo == 0xCD:
            return self._entero(">H")
        if codigo == 0xCE:
            return self._entero(">I")
        if codigo == 0xCF:
            return self._entero(">Q")
        if codigo == 0xD0:
            return self._entero(">b")
        if codigo == 0xD1:
            return self._entero(">h")
        if codigo == 0xD2:
            return self._entero(">i")
        if codigo == 0xD3:
            return self._entero(">q")
        if codigo == 0xD9:
            return self._texto(self._entero(">B"))
        if codigo == 0xDA:
            return self._texto(self._entero(">H"))
        if codigo == 0xDB:
            return self._texto(self._entero(">I"))
        if codigo == 0xDC:
            return self._lista(self._entero(">H"))
        if codigo == 0xDD:
            return self._lista(self._entero(">I"))
        if codigo == 0xDE:
            return self._mapa(self._entero(">H"))
        if codigo == 0xDF:
            return self._mapa(self._entero(">I"))
        raise MsgPackError(f"Tipo de MessagePack no admitido: 0x{codigo:02x}.")

    def _binario(self, largo: int) -> bytes:
        return self._leer(largo)

    def _texto(self, largo: int) -> str:
        try:
            return self._leer(largo).decode("utf-8")
        except UnicodeDecodeError as exc:
            raise MsgPackError("Un texto del MessagePack no es UTF-8.") from exc

    def _lista(self, largo: int) -> list[Any]:
        if largo > 1_000_000:
            raise MsgPackError("La lista del MessagePack es demasiado grande.")
        return [self.leer() for _ in range(largo)]

    def _mapa(self, largo: int) -> dict[Any, Any]:
        if largo > 1_000_000:
            raise MsgPackError("El mapa del MessagePack es demasiado grande.")
        resultado: dict[Any, Any] = {}
        for _ in range(largo):
            clave = self.leer()
            if not isinstance(clave, str | int):
                raise MsgPackError("Las claves del mapa deben ser texto o enteros.")
            resultado[clave] = self.leer()
        return resultado


def desempaquetar(datos: bytes) -> Any:
    """Deserializa un valor y rechaza bytes sobrantes."""
    lector = _Lector(datos)
    valor = lector.leer()
    if lector._pos != len(datos):
        raise MsgPackError("El MessagePack tiene bytes sobrantes.")
    return valor


__all__ = ["MsgPackError", "desempaquetar", "empaquetar"]
