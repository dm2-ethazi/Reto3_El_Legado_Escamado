"""CSV técnico y CSV público de un lote de importación.

El CSV técnico lleva todo lo necesario para reconstruir el XML y el binario, y
conserva la huella del registro original de cada ficha. El CSV público es el que
se comparte: exactamente cinco columnas (`id`, `nombre`, `casa`, `rol` y
`descripcion`).

Ambos se escriben en UTF-8 con `\\n`, de forma atómica, y se releen antes de
seguir con el lote: una cabecera distinta, un recuento que no cuadra o una fila
con menos columnas abortan la importación en vez de confirmar datos a medias.
Las tildes, las comillas, las comas y los saltos de línea van entrecomillados por
el módulo `csv`, así que una ida y vuelta conserva el contenido exacto.
"""

from __future__ import annotations

import csv
import io
from collections.abc import Mapping, Sequence
from pathlib import Path

from app.core.exceptions import PersistenciaException
from app.importacion.huellas import escribir_atomico, huella_bytes
from app.models.sincronizacion import PersonajeImportado, Rechazo

COLUMNAS_TECNICAS = (
    "id",
    "fuente_id",
    "nombre",
    "slug",
    "casa",
    "rol",
    "descripcion",
    "nacimiento_provisional",
    "nacionalidad_provisional",
    "alias",
    "especie",
    "genero",
    "imagen_url",
    "huella",
)

COLUMNAS_PUBLICAS = ("id", "nombre", "casa", "rol", "descripcion")

COLUMNAS_RECHAZOS = ("fuente_id", "motivo")


class CSVLoteInvalidoError(PersistenciaException):
    """El CSV del lote no tiene la cabecera o las filas esperadas."""

    mensaje_por_defecto = "El CSV del lote no tiene el formato esperado."


def _serializar(filas: Sequence[Mapping[str, str]], columnas: Sequence[str]) -> bytes:
    """Serializa las filas en UTF-8 con saltos de línea LF."""
    buffer = io.StringIO(newline="")
    escritor = csv.DictWriter(buffer, fieldnames=list(columnas), lineterminator="\n")
    escritor.writeheader()
    escritor.writerows(filas)
    return buffer.getvalue().encode("utf-8")


def _leer(ruta: Path, columnas: Sequence[str]) -> list[dict[str, str]]:
    """Lee el CSV comprobando la cabecera exacta y el número de columnas."""
    try:
        with ruta.open(encoding="utf-8", newline="") as fichero:
            lector = csv.DictReader(fichero)
            cabecera = tuple(lector.fieldnames or ())
            if cabecera != tuple(columnas):
                encontrada = ", ".join(cabecera) or "ninguna"
                raise CSVLoteInvalidoError(
                    "La cabecera del CSV debe ser exactamente "
                    f"{', '.join(columnas)}; se encontró {encontrada}."
                )
            filas: list[dict[str, str]] = []
            for numero, fila in enumerate(lector, start=2):
                if None in fila or any(valor is None for valor in fila.values()):
                    raise CSVLoteInvalidoError(
                        f"La fila {numero} del CSV no tiene {len(columnas)} columnas."
                    )
                filas.append({clave: valor or "" for clave, valor in fila.items()})
    except OSError as exc:
        raise PersistenciaException(f"No se pudo leer el CSV del lote: {ruta}.") from exc
    return filas


def escribir_csv_tecnico(ruta: Path, personajes: Sequence[PersonajeImportado]) -> str:
    """Escribe el CSV técnico y devuelve su huella SHA-256."""
    contenido = _serializar([personaje.a_fila() for personaje in personajes], COLUMNAS_TECNICAS)
    escribir_atomico(ruta, contenido)
    return huella_bytes(contenido)


def leer_csv_tecnico(ruta: Path) -> list[PersonajeImportado]:
    """Relee el CSV técnico y reconstruye las fichas."""
    fichas: list[PersonajeImportado] = []
    for fila in _leer(ruta, COLUMNAS_TECNICAS):
        try:
            fichas.append(PersonajeImportado.desde_fila(fila))
        except (KeyError, TypeError, ValueError) as exc:
            raise CSVLoteInvalidoError(f"El CSV técnico tiene una fila ilegible: {exc}.") from exc
    return fichas


def comprobar_csv_tecnico(
    ruta: Path, personajes: Sequence[PersonajeImportado]
) -> list[PersonajeImportado]:
    """Relee el CSV y comprueba recuento, identificadores y huellas."""
    leidos = leer_csv_tecnico(ruta)
    if len(leidos) != len(personajes):
        raise CSVLoteInvalidoError(
            f"El CSV técnico tiene {len(leidos)} filas y se esperaban {len(personajes)}."
        )
    for esperado, leido in zip(personajes, leidos, strict=True):
        if (esperado.id, esperado.fuente_id, esperado.nombre, esperado.huella) != (
            leido.id,
            leido.fuente_id,
            leido.nombre,
            leido.huella,
        ):
            raise CSVLoteInvalidoError(
                "El CSV técnico no coincide con la ficha "
                f"{esperado.fuente_id} que se acaba de escribir."
            )
    return leidos


def escribir_csv_publico(ruta: Path, personajes: Sequence[PersonajeImportado]) -> str:
    """Escribe el CSV público de cinco columnas y devuelve su huella."""
    filas = [
        {
            "id": str(personaje.id),
            "nombre": personaje.nombre,
            "casa": personaje.casa or "",
            "rol": personaje.rol or "",
            "descripcion": personaje.descripcion or "",
        }
        for personaje in personajes
    ]
    contenido = _serializar(filas, COLUMNAS_PUBLICAS)
    escribir_atomico(ruta, contenido)
    return huella_bytes(contenido)


def leer_csv_publico(ruta: Path) -> list[dict[str, str]]:
    """Relee el CSV público ya validado."""
    return _leer(ruta, COLUMNAS_PUBLICAS)


def escribir_rechazos(ruta: Path, rechazos: Sequence[Rechazo]) -> str:
    """Escribe el CSV de rechazos con su motivo y devuelve su huella."""
    contenido = _serializar([rechazo.a_fila() for rechazo in rechazos], COLUMNAS_RECHAZOS)
    escribir_atomico(ruta, contenido)
    return huella_bytes(contenido)


def leer_rechazos(ruta: Path) -> list[dict[str, str]]:
    """Relee el CSV de rechazos del lote."""
    return _leer(ruta, COLUMNAS_RECHAZOS)
