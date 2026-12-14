"""Pruebas de la inspección de vídeo, de su subida y de los huérfanos (R3-25)."""

from __future__ import annotations

import asyncio
from pathlib import Path
from uuid import uuid4

import pytest
from app.core.exceptions import (
    ArchivoDemasiadoGrandeException,
    ArchivoInvalidoException,
    PersonajeNoEncontradoException,
    VideoDuracionException,
)
from app.medios.video import inspeccionar_video
from app.models.multimedia import Imagen, Video
from app.repositories.almacen import AlmacenLocal
from app.services.multimedia import ServicioMultimedia
from tests.fixtures.imagenes import png_minimo
from tests.fixtures.personajes import ID_PERSONAJE, personaje_de_ejemplo
from tests.fixtures.repositorios import (
    RepositorioMultimediaMemoria,
    RepositorioPersonajesMemoria,
)
from tests.fixtures.videos import mp4_minimo, mp4_sin_duracion, webm_minimo


def _servicio(
    tmp_path: Path,
    *,
    maximo_bytes: int = 25 * 1024 * 1024,
    maximo_video_bytes: int = 50 * 1024 * 1024,
) -> tuple[ServicioMultimedia, RepositorioMultimediaMemoria]:
    """Servicio con la ficha de ejemplo y un almacén temporal."""
    medios = RepositorioMultimediaMemoria()
    servicio = ServicioMultimedia(
        RepositorioPersonajesMemoria([personaje_de_ejemplo()]),
        medios,
        AlmacenLocal(tmp_path),
        maximo_bytes=maximo_bytes,
        maximo_video_bytes=maximo_video_bytes,
    )
    return servicio, medios


def test_inspecciona_un_mp4_y_lee_su_duracion() -> None:
    inspeccion = inspeccionar_video(mp4_minimo(duracion_segundos=12.5))

    assert inspeccion.mime == "video/mp4"
    assert inspeccion.extension == ".mp4"
    assert inspeccion.duracion_segundos == pytest.approx(12.5, abs=0.001)


def test_inspecciona_un_webm_y_lee_su_duracion() -> None:
    inspeccion = inspeccionar_video(webm_minimo(duracion_segundos=4.25))

    assert inspeccion.mime == "video/webm"
    assert inspeccion.extension == ".webm"
    assert inspeccion.duracion_segundos == pytest.approx(4.25, abs=0.001)


def test_acepta_un_video_de_sesenta_segundos() -> None:
    assert inspeccionar_video(mp4_minimo(duracion_segundos=60)).duracion_segundos == 60


def test_rechaza_un_video_de_sesenta_y_un_segundos() -> None:
    with pytest.raises(VideoDuracionException) as error:
        inspeccionar_video(mp4_minimo(duracion_segundos=61))

    assert "61" in error.value.mensaje
    assert error.value.estado_http == 422


@pytest.mark.parametrize(
    "contenido",
    [b"", b"GIF89a", b"no soy un video", mp4_sin_duracion(), b"\x1a\x45\xdf\xa3" + b"\x00" * 4],
)
def test_rechaza_lo_que_no_es_un_video_legible(contenido: bytes) -> None:
    with pytest.raises(ArchivoInvalidoException):
        inspeccionar_video(contenido)


def test_subir_un_video_lo_registra_con_su_duracion_y_su_huella(tmp_path: Path) -> None:
    servicio, medios = _servicio(tmp_path)
    contenido = mp4_minimo(duracion_segundos=8)

    video = asyncio.run(servicio.subir_video(ID_PERSONAJE, contenido))

    assert isinstance(video, Video)
    assert video.id is not None
    assert video.mime == "video/mp4"
    assert video.duracion_segundos == 8
    assert video.bytes == len(contenido)
    assert video.huella is not None and len(video.huella) == 64
    assert video.ruta.startswith(f"medios/{ID_PERSONAJE}/")
    assert (tmp_path / video.ruta).read_bytes() == contenido
    assert asyncio.run(medios.listar(ID_PERSONAJE)) == [video]


def test_un_video_de_sesenta_y_un_segundos_no_publica_nada(tmp_path: Path) -> None:
    servicio, medios = _servicio(tmp_path)

    with pytest.raises(VideoDuracionException):
        asyncio.run(servicio.subir_video(ID_PERSONAJE, mp4_minimo(duracion_segundos=61)))

    assert list(tmp_path.iterdir()) == []
    assert asyncio.run(medios.listar(ID_PERSONAJE)) == []


def test_un_video_demasiado_grande_se_rechaza_antes_de_escribir(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path, maximo_video_bytes=16)

    with pytest.raises(ArchivoDemasiadoGrandeException):
        asyncio.run(servicio.subir_video(ID_PERSONAJE, webm_minimo()))

    assert list(tmp_path.iterdir()) == []


def test_el_limite_de_imagen_no_limita_el_video(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path, maximo_bytes=1)

    video = asyncio.run(servicio.subir_video(ID_PERSONAJE, webm_minimo()))

    assert video.bytes == len(webm_minimo())


def test_una_ficha_inexistente_no_guarda_el_video(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)

    with pytest.raises(PersonajeNoEncontradoException):
        asyncio.run(servicio.subir_video(uuid4(), mp4_minimo()))

    assert list(tmp_path.iterdir()) == []


def test_el_video_convive_con_las_imagenes_de_la_ficha(tmp_path: Path) -> None:
    servicio, medios = _servicio(tmp_path)

    retrato = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="perfil"))
    video = asyncio.run(servicio.subir_video(ID_PERSONAJE, webm_minimo()))

    guardados = asyncio.run(medios.listar(ID_PERSONAJE))

    assert [medio.id for medio in guardados] == [retrato.id, video.id]
    assert isinstance(guardados[0], Imagen)
    assert isinstance(guardados[1], Video)


def test_informa_y_elimina_los_archivos_sin_fila(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)
    retrato = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="perfil"))
    huerfano = f"medios/{ID_PERSONAJE}/huerfano.png"
    asyncio.run(AlmacenLocal(tmp_path).guardar(huerfano, png_minimo()))

    informe = asyncio.run(servicio.huerfanos())

    assert informe.archivos_sin_fila == (huerfano,)
    assert informe.filas_sin_archivo == ()
    assert not informe.limpio
    assert (tmp_path / huerfano).is_file()

    limpieza = asyncio.run(servicio.huerfanos(eliminar=True))

    assert limpieza.eliminados == (huerfano,)
    assert not (tmp_path / huerfano).exists()
    assert (tmp_path / retrato.ruta).is_file()
    assert asyncio.run(servicio.huerfanos()).limpio


def test_informa_las_filas_que_no_tienen_archivo(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)
    retrato = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="perfil"))
    (tmp_path / retrato.ruta).unlink()

    informe = asyncio.run(servicio.huerfanos())

    assert informe.filas_sin_archivo == (retrato.ruta,)
    assert informe.archivos_sin_fila == ()
    assert not informe.limpio
