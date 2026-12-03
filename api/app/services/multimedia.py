"""Lógica de negocio de los medios de la ficha (R3-17).

Coordina tres piezas: el repositorio de fichas (para responder 404 antes de
tocar nada), el de metadatos y el almacén de archivos. El orden importa: se
comprueba la ficha, se valida el archivo, se escribe el contenido con un nombre
generado y solo entonces se registra la fila. Si la escritura en PostgreSQL
falla, el archivo recién creado se retira para no dejar huérfanos.
"""

from __future__ import annotations

from contextlib import suppress
from datetime import UTC, datetime
from uuid import UUID, uuid4

from app.core.config import Configuracion
from app.core.exceptions import (
    ArchivoDemasiadoGrandeException,
    ArchivoInvalidoException,
    MedioNoEncontradoException,
    PersistenciaException,
    PersonajeNoEncontradoException,
)
from app.medios.imagen import inspeccionar_imagen
from app.models.multimedia import MAXIMO_BYTES, Imagen
from app.repositories.almacen import AlmacenArchivos, AlmacenLocal
from app.repositories.multimedia import (
    RepositorioMultimedia,
    RepositorioMultimediaPostgreSQL,
)
from app.repositories.personajes import RepositorioPersonajes, RepositorioPersonajesPostgreSQL


class ServicioMultimedia:
    """Sube, lista y entrega los medios asociados a una ficha."""

    def __init__(
        self,
        personajes: RepositorioPersonajes,
        medios: RepositorioMultimedia,
        almacen: AlmacenArchivos,
        *,
        maximo_bytes: int = MAXIMO_BYTES,
    ) -> None:
        self._personajes = personajes
        self._medios = medios
        self._almacen = almacen
        self._maximo_bytes = min(maximo_bytes, MAXIMO_BYTES)

    async def listar(self, personaje_id: UUID) -> list[Imagen]:
        """Devuelve los medios de la ficha, con el retrato vigente primero."""
        await self._personaje_existente(personaje_id)
        return await self._medios.listar(personaje_id)

    async def obtener(self, medio_id: UUID) -> Imagen:
        """Devuelve los metadatos de un medio o el 404 del contrato."""
        medio = await self._medios.obtener(medio_id)
        if medio is None:
            raise MedioNoEncontradoException(f"No existe el medio {medio_id}.")
        return medio

    async def contenido(self, medio_id: UUID) -> tuple[Imagen, bytes]:
        """Devuelve los metadatos y los bytes del archivo para su descarga."""
        medio = await self.obtener(medio_id)
        return medio, await self._almacen.leer(medio.ruta)

    async def subir_imagen(self, personaje_id: UUID, contenido: bytes, *, tipo: str) -> Imagen:
        """Valida, guarda y registra una imagen de tipo `perfil` o `galeria`.

        Un perfil nuevo sustituye al vigente: se borra su fila en la misma
        transacción y, ya confirmada, se retira su archivo.
        """
        await self._personaje_existente(personaje_id)
        if not contenido:
            raise ArchivoInvalidoException("El archivo enviado está vacío.")
        if len(contenido) > self._maximo_bytes:
            raise ArchivoDemasiadoGrandeException(
                f"El archivo supera el límite de {self._maximo_bytes} bytes."
            )
        inspeccion = inspeccionar_imagen(contenido)
        imagen = Imagen(
            personaje_id=personaje_id,
            ruta=f"medios/{personaje_id}/{uuid4().hex}{inspeccion.extension}",
            mime=inspeccion.mime,
            bytes=len(contenido),
            fecha=datetime.now(UTC),
            tipo=tipo,
            ancho=inspeccion.ancho,
            alto=inspeccion.alto,
        )
        await self._almacen.guardar(imagen.ruta, contenido)
        try:
            guardada, anterior = await self._medios.guardar(imagen)
        except Exception:
            # La limpieza no debe ocultar el error que provocó el fallo original.
            with suppress(PersistenciaException):
                await self._almacen.eliminar(imagen.ruta)
            raise
        if anterior is not None:
            await self._almacen.eliminar(anterior)
        return guardada

    async def _personaje_existente(self, identificador: UUID) -> None:
        """Comprueba la ficha antes de escribir nada; lanza el 404 del contrato."""
        if await self._personajes.obtener(identificador) is None:
            raise PersonajeNoEncontradoException(
                f"No existe la ficha del personaje {identificador}."
            )


def construir_servicio_multimedia(configuracion: Configuracion) -> ServicioMultimedia:
    """Crea el servicio con PostgreSQL y el almacén local de archivos."""
    return ServicioMultimedia(
        personajes=RepositorioPersonajesPostgreSQL(configuracion),
        medios=RepositorioMultimediaPostgreSQL(configuracion),
        almacen=AlmacenLocal(configuracion.directorio_almacenamiento),
        maximo_bytes=configuracion.maximo_subida_bytes,
    )
