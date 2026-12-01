"""Repositorio de complementos mágicos sobre BaseX.

El servicio de personajes depende del protocolo, no del adaptador REST. Así el
acceso a BaseX queda encapsulado y puede sustituirse por un doble en las
pruebas unitarias y de contrato, y la coordinación transaccional de R3-21 tiene
un único punto donde añadirse.
"""

from __future__ import annotations

from typing import Protocol
from uuid import UUID

from app.db.basex import AdaptadorBaseX
from app.xml.complemento import CambiosComplemento, ComplementoXML


class RepositorioComplementos(Protocol):
    """Contrato inyectable del almacén XML de complementos."""

    async def existe(self, identificador: UUID) -> bool:
        """Indica si el personaje tiene complemento."""

    async def obtener(self, identificador: UUID) -> ComplementoXML:
        """Devuelve el complemento o lanza `ComplementoXMLNoEncontradoException`."""

    async def crear(
        self,
        identificador: UUID,
        *,
        patronus: str,
        historia: str,
        varitas: tuple[str, ...] = (),
        operacion: UUID | None = None,
    ) -> ComplementoXML:
        """Crea el complemento con revisión 1."""

    async def actualizar(
        self,
        identificador: UUID,
        cambios: CambiosComplemento,
        *,
        operacion: UUID | None = None,
        revision_esperada: int | None = None,
    ) -> ComplementoXML:
        """Modifica el complemento y aumenta su revisión."""

    async def eliminar(self, identificador: UUID) -> None:
        """Da de baja el complemento."""


class RepositorioComplementosBaseX:
    """Implementación que delega en el adaptador REST ya probado en R3-05."""

    def __init__(self, adaptador: AdaptadorBaseX) -> None:
        self._adaptador = adaptador

    async def existe(self, identificador: UUID) -> bool:
        """Delega la comprobación de existencia en el adaptador."""
        return await self._adaptador.existe(identificador)

    async def obtener(self, identificador: UUID) -> ComplementoXML:
        """Delega la lectura del complemento en el adaptador."""
        return await self._adaptador.obtener(identificador)

    async def crear(
        self,
        identificador: UUID,
        *,
        patronus: str,
        historia: str,
        varitas: tuple[str, ...] = (),
        operacion: UUID | None = None,
    ) -> ComplementoXML:
        """Delega la creación validada contra el XSD."""
        return await self._adaptador.crear(
            identificador,
            patronus=patronus,
            historia=historia,
            varitas=varitas,
            operacion=operacion,
        )

    async def actualizar(
        self,
        identificador: UUID,
        cambios: CambiosComplemento,
        *,
        operacion: UUID | None = None,
        revision_esperada: int | None = None,
    ) -> ComplementoXML:
        """Delega la modificación con XQuery Update."""
        return await self._adaptador.actualizar(
            identificador,
            cambios,
            operacion=operacion,
            revision_esperada=revision_esperada,
        )

    async def eliminar(self, identificador: UUID) -> None:
        """Delega la baja del documento XML."""
        await self._adaptador.eliminar(identificador)
