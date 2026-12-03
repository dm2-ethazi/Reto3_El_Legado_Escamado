"""Jerarquía de excepciones propias del dominio.

Cada excepción declara el código de error del contrato y el estado HTTP que
debe devolver la API. Los manejadores globales traducen estas excepciones al
formato homogéneo de error.
"""

from __future__ import annotations


class AnuarioException(Exception):
    """Excepción base de todos los errores de la API."""

    codigo = "ERROR_INTERNO"
    estado_http = 500
    mensaje_por_defecto = "Se ha producido un error interno."

    def __init__(
        self, mensaje: str | None = None, *, cabeceras: dict[str, str] | None = None
    ) -> None:
        self._mensaje = mensaje or self.mensaje_por_defecto
        self._cabeceras = dict(cabeceras or {})
        super().__init__(self._mensaje)

    @property
    def mensaje(self) -> str:
        """Mensaje apto para el cliente."""
        return self._mensaje

    @property
    def cabeceras(self) -> dict[str, str]:
        """Cabeceras HTTP que deben conservarse en la respuesta."""
        return dict(self._cabeceras)


class DatosInvalidosException(AnuarioException):
    """Los datos recibidos no cumplen las reglas del dominio (400)."""

    codigo = "DATOS_INVALIDOS"
    estado_http = 400
    mensaje_por_defecto = "Los datos enviados no son válidos."


class PersonajeNoEncontradoException(AnuarioException):
    """El personaje solicitado no existe (404)."""

    codigo = "PERSONAJE_NO_ENCONTRADO"
    estado_http = 404
    mensaje_por_defecto = "El personaje solicitado no existe."


class MedioNoEncontradoException(AnuarioException):
    """El medio solicitado no existe (404)."""

    codigo = "MEDIO_NO_ENCONTRADO"
    estado_http = 404
    mensaje_por_defecto = "El medio solicitado no existe."


class ComplementoXMLNoEncontradoException(AnuarioException):
    """El personaje no tiene complemento XML en BaseX (404)."""

    codigo = "COMPLEMENTO_XML_NO_ENCONTRADO"
    estado_http = 404
    mensaje_por_defecto = "El complemento XML del personaje no existe."


class ConflictoDatosException(AnuarioException):
    """Conflicto de versión o de estado de los datos (409)."""

    codigo = "CONFLICTO_DATOS"
    estado_http = 409
    mensaje_por_defecto = "Los datos han cambiado respecto a la versión esperada."


class ArchivoInvalidoException(AnuarioException):
    """El archivo no tiene un formato admitido (415)."""

    codigo = "ARCHIVO_INVALIDO"
    estado_http = 415
    mensaje_por_defecto = "El archivo enviado no tiene un formato válido."


class ArchivoDemasiadoGrandeException(AnuarioException):
    """El archivo supera el tamaño permitido (413)."""

    codigo = "ARCHIVO_DEMASIADO_GRANDE"
    estado_http = 413
    mensaje_por_defecto = "El archivo supera el tamaño permitido."


class VideoDuracionException(AnuarioException):
    """El vídeo supera la duración máxima de 60 segundos (422)."""

    codigo = "VIDEO_DURACION_EXCEDIDA"
    estado_http = 422
    mensaje_por_defecto = "El vídeo no puede superar los 60 segundos."


class FormatoDatosException(AnuarioException):
    """Los datos no respetan el formato esperado (422)."""

    codigo = "FORMATO_DATOS_INVALIDO"
    estado_http = 422
    mensaje_por_defecto = "Los datos no tienen el formato esperado."


class DocumentoXMLInvalidoException(AnuarioException):
    """El documento XML no cumple el esquema XSD (422)."""

    codigo = "DOCUMENTO_XML_INVALIDO"
    estado_http = 422
    mensaje_por_defecto = "El documento XML no cumple el esquema definido."


class APIExternaException(AnuarioException):
    """Un servicio externo, como PotterDB, ha fallado (502)."""

    codigo = "API_EXTERNA_NO_DISPONIBLE"
    estado_http = 502
    mensaje_por_defecto = "Un servicio externo no está disponible."


class ServicioNoDisponibleException(AnuarioException):
    """No puede garantizarse la coherencia de los datos (503)."""

    codigo = "SERVICIO_NO_DISPONIBLE"
    estado_http = 503
    mensaje_por_defecto = "El servicio no está disponible temporalmente."


class PersistenciaException(AnuarioException):
    """Fallo de persistencia controlado (500)."""

    codigo = "ERROR_PERSISTENCIA"
    estado_http = 500
    mensaje_por_defecto = "No se han podido persistir los datos."
