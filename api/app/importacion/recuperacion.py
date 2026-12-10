"""Reanudación de un lote desde sus artefactos y conciliación de almacenes (R3-25).

Un lote puede quedarse `en_curso` si el proceso muere entre la firma del binario
y la transacción de PostgreSQL. Sus artefactos siguen en disco, así que se
reanuda sin volver a consultar PotterDB:

1. Se verifica la firma, la versión, el lote y el recuento del binario **antes**
   de leer el XML. Un binario de otro lote o alterado se rechaza aquí.
2. Se coteja el XML firmado con su copia en disco y con el CSV técnico: mismo
   lote, mismo recuento y mismas huellas por ficha.
3. Se reconstruyen las páginas desde `paginas/pagina-00N.json`, con su huella.
4. Se vuelve a guardar el XML en BaseX (validado contra el XSD) y se aplica el
   `upsert` de PostgreSQL con el mismo `confirmar_lote` de la importación.

El `upsert` por `fuente_id` y el `db:put` por ruta hacen los pasos idempotentes:
reanudar dos veces no duplica fichas ni documentos.
"""

from __future__ import annotations

import json
import logging
from dataclasses import dataclass, replace
from datetime import UTC, datetime
from uuid import UUID
from xml.etree import ElementTree as ET

from app.core.config import Configuracion
from app.core.exceptions import PersistenciaException
from app.db.basex import AdaptadorBaseX
from app.importacion.binario import BinarioLoteError, verificar_lote
from app.importacion.csv_lote import leer_csv_tecnico, leer_rechazos
from app.importacion.huellas import huella_bytes, huella_paginas, huella_texto
from app.importacion.xml_lote import leer_cabecera
from app.models.sincronizacion import (
    Lote,
    PaginaDescargada,
    PersonajeImportado,
    RecuentoLote,
)
from app.repositories.importacion import (
    AlmacenXMLLote,
    AlmacenXMLLoteBaseX,
    RepositorioImportacion,
    RepositorioImportacionPostgreSQL,
)
from app.services.importacion import ArtefactosLote

logger = logging.getLogger(__name__)


class LoteNoRecuperableError(PersistenciaException):
    """Los artefactos del lote no permiten reanudarlo con garantías."""

    mensaje_por_defecto = "El lote no se puede recuperar con sus artefactos."


@dataclass(frozen=True, slots=True)
class InformeRecuperacion:
    """Resultado de reanudar un lote: el lote final y sus fichas."""

    lote: Lote
    personajes: tuple[PersonajeImportado, ...]
    reanudado: bool


@dataclass(frozen=True, slots=True)
class InformeConciliacion:
    """Diferencia entre las fichas del lote y las de PostgreSQL y BaseX."""

    lote_id: UUID
    fichas: int
    faltan_en_postgresql: tuple[UUID, ...] = ()
    sobran_en_postgresql: tuple[UUID, ...] = ()
    xml_en_basex: bool = False

    @property
    def conciliado(self) -> bool:
        """Indica si los tres almacenes cuentan lo mismo."""
        return not self.faltan_en_postgresql and not self.sobran_en_postgresql and self.xml_en_basex


class ServicioRecuperacion:
    """Reanuda un lote `en_curso` sin red y concilia sus almacenes."""

    def __init__(
        self,
        configuracion: Configuracion,
        repositorio: RepositorioImportacion,
        almacen: AlmacenXMLLote,
    ) -> None:
        self._directorio = configuracion.directorio_almacenamiento
        self._clave_hmac = configuracion.clave_hmac.get_secret_value()
        self._repositorio = repositorio
        self._almacen = almacen

    async def reanudar(self, lote_id: UUID) -> InformeRecuperacion:
        """Completa un lote desde sus artefactos o devuelve el ya confirmado."""
        lote = await self._lote(lote_id)
        artefactos = ArtefactosLote.para(self._directorio, lote_id)
        personajes = self._leer_fichas(lote_id, artefactos)

        if lote.estado == "completado":
            logger.info("El lote %s ya estaba completado", lote_id)
            return InformeRecuperacion(lote=lote, personajes=tuple(personajes), reanudado=False)
        if lote.estado != "en_curso":
            raise LoteNoRecuperableError(
                f"El lote {lote_id} está {lote.estado}: no se reanuda, se lanza otro."
            )

        paginas = self._paginas(artefactos)
        rechazos = leer_rechazos(artefactos.rechazos)
        recuento = RecuentoLote(
            paginas=len(paginas),
            registros=sum(pagina.registros for pagina in paginas),
            aceptados=len(personajes),
            rechazados=len(rechazos),
        )
        self._comprobar_recuento(lote_id, recuento)

        contenido_binario = artefactos.binario.read_bytes()
        confirmado = replace(
            lote,
            estado="completado",
            recuento=recuento,
            huella_paginas=huella_paginas((pagina.numero, pagina.huella) for pagina in paginas),
            huella_csv=huella_bytes(artefactos.csv_tecnico.read_bytes()),
            huella_xml=huella_texto(artefactos.xml.read_text(encoding="utf-8")),
            huella_binario=huella_bytes(contenido_binario),
            ruta_binario=artefactos.binario.relative_to(self._directorio).as_posix(),
            detalle=None,
            confirmado_en=datetime.now(UTC),
        )

        await self._almacen.guardar_lote(lote_id, artefactos.xml.read_text(encoding="utf-8"))
        await self._repositorio.confirmar_lote(confirmado, paginas, personajes)
        logger.info(
            "Lote %s reanudado: %s páginas, %s aceptados y %s rechazados",
            lote_id,
            recuento.paginas,
            recuento.aceptados,
            recuento.rechazados,
        )
        return InformeRecuperacion(lote=confirmado, personajes=tuple(personajes), reanudado=True)

    async def reconciliar(self, lote_id: UUID) -> InformeConciliacion:
        """Coteja por UUID las fichas del CSV con PostgreSQL y con BaseX."""
        await self._lote(lote_id)
        artefactos = ArtefactosLote.para(self._directorio, lote_id)
        esperados = {personaje.id for personaje in leer_csv_tecnico(artefactos.csv_tecnico)}
        en_base = await self._repositorio.identificadores_del_lote(lote_id)
        xml_en_basex = await self._almacen.existe_lote(lote_id)
        faltan = tuple(sorted((esperados - en_base), key=str))
        sobran = tuple(sorted((en_base - esperados), key=str))
        return InformeConciliacion(
            lote_id=lote_id,
            fichas=len(esperados),
            faltan_en_postgresql=faltan,
            sobran_en_postgresql=sobran,
            xml_en_basex=xml_en_basex,
        )

    async def _lote(self, lote_id: UUID) -> Lote:
        """Devuelve el lote o el error de recuperación."""
        lote = await self._repositorio.obtener_lote(lote_id)
        if lote is None:
            raise LoteNoRecuperableError(f"No existe el lote {lote_id}.")
        return lote

    def _leer_fichas(self, lote_id: UUID, artefactos: ArtefactosLote) -> list[PersonajeImportado]:
        """Verifica el binario y coteja XML, CSV y copia en disco."""
        for ruta in (artefactos.binario, artefactos.xml, artefactos.csv_tecnico):
            if not ruta.is_file():
                raise LoteNoRecuperableError(
                    f"Falta el artefacto '{ruta.name}' del lote {lote_id}."
                )
        try:
            contenido = artefactos.binario.read_bytes()
            documento, registros = verificar_lote(contenido, self._clave_hmac, lote=lote_id)
        except BinarioLoteError as exc:
            raise LoteNoRecuperableError(exc.mensaje) from exc
        except OSError as exc:
            raise LoteNoRecuperableError(f"No se pudo leer el binario del lote: {exc}.") from exc

        if artefactos.xml.read_text(encoding="utf-8") != documento:
            raise LoteNoRecuperableError(
                "La copia del XML no coincide con el documento firmado del lote."
            )

        try:
            lote_xml, registros_xml = leer_cabecera(documento)
        except (ValueError, ET.ParseError) as exc:
            raise LoteNoRecuperableError(f"El XML del lote no declara su cabecera: {exc}.") from exc
        if lote_xml != lote_id or registros_xml != registros:
            raise LoteNoRecuperableError(
                f"El XML dice ser del lote {lote_xml} con {registros_xml} fichas y el "
                f"binario firma el lote {lote_id} con {registros}."
            )

        personajes = leer_csv_tecnico(artefactos.csv_tecnico)
        declaradas = self._huellas_xml(documento)
        escritas = {personaje.id: personaje.huella for personaje in personajes}
        if len(personajes) != registros or declaradas != escritas:
            raise LoteNoRecuperableError(
                "El CSV técnico no coincide con las fichas firmadas del lote."
            )
        return personajes

    @staticmethod
    def _huellas_xml(documento: str) -> dict[UUID | None, str | None]:
        """Devuelve el UUID y la huella de cada ficha del XML firmado."""
        raiz = ET.fromstring(documento)
        return {UUID(nodo.get("id", "")): nodo.get("huella") for nodo in raiz.findall("personaje")}

    def _paginas(self, artefactos: ArtefactosLote) -> list[PaginaDescargada]:
        """Reconstruye las páginas descargadas desde el JSON original en disco."""
        if not artefactos.paginas.is_dir():
            raise LoteNoRecuperableError(
                f"El lote no tiene el directorio de páginas: {artefactos.paginas}."
            )
        paginas: list[PaginaDescargada] = []
        for ruta in sorted(artefactos.paginas.glob("pagina-*.json")):
            try:
                numero = int(ruta.stem.rsplit("-", 1)[1])
                contenido = json.loads(ruta.read_bytes())
            except (IndexError, ValueError, OSError) as exc:
                raise LoteNoRecuperableError(
                    f"El JSON de la página '{ruta.name}' no se puede leer: {exc}."
                ) from exc
            if numero < 1 or not isinstance(contenido, dict):
                raise LoteNoRecuperableError(
                    f"El JSON de la página '{ruta.name}' no tiene el formato esperado."
                )
            datos = contenido.get("data") or []
            enlaces = contenido.get("links") or {}
            paginas.append(
                PaginaDescargada(
                    numero=numero,
                    url=str(enlaces.get("self") or ruta.name),
                    registros=len(datos),
                    huella=huella_bytes(ruta.read_bytes()),
                    contenido=contenido,
                )
            )
        if not paginas:
            raise LoteNoRecuperableError("El lote no tiene ninguna página descargada.")
        return paginas

    @staticmethod
    def _comprobar_recuento(lote_id: UUID, recuento: RecuentoLote) -> None:
        """Comprueba que aceptados y rechazados suman los registros de las páginas."""
        if recuento.aceptados + recuento.rechazados != recuento.registros:
            raise LoteNoRecuperableError(
                f"Los artefactos del lote {lote_id} no cuadran: "
                f"{recuento.aceptados} fichas y {recuento.rechazados} rechazos "
                f"frente a {recuento.registros} registros descargados."
            )


def construir_servicio_recuperacion(configuracion: Configuracion) -> ServicioRecuperacion:
    """Crea el servicio con PostgreSQL y BaseX reales y el almacén configurado."""
    return ServicioRecuperacion(
        configuracion,
        repositorio=RepositorioImportacionPostgreSQL(configuracion),
        almacen=AlmacenXMLLoteBaseX(AdaptadorBaseX(configuracion)),
    )


__all__ = [
    "InformeConciliacion",
    "InformeRecuperacion",
    "LoteNoRecuperableError",
    "ServicioRecuperacion",
    "construir_servicio_recuperacion",
]
