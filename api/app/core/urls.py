"""URL pública con la que los clientes descargan los medios.

Los clientes (Android, JavaFX) necesitan una URL completa para mostrar una
imagen. `url_base` devuelve la que se configuró en `URL_PUBLICA` —útil detrás
de un túnel o un proxy— y, si no hay ninguna, la del propio servidor tal y como
la ve el cliente.
"""

from __future__ import annotations

from fastapi import Request

from app.core.config import Configuracion


def url_base(peticion: Request) -> str:
    """Devuelve la base pública configurada o la del servidor que atiende."""
    configuracion: Configuracion = peticion.app.state.configuracion
    return configuracion.url_publica or str(peticion.base_url).rstrip("/")
