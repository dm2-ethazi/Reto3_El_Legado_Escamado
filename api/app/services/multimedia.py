"""Lógica de negocio de los medios de la ficha (R3-17 y R3-25).

Coordina tres piezas: el repositorio de fichas (para responder 404 antes de
tocar nada), el de metadatos y el almacén de archivos. El orden importa: se
comprueba la ficha, se valida el archivo, se escribe el contenido con un nombre
generado y solo entonces se registra la fila. Si la escritura en PostgreSQL
falla, el archivo recién creado se retira para no dejar huérfanos.

R3-25 añade los vídeos (MIME y duración reales, 60 s como máximo), la huella
SHA-256 de cada archivo y el informe de referencias huérfanas entre disco y base.
"""

from __future__ import annotations

from contextlib import suppress
from dataclasses import dataclass
from datetime import UTC, datetime
from uuid import UUID, uuid4

from app.core.config import Configuracion
from app.core.exceptions import (
    ArchivoDemasiadoGrandeException,
    ArchivoInvalidoException,
    ConflictoDatosException,
    MedioNoEncontradoException,
    PersistenciaException,
    PersonajeNoEncontradoException,
)
from app.importacion.huellas import huella_bytes
from app.medios.imagen import inspeccionar_imagen
from app.medios.video import inspeccionar_video
from app.models.multimedia import (
    MAXIMO_BYTES_IMAGEN,
    MAXIMO_BYTES_VIDEO,
    Imagen,
    Medio,
    Video,
)
from app.repositories.almacen import AlmacenArchivos, AlmacenLocal
from app.repositories.multimedia import (
    RepositorioMultimedia,
    RepositorioMultimediaPostgreSQL,
)
from app.repositories.personajes import RepositorioPersonajes, RepositorioPersonajesPostgreSQL


@dataclass(frozen=True, slots=True)
class InformeHuerfanos:
    """Diferencia entre los archivos del almacén y las filas de la base."""

    archivos_sin_fila: tuple[str, ...] = ()
    filas_sin_archivo: tuple[str, ...] = ()
    eliminados: tuple[str, ...] = ()

    @property
    def limpio(self) -> bool:
        """Indica si no quedó ninguna referencia huérfana."""
        return not self.archivos_sin_fila and not self.filas_sin_archivo


class ServicioMultimedia:
    """Sube, lista, entrega y elimina los medios asociados a una ficha."""

    def __init__(
        self,
        personajes: RepositorioPersonajes,
        medios: RepositorioMultimedia,
        almacen: AlmacenArchivos,
        *,
        maximo_bytes: int = MAXIMO_BYTES_IMAGEN,
        maximo_video_bytes: int = MAXIMO_BYTES_VIDEO,
    ) -> None:
        self._personajes = personajes
        self._medios = medios
        self._almacen = almacen
        self._maximo_bytes = min(maximo_bytes, MAXIMO_BYTES_IMAGEN)
        self._maximo_video_bytes = min(maximo_video_bytes, MAXIMO_BYTES_VIDEO)

    async def listar(self, personaje_id: UUID) -> list[Medio]:
        """Devuelve los medios de la ficha, con el retrato vigente primero."""
        await self._personaje_existente(personaje_id)
        return await self._medios.listar(personaje_id)

    async def obtener(self, medio_id: UUID) -> Medio:
        """Devuelve los metadatos de un medio o el 404 del contrato."""
        medio = await self._medios.obtener(medio_id)
        if medio is None:
            raise MedioNoEncontradoException(f"No existe el medio {medio_id}.")
        return medio

    async def contenido(self, medio_id: UUID) -> tuple[Medio, bytes]:
        """Devuelve los metadatos y los bytes del archivo para su descarga."""
        medio = await self.obtener(medio_id)
        return medio, await self._almacen.leer(medio.ruta)

    async def eliminar(self, medio_id: UUID, *, revision_esperada: int | None = None) -> None:
        """Borra una imagen o un vídeo por su UUID: fila y archivo.

        Si el medio no existe lanza el 404 del contrato. Con `revision_esperada`
        (cabecera If-Match), una revisión distinta devuelve 409 sin borrar nada.
        Primero confirma el borrado en PostgreSQL y después retira el archivo.
        """
        medio = await self.obtener(medio_id)
        if revision_esperada is not None and revision_esperada != medio.revision:
            raise ConflictoDatosException(
                f"La revisión esperada era {revision_esperada} y la actual es {medio.revision}."
            )
        ruta = await self._medios.eliminar(medio_id)
        if ruta is None:
            raise MedioNoEncontradoException(f"No existe el medio {medio_id}.")
        await self._almacen.eliminar(ruta)

    async def eliminar_retrato(
        self, personaje_id: UUID, *, revision_esperada: int | None = None
    ) -> None:
        """Borra el retrato vigente de la ficha por su ruta específica."""
        await self._personaje_existente(personaje_id)
        medios = await self._medios.listar(personaje_id)
        retrato = next(
            (medio for medio in medios if isinstance(medio, Imagen) and medio.tipo == "perfil"),
            None,
        )
        if retrato is None or retrato.id is None:
            raise MedioNoEncontradoException(f"La ficha {personaje_id} no tiene retrato vigente.")
        await self.eliminar(retrato.id, revision_esperada=revision_esperada)

    async def subir_imagen(self, personaje_id: UUID, contenido: bytes, *, tipo: str) -> Imagen:
        """Valida, guarda y registra una imagen de tipo `perfil` o `galeria`.

        Un perfil nuevo sustituye al vigente: se borra su fila en la misma
        transacción y, ya confirmada, se retira su archivo.
        """
        await self._personaje_existente(personaje_id)
        self._comprobar_tamano(contenido, self._maximo_bytes)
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
            huella=huella_bytes(contenido),
        )
        guardada, anterior = await self._guardar(imagen, contenido)
        assert isinstance(guardada, Imagen)
        if anterior is not None:
            await self._almacen.eliminar(anterior)
        return guardada

    async def subir_video(self, personaje_id: UUID, contenido: bytes) -> Video:
        """Valida el MIME y la duración reales, guarda el archivo y lo registra.

        El límite de 60 s se comprueba antes de escribir: un vídeo de 61 s no
        deja archivo ni fila publicada.
        """
        await self._personaje_existente(personaje_id)
        self._comprobar_tamano(contenido, self._maximo_video_bytes)
        inspeccion = inspeccionar_video(contenido)
        video = Video(
            personaje_id=personaje_id,
            ruta=f"medios/{personaje_id}/{uuid4().hex}{inspeccion.extension}",
            mime=inspeccion.mime,
            bytes=len(contenido),
            fecha=datetime.now(UTC),
            duracion_segundos=inspeccion.duracion_segundos,
            huella=huella_bytes(contenido),
        )
        guardado, _ = await self._guardar(video, contenido)
        assert isinstance(guardado, Video)
        return guardado

    async def huerfanos(self, *, eliminar: bool = False) -> InformeHuerfanos:
        """Coteja el almacén con la base y, si se pide, borra archivos sin fila.

        Un archivo sin fila es una subida que se cortó antes de registrarse; una
        fila sin archivo es un borrado del disco que no llegó a la base. El
        método solo borra archivos: quitar filas exige decidir antes qué pasa
        con el retrato de la ficha.
        """
        en_base = await self._medios.rutas()
        en_disco = set(await self._almacen.rutas())
        archivos = tuple(sorted(en_disco - en_base))
        filas = tuple(sorted(en_base - en_disco))
        eliminados: tuple[str, ...] = ()
        if eliminar and archivos:
            for ruta in archivos:
                with suppress(PersistenciaException):
                    await self._almacen.eliminar(ruta)
            eliminados = archivos
        return InformeHuerfanos(
            archivos_sin_fila=archivos, filas_sin_archivo=filas, eliminados=eliminados
        )

    async def _guardar(self, medio: Medio, contenido: bytes) -> tuple[Medio, str | None]:
        """Escribe el archivo y registra la fila, retirando el archivo si falla."""
        await self._almacen.guardar(medio.ruta, contenido)
        try:
            return await self._medios.guardar(medio)
        except Exception:
            # La limpieza no debe ocultar el error que provocó el fallo original.
            with suppress(PersistenciaException):
                await self._almacen.eliminar(medio.ruta)
            raise

    def _comprobar_tamano(self, contenido: bytes, maximo: int) -> None:
        """Rechaza un archivo vacío (415) o mayor que su máximo (413)."""
        if not contenido:
            raise ArchivoInvalidoException("El archivo enviado está vacío.")
        if len(contenido) > maximo:
            raise ArchivoDemasiadoGrandeException(f"El archivo supera el límite de {maximo} bytes.")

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
        maximo_video_bytes=configuracion.maximo_subida_video_bytes,
    )
