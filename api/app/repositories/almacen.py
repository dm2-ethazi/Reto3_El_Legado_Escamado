"""Almacenamiento de los archivos subidos, fuera de PostgreSQL.

La base guarda los metadatos y la ruta relativa; el contenido vive en disco. El
servicio depende del protocolo, no de la clase, de modo que las pruebas usan un
directorio temporal y una futura migración a un almacén de objetos solo cambia
la construcción (`AlmacenLocal`).
"""

from __future__ import annotations

import asyncio
from pathlib import Path, PurePosixPath
from typing import Protocol

from app.core.exceptions import ArchivoInvalidoException, PersistenciaException


class AlmacenArchivos(Protocol):
    """Contrato inyectable del almacén de ficheros."""

    async def guardar(self, ruta: str, contenido: bytes) -> None:
        """Escribe el archivo, creando los directorios que falten."""

    async def leer(self, ruta: str) -> bytes:
        """Devuelve el contenido o lanza `PersistenciaException` si no está."""

    async def eliminar(self, ruta: str) -> None:
        """Borra el archivo; no falla si ya no existe."""


def _escribir(destino: Path, contenido: bytes) -> None:
    """Crea el directorio y escribe los bytes en un hilo aparte."""
    destino.parent.mkdir(parents=True, exist_ok=True)
    destino.write_bytes(contenido)


class AlmacenLocal:
    """Guarda los archivos bajo el directorio configurado de la API."""

    def __init__(self, raiz: Path | str) -> None:
        self._raiz = Path(raiz)

    def _ruta(self, ruta: str) -> Path:
        """Convierte la ruta relativa del medio en una ruta segura dentro de la raíz."""
        relativa = PurePosixPath(ruta.replace("\\", "/"))
        if not ruta.strip() or relativa.is_absolute() or ".." in relativa.parts:
            raise ArchivoInvalidoException("La ruta del archivo no es segura.")
        return self._raiz.joinpath(*relativa.parts)

    async def guardar(self, ruta: str, contenido: bytes) -> None:
        """Escribe el archivo en disco sin bloquear el bucle de eventos."""
        destino = self._ruta(ruta)
        try:
            await asyncio.to_thread(_escribir, destino, contenido)
        except OSError as exc:
            raise PersistenciaException("No se pudo guardar el archivo del medio.") from exc

    async def leer(self, ruta: str) -> bytes:
        """Lee el archivo del disco."""
        origen = self._ruta(ruta)
        try:
            return await asyncio.to_thread(origen.read_bytes)
        except FileNotFoundError as exc:
            raise PersistenciaException(
                "El archivo del medio no está en el almacenamiento."
            ) from exc
        except OSError as exc:
            raise PersistenciaException("No se pudo leer el archivo del medio.") from exc

    async def eliminar(self, ruta: str) -> None:
        """Borra el archivo y tolera que ya no exista."""
        destino = self._ruta(ruta)
        try:
            await asyncio.to_thread(destino.unlink, missing_ok=True)
        except OSError as exc:
            raise PersistenciaException("No se pudo borrar el archivo del medio.") from exc
