"""Pruebas de la inspección de imágenes, del almacén y del servicio de medios."""

from __future__ import annotations

import asyncio
from pathlib import Path
from uuid import UUID, uuid4

import pytest
from app.core.exceptions import (
    ArchivoDemasiadoGrandeException,
    ArchivoInvalidoException,
    MedioNoEncontradoException,
    PersistenciaException,
    PersonajeNoEncontradoException,
)
from app.medios.imagen import inspeccionar_imagen
from app.models.multimedia import Imagen
from app.repositories.almacen import AlmacenLocal
from app.services.multimedia import ServicioMultimedia
from tests.fixtures.imagenes import jpeg_minimo, png_minimo
from tests.fixtures.personajes import ID_PERSONAJE, personaje_de_ejemplo
from tests.fixtures.repositorios import (
    RepositorioMultimediaMemoria,
    RepositorioPersonajesMemoria,
)


def _servicio(
    tmp_path: Path, *, maximo_bytes: int = 25 * 1024 * 1024
) -> tuple[ServicioMultimedia, RepositorioMultimediaMemoria]:
    """Servicio con la ficha de ejemplo y un almacén temporal."""
    medios = RepositorioMultimediaMemoria()
    servicio = ServicioMultimedia(
        RepositorioPersonajesMemoria([personaje_de_ejemplo()]),
        medios,
        AlmacenLocal(tmp_path),
        maximo_bytes=maximo_bytes,
    )
    return servicio, medios


def test_inspecciona_un_png_y_lee_sus_dimensiones() -> None:
    inspeccion = inspeccionar_imagen(png_minimo(ancho=640, alto=480))

    assert inspeccion.mime == "image/png"
    assert inspeccion.extension == ".png"
    assert (inspeccion.ancho, inspeccion.alto) == (640, 480)


def test_inspecciona_un_jpeg_y_lee_sus_dimensiones() -> None:
    inspeccion = inspeccionar_imagen(jpeg_minimo(ancho=120, alto=90))

    assert inspeccion.mime == "image/jpeg"
    assert inspeccion.extension == ".jpg"
    assert (inspeccion.ancho, inspeccion.alto) == (120, 90)


@pytest.mark.parametrize(
    "contenido",
    [b"", b"GIF89a\x01\x00\x01\x00", b"RIFF\x00\x00\x00\x00WEBPVP8 ", b"no soy una imagen"],
)
def test_rechaza_lo_que_no_es_jpg_ni_png(contenido: bytes) -> None:
    with pytest.raises(ArchivoInvalidoException):
        inspeccionar_imagen(contenido)


def test_rechaza_un_png_sin_cabecera_ihdr() -> None:
    with pytest.raises(ArchivoInvalidoException):
        inspeccionar_imagen(b"\x89PNG\r\n\x1a\n" + b"\x00" * 32)


def test_el_almacen_local_guarda_lee_y_borra(tmp_path: Path) -> None:
    almacen = AlmacenLocal(tmp_path)

    asyncio.run(almacen.guardar("medios/ficha/foto.png", b"contenido"))
    ruta = tmp_path / "medios" / "ficha" / "foto.png"

    assert ruta.read_bytes() == b"contenido"
    assert asyncio.run(almacen.leer("medios/ficha/foto.png")) == b"contenido"

    asyncio.run(almacen.eliminar("medios/ficha/foto.png"))
    asyncio.run(almacen.eliminar("medios/ficha/foto.png"))

    assert not ruta.exists()


@pytest.mark.parametrize("ruta", ["../fuera.png", "/etc/passwd", "  "])
def test_el_almacen_local_rechaza_rutas_inseguras(tmp_path: Path, ruta: str) -> None:
    with pytest.raises(ArchivoInvalidoException):
        asyncio.run(AlmacenLocal(tmp_path).guardar(ruta, b"x"))


def test_subir_un_perfil_lo_marca_y_guarda_el_archivo(tmp_path: Path) -> None:
    servicio, medios = _servicio(tmp_path)

    imagen = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="perfil"))

    assert imagen.id is not None
    assert imagen.tipo == "perfil"
    assert imagen.mime == "image/png"
    assert imagen.bytes == len(png_minimo())
    assert imagen.ruta.startswith(f"medios/{ID_PERSONAJE}/")
    assert (tmp_path / imagen.ruta).is_file()
    assert asyncio.run(medios.listar(ID_PERSONAJE)) == [imagen]


def test_sustituir_el_retrato_borra_el_archivo_anterior(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)

    primero = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="perfil"))
    segundo = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, jpeg_minimo(), tipo="perfil"))

    assert primero.id != segundo.id
    assert not (tmp_path / primero.ruta).exists()
    assert (tmp_path / segundo.ruta).is_file()

    guardados = asyncio.run(servicio.listar(ID_PERSONAJE))

    assert [medio.id for medio in guardados] == [segundo.id]
    assert guardados[0].tipo == "perfil"


def test_la_galeria_conserva_el_retrato_y_las_imagenes_anteriores(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)

    perfil = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="perfil"))
    primera = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, jpeg_minimo(), tipo="galeria"))
    segunda = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="galeria"))

    guardados = asyncio.run(servicio.listar(ID_PERSONAJE))

    assert [medio.tipo for medio in guardados] == ["perfil", "galeria", "galeria"]
    assert guardados[0].id == perfil.id
    assert {primera.id, segunda.id} <= {medio.id for medio in guardados}


def test_un_archivo_vacio_no_se_guarda(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)

    with pytest.raises(ArchivoInvalidoException):
        asyncio.run(servicio.subir_imagen(ID_PERSONAJE, b"", tipo="galeria"))

    assert list(tmp_path.iterdir()) == []


def test_un_archivo_demasiado_grande_se_rechaza_antes_de_escribir(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path, maximo_bytes=8)

    with pytest.raises(ArchivoDemasiadoGrandeException):
        asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="galeria"))

    assert list(tmp_path.iterdir()) == []


def test_una_ficha_inexistente_no_deja_archivos(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)

    with pytest.raises(PersonajeNoEncontradoException):
        asyncio.run(servicio.subir_imagen(uuid4(), png_minimo(), tipo="perfil"))

    assert list(tmp_path.iterdir()) == []


class _RepositorioQueFalla:
    """Doble que acepta la consulta de la ficha y falla al guardar metadatos."""

    async def listar(self, personaje_id: UUID) -> list[Imagen]:
        return []

    async def obtener(self, medio_id: UUID) -> Imagen | None:
        return None

    async def guardar(self, imagen: Imagen) -> tuple[Imagen, str | None]:
        raise PersistenciaException("fallo simulado de PostgreSQL")


def test_si_falla_postgresql_se_retira_el_archivo_recien_escrito(tmp_path: Path) -> None:
    servicio = ServicioMultimedia(
        RepositorioPersonajesMemoria([personaje_de_ejemplo()]),
        _RepositorioQueFalla(),
        AlmacenLocal(tmp_path),
    )

    with pytest.raises(PersistenciaException):
        asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="galeria"))

    assert list(tmp_path.rglob("*.png")) == []


def test_el_contenido_de_un_medio_se_lee_del_almacen(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)
    imagen = asyncio.run(servicio.subir_imagen(ID_PERSONAJE, png_minimo(), tipo="galeria"))

    assert imagen.id is not None
    medio, contenido = asyncio.run(servicio.contenido(imagen.id))

    assert medio.id == imagen.id
    assert contenido == png_minimo()


def test_un_medio_inexistente_devuelve_el_404_del_contrato(tmp_path: Path) -> None:
    servicio, _ = _servicio(tmp_path)

    with pytest.raises(MedioNoEncontradoException):
        asyncio.run(servicio.obtener(uuid4()))
