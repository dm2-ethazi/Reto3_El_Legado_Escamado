"""Pruebas de la jerarquía multimedia y sus especializaciones."""

from __future__ import annotations

from datetime import UTC, datetime
from uuid import uuid4

import pytest
from app.core.exceptions import (
    ArchivoDemasiadoGrandeException,
    ArchivoInvalidoException,
    VideoDuracionException,
)
from app.models.multimedia import (
    DURACION_MAXIMA_SEGUNDOS,
    MAXIMO_BYTES_IMAGEN,
    MAXIMO_BYTES_VIDEO,
    Imagen,
    Multimedia,
    Video,
)


def _comun(**cambios: object) -> dict[str, object]:
    datos: dict[str, object] = {
        "personaje_id": uuid4(),
        "ruta": "medios/harry.jpg",
        "mime": "image/jpeg",
        "bytes": 1024,
        "fecha": datetime.now(UTC),
    }
    datos.update(cambios)
    return datos


def _imagen(**cambios: object) -> Imagen:
    return Imagen(**_comun(**cambios))


def _video(**cambios: object) -> Video:
    datos = _comun()
    datos.update({"ruta": "medios/harry.mp4", "mime": "video/mp4"})
    datos.setdefault("duracion_segundos", 60.0)
    datos.update(cambios)
    return Video(**datos)


def test_acepta_imagen_jpg_de_perfil() -> None:
    imagen = _imagen(tipo="perfil")

    imagen.validar()

    assert imagen.tipo == "perfil"


def test_acepta_imagen_png_de_galeria() -> None:
    imagen = _imagen(mime="image/png", ruta="medios/foto.png")

    assert imagen.mime == "image/png"


def test_rechaza_mime_de_imagen_no_admitido() -> None:
    with pytest.raises(ArchivoInvalidoException):
        _imagen(mime="image/gif")


def test_rechaza_tipo_de_imagen_desconocido() -> None:
    with pytest.raises(ArchivoInvalidoException):
        _imagen(tipo="portada")


def test_rechaza_ruta_con_salto_de_directorio() -> None:
    with pytest.raises(ArchivoInvalidoException):
        _imagen(ruta="../secretos/foto.jpg")


def test_rechaza_tamano_excesivo() -> None:
    with pytest.raises(ArchivoDemasiadoGrandeException):
        _imagen(bytes=MAXIMO_BYTES_IMAGEN + 1)


def test_acepta_imagen_de_veinticinco_mebibytes() -> None:
    assert _imagen(bytes=MAXIMO_BYTES_IMAGEN).bytes == MAXIMO_BYTES_IMAGEN


def test_acepta_video_de_cincuenta_mebibytes() -> None:
    assert _video(bytes=MAXIMO_BYTES_VIDEO).bytes == MAXIMO_BYTES_VIDEO


def test_rechaza_video_por_encima_de_su_limite() -> None:
    with pytest.raises(ArchivoDemasiadoGrandeException):
        _video(bytes=MAXIMO_BYTES_VIDEO + 1)


def test_rechaza_tamano_no_positivo() -> None:
    with pytest.raises(ArchivoInvalidoException):
        _imagen(bytes=0)


def test_acepta_video_de_sesenta_segundos() -> None:
    video = _video(duracion_segundos=DURACION_MAXIMA_SEGUNDOS)

    video.validar()

    assert video.duracion_segundos == DURACION_MAXIMA_SEGUNDOS


def test_rechaza_video_de_sesenta_y_un_segundos() -> None:
    with pytest.raises(VideoDuracionException):
        _video(duracion_segundos=DURACION_MAXIMA_SEGUNDOS + 1)


@pytest.mark.parametrize("duracion", [0, -1, float("inf")])
def test_rechaza_duraciones_no_validas(duracion: float) -> None:
    with pytest.raises((ArchivoInvalidoException, VideoDuracionException)):
        _video(duracion_segundos=duracion)


def test_rechaza_mime_de_video_no_admitido() -> None:
    with pytest.raises(ArchivoInvalidoException):
        _video(mime="video/x-msvideo")


def test_la_base_no_se_instancia_sin_especializacion() -> None:
    with pytest.raises(ArchivoInvalidoException):
        Multimedia(**_comun())


def test_ambas_especializaciones_comparten_la_validacion_comun() -> None:
    with pytest.raises(ArchivoInvalidoException):
        _imagen(ruta="")
    with pytest.raises(ArchivoInvalidoException):
        _video(ruta="")
