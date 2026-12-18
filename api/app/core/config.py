"""Configuración de la API leída de variables de entorno.

Todas las credenciales se declaran como `SecretStr` para que no aparezcan en
logs ni en la documentación generada.
"""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path
from typing import Literal

from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

from app.models.multimedia import MAXIMO_BYTES_IMAGEN, MAXIMO_BYTES_VIDEO

# Directorio raíz de la API (api/), usado para resolver rutas por defecto.
DIRECTORIO_API = Path(__file__).resolve().parents[2]


class Configuracion(BaseSettings):
    """Parámetros de despliegue de la API."""

    model_config = SettingsConfigDict(
        env_file=DIRECTORIO_API / ".env",
        env_file_encoding="utf-8",
        case_sensitive=False,
        extra="ignore",
    )

    # Aplicación
    entorno: str = "desarrollo"
    nivel_log: Literal["DEBUG", "INFO", "WARNING", "ERROR", "CRITICAL"] = "INFO"
    # Logs: además de la terminal, se guarda un archivo con rotación.
    log_archivo: Path = DIRECTORIO_API / "logs" / "api.log"
    log_tamano_maximo_bytes: int = Field(default=5 * 1024 * 1024, gt=0)
    log_copias: int = Field(default=5, ge=0, le=50)

    # Servidor: 0.0.0.0 atiende en todas las interfaces, de modo que la API se ve
    # desde el resto de la red local (/docs, /openapi.json y /api/v1).
    # Para dejar la API solo en este equipo, arrancar con API_HOST=127.0.0.1.
    api_host: str = "0.0.0.0"
    api_puerto: int = Field(default=8000, ge=1, le=65535)

    # PostgreSQL
    postgres_host: str = "localhost"
    postgres_puerto: int = Field(default=5432, ge=1, le=65535)
    postgres_bd: str = "anuario"
    postgres_usuario: str = "anuario"
    postgres_contrasena: SecretStr = SecretStr("anuario")
    postgres_timeout: float = Field(default=3.0, gt=0, le=60)

    # BaseX
    basex_url: str = "http://localhost:8080/rest"
    basex_usuario: str = "admin"
    basex_contrasena: SecretStr = SecretStr("admin")
    basex_bd: str = "anuario"
    basex_timeout: float = Field(default=3.0, gt=0, le=60)
    basex_reintentos: int = Field(default=3, ge=0, le=10)

    # PotterDB
    potterdb_url: str = "https://api.potterdb.com/v1/characters"
    potterdb_timeout: float = Field(default=10.0, gt=0, le=120)
    potterdb_reintentos: int = Field(default=3, ge=0, le=10)

    # URL con la que los clientes ven la API (por ejemplo, un túnel de ngrok).
    # Vacía: se usa la del servidor que atiende la petición.
    url_publica: str = ""

    # Almacenamiento
    directorio_almacenamiento: Path = DIRECTORIO_API / "storage"
    # Límite por tipo de archivo: 25 MiB en imágenes y 50 MiB en vídeos.
    maximo_subida_bytes: int = Field(default=MAXIMO_BYTES_IMAGEN, gt=0)
    maximo_subida_video_bytes: int = Field(default=MAXIMO_BYTES_VIDEO, gt=0)

    # Seguridad: obligatoria a partir de la importación (lotes binarios).
    clave_hmac: SecretStr = SecretStr("")

    @field_validator("log_archivo")
    @classmethod
    def _resolver_log_archivo(cls, valor: Path) -> Path:
        ruta = Path(valor)
        return ruta if ruta.is_absolute() else DIRECTORIO_API / ruta

    @field_validator("basex_url", "potterdb_url")
    @classmethod
    def _validar_url(cls, valor: str) -> str:
        if not valor.startswith(("http://", "https://")):
            raise ValueError("La URL debe comenzar por http:// o https://")
        return valor.rstrip("/")

    @field_validator("url_publica")
    @classmethod
    def _validar_url_publica(cls, valor: str) -> str:
        limpio = valor.strip().rstrip("/")
        if limpio and not limpio.startswith(("http://", "https://")):
            raise ValueError("La URL pública debe comenzar por http:// o https://")
        return limpio

    @property
    def parametros_postgres(self) -> dict[str, object]:
        """Parámetros de conexión que espera psycopg."""
        return {
            "host": self.postgres_host,
            "port": self.postgres_puerto,
            "dbname": self.postgres_bd,
            "user": self.postgres_usuario,
            "password": self.postgres_contrasena.get_secret_value(),
        }


@lru_cache
def obtener_configuracion() -> Configuracion:
    """Devuelve la configuración única del proceso."""
    return Configuracion()
