"""Aplicación de las migraciones SQL versionadas sobre PostgreSQL.

Las migraciones son los archivos `*.sql` de `api/migraciones/`. Se aplican en
orden de versión (el prefijo numérico del nombre) y cada una se registra en
`migraciones_aplicadas` junto a su suma de control SHA-256.

Una migración ya aplicada cuyo contenido cambie se rechaza: las migraciones son
inmutables y cualquier corrección se añade en un archivo nuevo.
"""

from __future__ import annotations

import hashlib
import logging
import re
from pathlib import Path

import psycopg

from app.core.config import DIRECTORIO_API, Configuracion, obtener_configuracion

logger = logging.getLogger(__name__)

DIRECTORIO_MIGRACIONES = DIRECTORIO_API / "migraciones"

# Bloqueo consultivo de sesión: impide que dos procesos migren a la vez.
CLAVE_BLOQUEO = 730401

_PATRON_NOMBRE = re.compile(r"^(?P<version>\d{3,})_.+\.sql$")

_TABLA_CONTROL = """
CREATE TABLE IF NOT EXISTS migraciones_aplicadas (
    version TEXT PRIMARY KEY,
    nombre TEXT NOT NULL,
    suma_control TEXT NOT NULL,
    aplicada_en TIMESTAMPTZ NOT NULL DEFAULT now()
)
"""


class MigracionError(RuntimeError):
    """Fallo controlado durante la aplicación de migraciones."""


def _suma_control(contenido: bytes) -> str:
    """Calcula la huella del archivo para detectar migraciones alteradas.

    El contenido se normaliza a saltos de línea LF antes de resumirlo: el mismo
    archivo en un clon Windows (CRLF) y en uno Linux (LF) debe producir la misma
    huella, o la migración parecería editada al cambiar de plataforma.
    """
    return hashlib.sha256(contenido.replace(b"\r\n", b"\n")).hexdigest()


def listar_migraciones(
    directorio: Path = DIRECTORIO_MIGRACIONES,
) -> list[tuple[str, str, str, Path]]:
    """Devuelve las migraciones ordenadas como `(versión, nombre, suma, ruta)`."""
    if not directorio.is_dir():
        raise MigracionError(f"No existe el directorio de migraciones: {directorio}")

    migraciones: list[tuple[str, str, str, Path]] = []
    for ruta in sorted(directorio.glob("*.sql")):
        coincidencia = _PATRON_NOMBRE.match(ruta.name)
        if coincidencia is None:
            raise MigracionError(f"Nombre de migración no válido: {ruta.name}")
        migraciones.append(
            (coincidencia["version"], ruta.name, _suma_control(ruta.read_bytes()), ruta)
        )

    if not migraciones:
        raise MigracionError(f"No hay migraciones en {directorio}")

    versiones = [migracion[0] for migracion in migraciones]
    if len(set(versiones)) != len(versiones):
        raise MigracionError("Hay versiones de migración duplicadas")
    return sorted(migraciones, key=lambda migracion: migracion[0])


def aplicar_migraciones(
    configuracion: Configuracion | None = None,
    directorio: Path = DIRECTORIO_MIGRACIONES,
) -> list[str]:
    """Aplica las migraciones pendientes y devuelve sus versiones.

    Cada migración se ejecuta en su propia transacción: si falla, ni el esquema
    ni el registro de control quedan a medias.
    """
    configuracion_actual = configuracion or obtener_configuracion()
    migraciones = listar_migraciones(directorio)
    aplicadas: list[str] = []

    with psycopg.connect(
        **configuracion_actual.parametros_postgres,
        connect_timeout=int(configuracion_actual.postgres_timeout),
    ) as conexion:
        with conexion.transaction(), conexion.cursor() as cursor:
            cursor.execute(_TABLA_CONTROL)
            cursor.execute("SELECT pg_advisory_lock(%s)", (CLAVE_BLOQUEO,))
            cursor.execute("SELECT version, suma_control FROM migraciones_aplicadas")
            registradas = dict(cursor.fetchall())

        for version, nombre, suma, ruta in migraciones:
            if version in registradas:
                if registradas[version] != suma:
                    raise MigracionError(
                        f"La migración {nombre} cambió después de aplicarse; "
                        "crea una migración nueva en lugar de editarla"
                    )
                continue

            with conexion.transaction(), conexion.cursor() as cursor:
                cursor.execute(ruta.read_text(encoding="utf-8"))
                cursor.execute(
                    """
                        INSERT INTO migraciones_aplicadas (version, nombre, suma_control)
                        VALUES (%s, %s, %s)
                        """,
                    (version, nombre, suma),
                )
            logger.info("Migración aplicada: %s", nombre)
            aplicadas.append(version)

    return aplicadas


def main() -> int:
    """Punto de entrada de `python -m app.db.migrador`."""
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")
    try:
        aplicadas = aplicar_migraciones()
    except (MigracionError, psycopg.Error) as exc:
        logger.error("No se pudieron aplicar las migraciones: %s", exc)
        return 1

    if aplicadas:
        logger.info("Migraciones aplicadas: %s", ", ".join(aplicadas))
    else:
        logger.info("La base de datos ya estaba al día")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
