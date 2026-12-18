"""Almacenamiento de los archivos subidos, fuera de PostgreSQL.

La base guarda los metadatos y la ruta relativa; el contenido vive en disco. El
servicio depende del protocolo, no de la clase, de modo que las pruebas usan un
directorio temporal y una futura migración a un almacén de objetos solo cambia
la construcción (`AlmacenLocal`).

Cada escritura pasa por un temporal en el mismo directorio y `os.replace`: un
corte a mitad de la subida nunca deja un archivo truncado con su fila publicada.
`rutas()` lista lo que hay en `medios/` para poder detectar archivos sin fila.
"""

from __future__ import annotations

import asyncio
import contextlib
import os
import tempfile
from pathlib import Path, PurePosixPath
from typing import Protocol

from app.core.exceptions import ArchivoInvalidoException, PersistenciaException

SUBDIRECTORIO_MEDIOS = "medios"


class AlmacenArchivos(Protocol):
    """Contrato inyectable del almacén de ficheros."""

    async def guardar(self, ruta: str, contenido: bytes) -> None:
        """Escribe el archivo, creando los directorios que falten."""

    async def leer(self, ruta: str) -> bytes:
        """Devuelve el contenido o lanza `PersistenciaException` si no está."""

    async def eliminar(self, ruta: str) -> None:
        """Borra el archivo; no falla si ya no existe."""

    async def rutas(self) -> list[str]:
        """Lista las rutas relativas de los archivos de medios guardados."""


def _escribir(destino: Path, contenido: bytes) -> None:
    """Escribe los bytes en un temporal y lo renombra de forma atómica."""
    destino.parent.mkdir(parents=True, exist_ok=True)
    descriptor, temporal = tempfile.mkstemp(
        dir=destino.parent, prefix=f".{destino.name}.", suffix=".tmp"
    )
    try:
        with os.fdopen(descriptor, "wb") as fichero:
            fichero.write(contenido)
            fichero.flush()
            os.fsync(fichero.fileno())
        os.replace(temporal, destino)
    except BaseException:
        with contextlib.suppress(OSError):
            os.unlink(temporal)
        raise


def _listar(raiz: Path) -> list[str]:
    """Devuelve las rutas relativas de los archivos bajo `medios/`."""
    carpeta = raiz / SUBDIRECTORIO_MEDIOS
    if not carpeta.is_dir():
        return []
    return sorted(
        ruta.relative_to(raiz).as_posix() for ruta in carpeta.rglob("*") if ruta.is_file()
    )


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

    async def rutas(self) -> list[str]:
        """Lista las rutas relativas de los archivos de medios guardados."""
        return await asyncio.to_thread(_listar, self._raiz)
