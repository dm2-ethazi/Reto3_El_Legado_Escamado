"""Doble del servicio de salud para pruebas de contrato."""

from __future__ import annotations

from datetime import UTC, datetime

from app.schemas.health import EstadoServicio, RespuestaSalud


class ServicioSaludFalso:
    """Sustituye a los comprobadores reales sin abrir conexiones."""

    def __init__(self, estado: str = "disponible") -> None:
        self._estado = estado

    async def comprobar(self) -> RespuestaSalud:
        disponible = self._estado == "disponible"
        return RespuestaSalud(
            estado=self._estado,
            version="0.1.0",
            entorno="pruebas",
            marca_tiempo=datetime.now(UTC),
            servicios=[
                EstadoServicio(
                    nombre="postgresql",
                    estado="disponible" if disponible else "no_disponible",
                    detalle=None if disponible else "No se pudo conectar.",
                    latencia_ms=1.0,
                ),
                EstadoServicio(nombre="basex", estado="disponible", latencia_ms=1.0),
            ],
        )
