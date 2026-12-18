"""Acceso a BaseX a través de su API REST: adaptador de complementos XML.

BaseX guarda exclusivamente los complementos mágicos de cada personaje
(patronus, varitas e historia ampliada). Cada documento se llama `<uuid>.xml`
y reutiliza el identificador interno de PostgreSQL.

Todas las consultas viajan en el sobre `<query>` de la API REST con variables
externas: los valores nunca se concatenan dentro del XQuery. Las escrituras
validan el documento contra el XSD en la misma consulta que lo guarda, de modo
que un documento inválido nunca llega a BaseX.
"""

from __future__ import annotations

import asyncio
import logging
import re
from collections.abc import AsyncIterator, Mapping
from contextlib import asynccontextmanager
from uuid import UUID, uuid4
from xml.etree import ElementTree as ET

import httpx

from app.core.config import Configuracion
from app.core.exceptions import (
    ComplementoXMLNoEncontradoException,
    ConflictoDatosException,
    DatosInvalidosException,
    DocumentoXMLInvalidoException,
    PersistenciaException,
    ServicioNoDisponibleException,
)
from app.xml.complemento import CambiosComplemento, ComplementoXML, serializar_varitas
from app.xml.esquema import leer_esquema

logger = logging.getLogger(__name__)

NAMESPACIO_REST = "basex.org/rest"
CABECERAS_ENVOLTORIO = {"Content-Type": "application/xml"}
SEGUNDOS_ENTRE_REINTENTOS = 0.1

_IMPORTAR_VALIDACION = 'import module namespace validate = "http://basex.org/modules/validate"; '

# Prefijo de los errores propios que el adaptador traduce a excepciones del dominio.
_NAMESPACIO_ERRORES = 'declare namespace anuario = "urn:anuario:errores"; '

_CONSULTA_EXISTE_BASE = "declare variable $bd external; db:exists($bd)"

_CONSULTA_EXISTE_DOCUMENTO = (
    'declare variable $bd external; declare variable $id external; db:exists($bd, $id || ".xml")'
)

_CONSULTA_EXISTE_RUTA = (
    "declare variable $bd external; declare variable $ruta external; db:exists($bd, $ruta)"
)

_CONSULTA_OBTENER = (
    "declare variable $bd external; "
    "declare variable $id external; "
    'db:get($bd, $id || ".xml")/personaje'
)

_CONSULTA_ELIMINAR = (
    'declare variable $bd external; declare variable $id external; db:delete($bd, $id || ".xml")'
)

_CONSULTA_VALIDAR = (
    _IMPORTAR_VALIDACION
    + "declare variable $doc external; "
    + "declare variable $esquema external; "
    + "validate:xsd(parse-xml($doc), parse-xml($esquema))"
)

_CONSULTA_GUARDAR = (
    _IMPORTAR_VALIDACION
    + "declare variable $bd external; "
    + "declare variable $ruta external; "
    + "declare variable $doc external; "
    + "declare variable $esquema external; "
    + "let $nuevo := parse-xml($doc) "
    + "let $validado := validate:xsd($nuevo, parse-xml($esquema)) "
    + "return db:put($bd, $nuevo, $ruta)"
)

_PATRON_DIAGNOSTICO = re.compile(r"cvc-[\w.-]+: .+", re.DOTALL)


def _consulta_actualizacion(clausulas: list[str]) -> str:
    """Compone el XQuery Update con las cláusulas fijas de cada campo cambiado.

    Las cláusulas son constantes del código; los valores viajan siempre como
    variables externas. La revisión se compara y se escribe en la misma
    consulta, así que dos clientes no pueden sobrescribirse entre la lectura y
    la escritura.
    """
    modificaciones = [
        "replace value of node $c/personaje/@revision with xs:integer($revision)",
        "replace value of node $c/personaje/@operacion with $operacion",
        *clausulas,
    ]
    return (
        _IMPORTAR_VALIDACION
        + _NAMESPACIO_ERRORES
        + "declare variable $bd external; "
        + "declare variable $id external; "
        + "declare variable $esquema external; "
        + "declare variable $revision external; "
        + "declare variable $operacion external; "
        + "declare variable $revision_esperada external; "
        + "declare variable $patronus external; "
        + "declare variable $varitas external; "
        + "declare variable $historia external; "
        + 'let $documento := db:get($bd, $id || ".xml") '
        + "return if (empty($documento)) "
        + "then error(xs:QName('anuario:sin-documento'), 'COMPLEMENTO_INEXISTENTE') "
        + "else if (xs:integer($documento/personaje/@revision) ne xs:integer($revision_esperada)) "
        + "then error(xs:QName('anuario:revision'), 'COMPLEMENTO_REVISION_DESACTUALIZADA') "
        + "else ( "
        + "let $nuevo := copy $c := $documento modify ("
        + ", ".join(modificaciones)
        + ") return $c "
        + "let $validado := validate:xsd($nuevo, parse-xml($esquema)) "
        + 'return db:put($bd, $nuevo, $id || ".xml") )'
    )


_CONSULTA_CREAR = (
    _IMPORTAR_VALIDACION
    + _NAMESPACIO_ERRORES
    + "declare variable $bd external; "
    + "declare variable $ruta external; "
    + "declare variable $doc external; "
    + "declare variable $esquema external; "
    + "if (db:exists($bd, $ruta)) "
    + "then error(xs:QName('anuario:duplicado'), 'COMPLEMENTO_DUPLICADO') "
    + "else ( let $nuevo := parse-xml($doc) "
    + "let $validado := validate:xsd($nuevo, parse-xml($esquema)) "
    + "return db:put($bd, $nuevo, $ruta) )"
)


def _diagnostico(texto: str) -> str:
    """Extrae el diagnóstico del validador XSD del error completo de BaseX."""
    coincidencia = _PATRON_DIAGNOSTICO.search(texto)
    detalle = coincidencia.group(0) if coincidencia else texto
    return " ".join(detalle.split())[:500]


class AdaptadorBaseX:
    """Adaptador de almacenamiento y consultas de complementos en BaseX."""

    def __init__(self, configuracion: Configuracion, *, esquema: str | None = None) -> None:
        self._url = configuracion.basex_url
        self._autenticacion = httpx.BasicAuth(
            configuracion.basex_usuario, configuracion.basex_contrasena.get_secret_value()
        )
        self._bd = configuracion.basex_bd
        self._timeout = configuracion.basex_timeout
        self._reintentos = configuracion.basex_reintentos
        self._esquema = leer_esquema() if esquema is None else esquema

    @property
    def base(self) -> str:
        """Nombre de la base XML configurada."""
        return self._bd

    @asynccontextmanager
    async def _cliente(self) -> AsyncIterator[httpx.AsyncClient]:
        async with httpx.AsyncClient(
            base_url=self._url, auth=self._autenticacion, timeout=self._timeout
        ) as cliente:
            yield cliente

    def _ruta(self, contexto: bool = True) -> str:
        """Ruta REST de la base; sin contexto apunta a la raíz del servidor."""
        return f"/{self._bd}" if contexto else "/"

    async def _peticion(
        self,
        metodo: str,
        ruta: str,
        *,
        contenido: bytes | None = None,
        cabeceras: dict[str, str] | None = None,
    ) -> httpx.Response:
        """Ejecuta la petición HTTP con reintentos ante fallos de transporte."""
        ultimo_error: httpx.TransportError | None = None
        for intento in range(self._reintentos + 1):
            try:
                async with self._cliente() as cliente:
                    return await cliente.request(metodo, ruta, content=contenido, headers=cabeceras)
            except httpx.TransportError as exc:
                ultimo_error = exc
                logger.warning(
                    "Fallo de transporte con BaseX (%s de %s): %s",
                    intento + 1,
                    self._reintentos + 1,
                    type(exc).__name__,
                )
                if intento < self._reintentos:
                    await asyncio.sleep(SEGUNDOS_ENTRE_REINTENTOS * (intento + 1))
        raise ServicioNoDisponibleException("No se pudo conectar con BaseX.") from ultimo_error

    @staticmethod
    def _sobre(consulta: str, variables: Mapping[str, str]) -> bytes:
        """Construye el sobre XML con la consulta y sus variables externas."""
        raiz = ET.Element("query", {"xmlns": NAMESPACIO_REST})
        ET.SubElement(raiz, "text").text = consulta
        for nombre, valor in variables.items():
            ET.SubElement(raiz, "variable", {"name": nombre, "value": valor})
        return ET.tostring(raiz, encoding="utf-8")

    @staticmethod
    def _comprobar(respuesta: httpx.Response) -> None:
        """Traduce la respuesta de BaseX a las excepciones del dominio."""
        if respuesta.is_success:
            return

        detalle = respuesta.text.strip()
        if "validate:error" in detalle or "cvc-" in detalle:
            raise DocumentoXMLInvalidoException(
                "El documento XML no cumple el esquema XSD: " + _diagnostico(detalle)
            )
        if "COMPLEMENTO_REVISION_DESACTUALIZADA" in detalle:
            raise ConflictoDatosException(
                "El complemento ha cambiado desde la revisión indicada en If-Match."
            )
        if "COMPLEMENTO_DUPLICADO" in detalle:
            raise ConflictoDatosException("Ya existe un complemento XML para ese personaje.")
        if "COMPLEMENTO_INEXISTENTE" in detalle:
            raise ComplementoXMLNoEncontradoException(
                "El complemento XML del personaje ya no existe."
            )
        if respuesta.status_code == httpx.codes.UNAUTHORIZED:
            raise ServicioNoDisponibleException("BaseX rechazó las credenciales configuradas.")
        logger.warning("BaseX respondió HTTP %s: %s", respuesta.status_code, detalle[:300])
        raise PersistenciaException("BaseX no pudo completar la operación solicitada.")

    async def _consultar(
        self, consulta: str, variables: Mapping[str, str], *, contexto: bool = True
    ) -> str:
        """Ejecuta una consulta parametrizada y devuelve la respuesta serializada."""
        respuesta = await self._peticion(
            "POST",
            self._ruta(contexto),
            contenido=self._sobre(consulta, variables),
            cabeceras=CABECERAS_ENVOLTORIO,
        )
        self._comprobar(respuesta)
        return respuesta.text

    async def asegurar_base(self) -> None:
        """Crea la base XML si todavía no existe."""
        existe = await self._consultar(_CONSULTA_EXISTE_BASE, {"bd": self._bd}, contexto=False)
        if existe.strip() == "true":
            return
        respuesta = await self._peticion("PUT", self._ruta())
        self._comprobar(respuesta)
        logger.info("Base XML '%s' creada", self._bd)

    async def eliminar_base(self) -> None:
        """Elimina la base completa; operación de mantenimiento y pruebas."""
        respuesta = await self._peticion("DELETE", self._ruta())
        if respuesta.status_code == httpx.codes.NOT_FOUND:
            return
        self._comprobar(respuesta)

    async def existe(self, identificador: UUID | str) -> bool:
        """Comprueba si el personaje tiene complemento XML."""
        documento = str(UUID(str(identificador)))
        # Sin contexto: `db:exists` responde `false` aunque la base no exista.
        respuesta = await self._consultar(
            _CONSULTA_EXISTE_DOCUMENTO, {"bd": self._bd, "id": documento}, contexto=False
        )
        return respuesta.strip() == "true"

    async def existe_ruta(self, ruta: str) -> bool:
        """Comprueba si existe un documento en una ruta concreta de la base."""
        respuesta = await self._consultar(
            _CONSULTA_EXISTE_RUTA, {"bd": self._bd, "ruta": ruta}, contexto=False
        )
        return respuesta.strip() == "true"

    async def obtener(self, identificador: UUID | str) -> ComplementoXML:
        """Devuelve el complemento del personaje consultado por UUID."""
        documento = str(UUID(str(identificador)))
        # Sin contexto: `db:get` devuelve vacío si la base o el documento faltan.
        respuesta = await self._consultar(
            _CONSULTA_OBTENER, {"bd": self._bd, "id": documento}, contexto=False
        )
        if not respuesta.strip():
            raise ComplementoXMLNoEncontradoException(
                f"No existe complemento XML para el personaje {documento}."
            )
        return ComplementoXML.desde_xml(respuesta)

    async def crear(
        self,
        identificador: UUID | str,
        *,
        patronus: str,
        historia: str,
        varitas: tuple[str, ...] = (),
        operacion: UUID | str | None = None,
    ) -> ComplementoXML:
        """Crea el complemento del personaje con revisión 1."""
        complemento = ComplementoXML(
            id=UUID(str(identificador)),
            patronus=patronus,
            historia=historia,
            varitas=varitas,
            revision=1,
            operacion=UUID(str(operacion)) if operacion is not None else uuid4(),
        )
        await self._consultar(
            _CONSULTA_CREAR,
            {
                "bd": self._bd,
                "ruta": f"{complemento.id}.xml",
                "doc": complemento.a_xml(),
                "esquema": self._esquema,
            },
        )
        return complemento

    async def actualizar(
        self,
        identificador: UUID | str,
        cambios: CambiosComplemento,
        *,
        operacion: UUID | str | None = None,
        revision_esperada: int | None = None,
    ) -> ComplementoXML:
        """Modifica los campos indicados y aumenta la revisión del documento."""
        if cambios.vacio:
            raise DatosInvalidosException(
                "No se ha indicado ningún campo del complemento que actualizar."
            )

        actual = await self.obtener(identificador)

        nuevo = ComplementoXML(
            id=actual.id,
            patronus=actual.patronus if cambios.patronus is None else cambios.patronus,
            historia=actual.historia if cambios.historia is None else cambios.historia,
            varitas=actual.varitas if cambios.varitas is None else cambios.varitas,
            revision=actual.revision + 1,
            operacion=UUID(str(operacion)) if operacion is not None else uuid4(),
        )

        clausulas: list[str] = []
        if cambios.patronus is not None:
            clausulas.append("replace value of node $c/personaje/patronus with $patronus")
        if cambios.varitas is not None:
            clausulas.append("replace node $c/personaje/varitas with parse-xml($varitas)/varitas")
        if cambios.historia is not None:
            clausulas.append("replace value of node $c/personaje/historia with $historia")

        await self._consultar(
            _consulta_actualizacion(clausulas),
            {
                "bd": self._bd,
                "id": str(nuevo.id),
                "esquema": self._esquema,
                "revision": str(nuevo.revision),
                "operacion": str(nuevo.operacion),
                "revision_esperada": str(
                    actual.revision if revision_esperada is None else revision_esperada
                ),
                "patronus": nuevo.patronus,
                "varitas": serializar_varitas(nuevo.varitas),
                "historia": nuevo.historia,
            },
        )
        return nuevo

    async def eliminar(self, identificador: UUID | str) -> None:
        """Da de baja el complemento XML del personaje."""
        actual = await self.obtener(identificador)
        await self._consultar(_CONSULTA_ELIMINAR, {"bd": self._bd, "id": str(actual.id)})

    async def validar_documento(self, documento: str) -> None:
        """Valida un documento contra el XSD sin guardarlo.

        Se comprueba primero que el XML está bien formado para no enviar a BaseX
        un documento que ni siquiera se puede analizar.
        """
        try:
            ET.fromstring(documento)
        except ET.ParseError as exc:
            raise DocumentoXMLInvalidoException(
                f"El documento XML no está bien formado: {exc}."
            ) from exc
        await self._consultar(
            _CONSULTA_VALIDAR, {"doc": documento, "esquema": self._esquema}, contexto=False
        )

    async def guardar_documento_validado(
        self, ruta: str, documento: str, *, esquema: str | None = None
    ) -> None:
        """Valida un documento contra un XSD y lo guarda en la ruta indicada.

        Lo usa la importación para depositar el XML de cada lote en
        `importaciones/<uuid>.xml`: la validación y la escritura viajan en la
        misma consulta, así que un documento inválido nunca llega a la base.
        """
        await self._consultar(
            _CONSULTA_GUARDAR,
            {
                "bd": self._bd,
                "ruta": ruta,
                "doc": documento,
                "esquema": self._esquema if esquema is None else esquema,
            },
        )
