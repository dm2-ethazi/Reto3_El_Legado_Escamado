"""Orquestación de la importación de PotterDB (R3-15).

El orden es el del contrato y no se puede alterar: descarga paginada con el JSON
original y su huella, normalización con rechazos, CSV técnico que se relee y se
valida, CSV público de cinco columnas, XML validado contra el XSD y guardado en
BaseX, binario versionado firmado con HMAC y, sólo al final, el upsert en
PostgreSQL en una única transacción que también confirma el lote.

Si algo falla antes de ese último paso, el lote queda `fallido` con su motivo y
no se escribe ni una ficha: nunca se confirma un lote parcial.
"""

from __future__ import annotations

import contextlib
import logging
from dataclasses import dataclass, replace
from datetime import UTC, datetime
from pathlib import Path
from typing import Protocol
from uuid import UUID, uuid4

from app.core.config import Configuracion
from app.core.exceptions import AnuarioException, ConflictoDatosException
from app.db.basex import AdaptadorBaseX
from app.importacion.binario import BinarioLoteError, escribir_binario
from app.importacion.csv_lote import (
    comprobar_csv_tecnico,
    escribir_csv_publico,
    escribir_csv_tecnico,
    escribir_rechazos,
    leer_csv_publico,
)
from app.importacion.huellas import escribir_atomico, huella_paginas, huella_texto
from app.importacion.normalizacion import asignar_identificadores, normalizar
from app.importacion.potterdb import TAMANO_PAGINA, ClientePotterDB
from app.importacion.xml_lote import construir_xml
from app.models.sincronizacion import (
    Lote,
    OperacionPendiente,
    PaginaDescargada,
    PersonajeImportado,
    Rechazo,
    RecuentoLote,
)
from app.repositories.importacion import (
    AlmacenXMLLoteBaseX,
    RepositorioImportacion,
    RepositorioImportacionPostgreSQL,
)
from app.repositories.operaciones import (
    RepositorioOperaciones,
    RepositorioOperacionesPostgreSQL,
)

logger = logging.getLogger(__name__)

ORIGEN = "potterdb"
SUBDIRECTORIO = "importaciones"


class ClienteOrigen(Protocol):
    """Contrato del origen paginado de la importación."""

    async def descargar(
        self,
        directorio: Path,
        *,
        maximo_paginas: int | None = None,
        tamano_pagina: int = TAMANO_PAGINA,
    ) -> list[PaginaDescargada]:
        """Descarga las páginas y devuelve su contenido con la huella de cada una."""


class AlmacenXMLLote(Protocol):
    """Contrato del almacén del XML del lote."""

    async def guardar_lote(self, lote_id: UUID, documento: str) -> None:
        """Valida el documento contra su XSD y lo guarda."""


@dataclass(frozen=True, slots=True)
class ArtefactosLote:
    """Rutas de todos los ficheros de un lote dentro del almacenamiento."""

    carpeta: Path

    @classmethod
    def para(cls, raiz: Path, lote_id: UUID) -> ArtefactosLote:
        """Calcula la carpeta del lote a partir del directorio de almacenamiento."""
        return cls(carpeta=raiz / SUBDIRECTORIO / str(lote_id))

    @property
    def paginas(self) -> Path:
        """Directorio con el JSON original de cada página."""
        return self.carpeta / "paginas"

    @property
    def csv_tecnico(self) -> Path:
        """CSV técnico del lote."""
        return self.carpeta / "personajes.csv"

    @property
    def csv_publico(self) -> Path:
        """CSV público de cinco columnas."""
        return self.carpeta / "personajes-publico.csv"

    @property
    def rechazos(self) -> Path:
        """CSV con los registros descartados y su motivo."""
        return self.carpeta / "rechazos.csv"

    @property
    def xml(self) -> Path:
        """Copia en disco del XML enviado a BaseX."""
        return self.carpeta / "lote.xml"

    @property
    def binario(self) -> Path:
        """Binario versionado y firmado del lote."""
        return self.carpeta / "lote.anubin"


@dataclass(frozen=True, slots=True)
class ResultadoImportacion:
    """Resumen de un lote confirmado."""

    lote: Lote
    personajes: tuple[PersonajeImportado, ...]
    rechazos: tuple[Rechazo, ...]
    artefactos: ArtefactosLote


class ServicioImportacion:
    """Ejecuta el flujo completo de importación y registra su estado."""

    def __init__(
        self,
        configuracion: Configuracion,
        cliente: ClienteOrigen,
        repositorio: RepositorioImportacion,
        almacen: AlmacenXMLLote,
        operaciones: RepositorioOperaciones | None = None,
    ) -> None:
        self._directorio = configuracion.directorio_almacenamiento
        self._clave_hmac = configuracion.clave_hmac.get_secret_value()
        self._cliente = cliente
        self._repositorio = repositorio
        self._almacen = almacen
        self._operaciones = operaciones

    async def importar(
        self,
        *,
        maximo_paginas: int | None = None,
        tamano_pagina: int = TAMANO_PAGINA,
    ) -> ResultadoImportacion:
        """Ejecuta la importación completa y devuelve el lote confirmado."""
        if not self._clave_hmac.strip():
            raise BinarioLoteError(
                "Falta CLAVE_HMAC: sin clave de firma no se puede acreditar el lote."
            )

        activo = await self._repositorio.lote_activo()
        if activo is not None:
            raise ConflictoDatosException(f"Ya hay un lote de importación en curso ({activo.id}).")

        lote = Lote(id=uuid4(), origen=ORIGEN)
        artefactos = ArtefactosLote.para(self._directorio, lote.id)
        lote = await self._repositorio.crear_lote(lote)
        operacion_id = uuid4() if self._operaciones is not None else None
        if operacion_id is not None and self._operaciones is not None:
            await self._operaciones.registrar(
                OperacionPendiente(
                    operacion_id=operacion_id,
                    lote_id=lote.id,
                    fase="CSV",
                    datos_operacion={"origen": ORIGEN},
                )
            )

        try:
            resultado = await self._ejecutar(
                lote, artefactos, maximo_paginas, tamano_pagina, operacion_id
            )
            if operacion_id is not None and self._operaciones is not None:
                await self._operaciones.actualizar(operacion_id, estado="COMPLETADO")
            return resultado
        except Exception as exc:
            await self._anotar_fallo(lote.id, exc)
            if operacion_id is not None and self._operaciones is not None:
                with contextlib.suppress(AnuarioException):
                    await self._operaciones.actualizar(
                        operacion_id,
                        estado="FALLIDO",
                        intentos=1,
                        ultimo_error=f"{type(exc).__name__}: {exc}"[:500],
                    )
            raise

    async def _avanzar_fase(self, operacion_id: UUID | None, fase: str) -> None:
        """Anota en la operación pendiente la nueva fase antes de escribirla."""
        if operacion_id is not None and self._operaciones is not None:
            await self._operaciones.actualizar(operacion_id, fase=fase, estado="PENDIENTE")

    async def _ejecutar(
        self,
        lote: Lote,
        artefactos: ArtefactosLote,
        maximo_paginas: int | None,
        tamano_pagina: int,
        operacion_id: UUID | None = None,
    ) -> ResultadoImportacion:
        """Recorre los pasos del lote en el orden del contrato."""
        paginas = await self._cliente.descargar(
            artefactos.paginas,
            maximo_paginas=maximo_paginas,
            tamano_pagina=tamano_pagina,
        )

        aceptados, rechazos = normalizar(paginas)
        personajes = asignar_identificadores(
            aceptados,
            identificadores=await self._repositorio.mapa_identificadores(aceptados),
            slugs=await self._repositorio.slugs_ocupados(),
        )

        escribir_rechazos(artefactos.rechazos, rechazos)
        huella_csv = escribir_csv_tecnico(artefactos.csv_tecnico, personajes)
        leidos = comprobar_csv_tecnico(artefactos.csv_tecnico, personajes)
        escribir_csv_publico(artefactos.csv_publico, leidos)
        leer_csv_publico(artefactos.csv_publico)

        documento = construir_xml(lote, leidos)
        escribir_atomico(artefactos.xml, documento.encode("utf-8"))
        await self._avanzar_fase(operacion_id, "BASEX")
        await self._almacen.guardar_lote(lote.id, documento)
        huella_xml = huella_texto(documento)

        await self._avanzar_fase(operacion_id, "BINARIO")
        _, huella_binario = escribir_binario(
            artefactos.binario, leidos, self._clave_hmac, lote=lote
        )
        ruta_binario = artefactos.binario.relative_to(self._directorio).as_posix()

        recuento = RecuentoLote(
            paginas=len(paginas),
            registros=sum(pagina.registros for pagina in paginas),
            aceptados=len(leidos),
            rechazados=len(rechazos),
        )
        confirmado = replace(
            lote,
            estado="completado",
            recuento=recuento,
            huella_paginas=huella_paginas((pagina.numero, pagina.huella) for pagina in paginas),
            huella_csv=huella_csv,
            huella_xml=huella_xml,
            huella_binario=huella_binario,
            ruta_binario=ruta_binario,
            confirmado_en=datetime.now(UTC),
        )
        logger.info(
            "Lote %s: %s páginas, %s registros, %s aceptados y %s rechazados",
            confirmado.id,
            recuento.paginas,
            recuento.registros,
            recuento.aceptados,
            recuento.rechazados,
        )

        await self._avanzar_fase(operacion_id, "POSTGRESQL")
        await self._repositorio.confirmar_lote(confirmado, paginas, leidos)
        return ResultadoImportacion(
            lote=confirmado,
            personajes=tuple(leidos),
            rechazos=tuple(rechazos),
            artefactos=artefactos,
        )

    async def _anotar_fallo(self, lote_id: UUID, error: Exception) -> None:
        """Marca el lote como fallido sin ocultar el error original."""
        motivo = f"{type(error).__name__}: {error}".strip()[:500] or type(error).__name__
        logger.error("Importación fallida (%s): %s", lote_id, motivo)
        with contextlib.suppress(AnuarioException):
            await self._repositorio.marcar_fallido(lote_id, motivo)


def construir_servicio_importacion(configuracion: Configuracion) -> ServicioImportacion:
    """Crea el servicio con el origen, el repositorio y el almacén reales."""
    return ServicioImportacion(
        configuracion,
        cliente=ClientePotterDB(configuracion),
        repositorio=RepositorioImportacionPostgreSQL(configuracion),
        almacen=AlmacenXMLLoteBaseX(AdaptadorBaseX(configuracion)),
        operaciones=RepositorioOperacionesPostgreSQL(configuracion),
    )
