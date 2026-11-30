"""Apertura de conexiones psycopg con la configuración de la API."""

from __future__ import annotations

import psycopg

from app.core.config import Configuracion


def abrir_conexion(configuracion: Configuracion) -> psycopg.Connection:
    """Abre una conexión síncrona con PostgreSQL usando la configuración activa.

    La usan los procesos de mantenimiento (migraciones, pruebas de integración),
    que no forman parte del bucle asíncrono de la API.
    """
    return psycopg.connect(
        **configuracion.parametros_postgres,
        connect_timeout=int(configuracion.postgres_timeout),
    )
