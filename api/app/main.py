"""Punto de entrada de la API del Anuario Digital de Hogwarts."""

from __future__ import annotations

import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.core.config import Configuracion, obtener_configuracion
from app.core.handlers import registrar_manejadores_excepciones
from app.core.logging import configurar_logging
from app.middleware.request_id import MiddlewareIdentificadorPeticion
from app.routers import exportaciones, health, importaciones, multimedia, personajes
from app.services.health import construir_servicio_salud
from app.services.importacion import construir_servicio_importacion
from app.services.multimedia import construir_servicio_multimedia
from app.services.personajes import construir_servicio_personajes

TITULO = "Anuario Digital de Hogwarts — API"
VERSION = "0.1.0"
DESCRIPCION = """
API REST del Reto 03 (equipo El Legado Escamado), núcleo común de las
aplicaciones JavaFX, Android y Unity.

Todas las rutas funcionales se publican bajo el prefijo `/api/v1`.
Los errores usan un cuerpo homogéneo con `status`, `error`, `message` y
`request_id`, y toda respuesta incluye la cabecera `X-Request-ID`.

### Documentación interactiva

- **Swagger UI** en `/docs`: permite probar cada endpoint desde el navegador.
- **ReDoc** en `/redoc`: lectura del contrato completo en una sola página.
- **Esquema OpenAPI** en `/openapi.json`: fuente que consumen ambas vistas.
"""

PARAMETROS_SWAGGER_UI = {
    "docExpansion": "list",
    "defaultModelsExpandDepth": 1,
    "displayRequestDuration": True,
    "filter": True,
    "persistAuthorization": True,
    "tryItOutEnabled": True,
}


def crear_aplicacion(configuracion: Configuracion | None = None) -> FastAPI:
    """Construye la aplicación FastAPI con configuración, middleware y routers."""
    configuracion_actual = configuracion or obtener_configuracion()
    logger = logging.getLogger("app")

    @asynccontextmanager
    async def ciclo_vida(aplicacion: FastAPI) -> AsyncIterator[None]:
        configurar_logging(
            configuracion_actual.nivel_log,
            archivo=configuracion_actual.log_archivo,
            tamano_maximo_bytes=configuracion_actual.log_tamano_maximo_bytes,
            copias=configuracion_actual.log_copias,
        )
        aplicacion.state.configuracion = configuracion_actual
        aplicacion.state.servicio_salud = construir_servicio_salud(configuracion_actual, VERSION)
        aplicacion.state.servicio_personajes = construir_servicio_personajes(configuracion_actual)
        aplicacion.state.servicio_multimedia = construir_servicio_multimedia(configuracion_actual)
        aplicacion.state.servicio_importacion = construir_servicio_importacion(configuracion_actual)
        logger.info("API iniciada (entorno=%s, versión=%s)", configuracion_actual.entorno, VERSION)
        try:
            yield
        finally:
            logger.info("API detenida")

    aplicacion = FastAPI(
        title=TITULO,
        version=VERSION,
        description=DESCRIPCION,
        lifespan=ciclo_vida,
        docs_url="/docs",
        redoc_url="/redoc",
        openapi_url="/openapi.json",
        swagger_ui_parameters=PARAMETROS_SWAGGER_UI,
        openapi_tags=[
            {
                "name": "Salud",
                "description": "Disponibilidad de la API y de los almacenes de datos.",
            },
            {
                "name": "Personajes",
                "description": "Fichas de personaje, ubicación GPS y complementos mágicos.",
            },
            {
                "name": "Multimedia",
                "description": (
                    "Retrato vigente y galería de imágenes: subida multipart, "
                    "metadatos, revisión y descarga por UUID."
                ),
            },
            {
                "name": "Importación y exportación",
                "description": ("Lote de importación de PotterDB y descarga del CSV simplificado."),
            },
        ],
    )
    aplicacion.add_middleware(MiddlewareIdentificadorPeticion)
    registrar_manejadores_excepciones(aplicacion)
    aplicacion.include_router(health.router, prefix="/api/v1")
    aplicacion.include_router(personajes.router, prefix="/api/v1")
    aplicacion.include_router(multimedia.router, prefix="/api/v1")
    aplicacion.include_router(importaciones.router, prefix="/api/v1")
    aplicacion.include_router(exportaciones.router, prefix="/api/v1")
    return aplicacion


aplicacion = crear_aplicacion()
