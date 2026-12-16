"""Normalización de los registros de PotterDB antes de tocar los almacenes.

Convierte cada objeto JSON:API en un `PersonajeImportado`: la casa se reduce a
una de las cuatro admitidas, los textos se recortan a la longitud de su columna,
los alias se deduplican sin tildes y un campo nulo se convierte en ausencia de
valor. Un registro inválido no interrumpe el lote: se aparta con su motivo en la
lista de rechazos.

Los identificadores son estables: si la ficha ya existía se conserva su UUID y,
si es nueva, se deriva de `fuente_id` con `uuid5`, de modo que reimportar calcula
el mismo identificador en lugar de duplicar el registro.

El catálogo se acota a lo que pide el pliego: alumnos y docentes de Hogwarts. Se
acepta una ficha con una de las cuatro casas o un docente cuyo oficio mencione
Hogwarts, y se descartan los registros que no son personas («2-Headed Baby»,
«8-year-old Muggle girl», «1980s Hogwarts Gobstones Tournament champion»,
«Unidentified 2010s Ravenclaw Girl»). El rol se deriva del oficio: «Profesor» si
alguno es de docencia y «Estudiante» en el resto.
"""

from __future__ import annotations

import json
import re
from collections.abc import Mapping, Sequence
from dataclasses import replace
from uuid import UUID, uuid5

from app.core.exceptions import DatosInvalidosException
from app.importacion.huellas import huella_texto
from app.models.casa import NOMBRES_CASA
from app.models.personaje import (
    MAXIMO_ALIAS,
    MAXIMO_ESPECIE,
    MAXIMO_GENERO,
    MAXIMO_IMAGEN_URL,
    MAXIMO_NACIONALIDAD,
    MAXIMO_NOMBRE,
    MAXIMO_SLUG,
    PATRON_SLUG,
    generar_slug,
    normalizar_texto,
)
from app.models.sincronizacion import PaginaDescargada, PersonajeImportado, Rechazo

# Espacio de nombres fijo: el UUID de una ficha nueva se deriva de su fuente_id.
ESPACIO_UUID = UUID("6b1f0d2a-0f15-4a1e-9c3d-000000000015")

MAXIMO_NACIMIENTO_PROVISIONAL = 60
MAXIMO_DESCRIPCION = 10000

ROL_DOCENTE = "Profesor"
ROL_ESTUDIANTE = "Estudiante"

# Oficios que convierten a una ficha en docente; PotterDB los escribe en inglés.
_PATRON_DOCENTE = re.compile(
    r"\b(professor|teacher|headmaster|headmistress|master at|deputy head|lecturer)\b",
    re.IGNORECASE,
)

# Palabras que delatan una descripción y no un nombre propio.
_PALABRAS_GENERICAS = frozenset(
    {
        "baby",
        "boy",
        "boys",
        "brother",
        "champion",
        "champions",
        "daughter",
        "duel",
        "duelling",
        "family",
        "father",
        "friends",
        "ghost",
        "girl",
        "girls",
        "man",
        "match",
        "member",
        "members",
        "mother",
        "parents",
        "portrait",
        "quidditch",
        "sister",
        "son",
        "student",
        "students",
        "team",
        "tournament",
        "unidentified",
        "witch",
        "witches",
        "wizard",
        "wizards",
        "woman",
    }
)

_PARENTESIS = re.compile(r"\([^)]*\)")
_SEPARADOR_NOMBRE = re.compile(r"[\s\-]+")


def _texto(valor: object, maximo: int) -> str | None:
    """Colapsa los espacios de un texto y lo recorta a la longitud de su columna."""
    if not isinstance(valor, str):
        return None
    limpio = " ".join(valor.split())
    return limpio[:maximo].strip() or None


def _descripcion(valor: object) -> str | None:
    """Recorta la descripción conservando sus saltos de línea internos."""
    if not isinstance(valor, str):
        return None
    limpio = valor.strip()
    return limpio[:MAXIMO_DESCRIPCION] or None


def _casa(valor: object) -> str | None:
    """Reduce el nombre de la casa a una de las cuatro admitidas."""
    if not isinstance(valor, str):
        return None
    buscada = normalizar_texto(" ".join(valor.split()))
    for casa in NOMBRES_CASA:
        if normalizar_texto(casa) == buscada:
            return casa
    return None


def _alias(valores: object) -> tuple[str, ...]:
    """Recorta, deduplica sin tildes y descarta los alias vacíos."""
    if not isinstance(valores, list):
        return ()
    alias: list[str] = []
    vistas: set[str] = set()
    for valor in valores:
        limpio = _texto(valor, MAXIMO_ALIAS)
        if limpio is None:
            continue
        clave = normalizar_texto(limpio)
        if clave in vistas:
            continue
        vistas.add(clave)
        alias.append(limpio)
    return tuple(alias)


def _slug(valor: object, nombre: str) -> str:
    """Usa el slug de PotterDB si es válido; si no, lo genera del nombre."""
    if isinstance(valor, str):
        candidato = valor.strip()
        if len(candidato) <= MAXIMO_SLUG and PATRON_SLUG.match(candidato):
            return candidato
    return generar_slug(nombre)


def _trabajos(valor: object) -> list[str]:
    """Devuelve los oficios como texto, ignorando lo que no sea una cadena."""
    if not isinstance(valor, list):
        return []
    return [trabajo for trabajo in valor if isinstance(trabajo, str)]


def _es_docente(trabajos: Sequence[str]) -> bool:
    """Indica si alguno de los oficios es de enseñanza."""
    return any(_PATRON_DOCENTE.search(trabajo) for trabajo in trabajos)


def _es_de_hogwarts(casa: str | None, trabajos: Sequence[str]) -> bool:
    """Una de las cuatro casas o un oficio docente que mencione Hogwarts."""
    if casa is not None:
        return True
    return any(
        _PATRON_DOCENTE.search(trabajo) and "hogwarts" in trabajo.casefold() for trabajo in trabajos
    )


def _nombre_personal(nombre: str) -> bool:
    """Comprueba que el nombre identifique a una persona y no a una descripción."""
    sin_parentesis = _PARENTESIS.sub(" ", nombre)
    if any(caracter.isdigit() for caracter in sin_parentesis):
        return False
    palabras = [palabra for palabra in _SEPARADOR_NOMBRE.split(sin_parentesis) if palabra]
    if not palabras or any(palabra.casefold() in _PALABRAS_GENERICAS for palabra in palabras):
        return False
    if len("".join(palabras)) < 2:
        return False
    return all(palabra[0].isupper() or not palabra[0].isalpha() for palabra in palabras)


def _rol(trabajos: Sequence[str]) -> str:
    """Deriva el rol del oficio: docente cuando enseña y estudiante en el resto."""
    return ROL_DOCENTE if _es_docente(trabajos) else ROL_ESTUDIANTE


def _uuid(valor: object, campo: str) -> UUID:
    """Convierte el identificador de origen y rechaza el resto."""
    try:
        return UUID(str(valor))
    except (AttributeError, TypeError, ValueError) as exc:
        raise DatosInvalidosException(f"El campo '{campo}' no es un UUID válido.") from exc


def _normalizar_registro(registro: object) -> PersonajeImportado:
    """Convierte un objeto JSON:API en una ficha normalizada."""
    if not isinstance(registro, Mapping):
        raise DatosInvalidosException("El registro no es un objeto JSON.")
    atributos = registro.get("attributes")
    if not isinstance(atributos, Mapping):
        raise DatosInvalidosException("El registro no tiene el objeto 'attributes'.")

    fuente_id = _uuid(registro.get("id"), "id")
    nombre = _texto(atributos.get("name"), MAXIMO_NOMBRE)
    if nombre is None:
        raise DatosInvalidosException("El registro no tiene nombre.")

    trabajos = _trabajos(atributos.get("jobs"))
    casa = _casa(atributos.get("house"))
    if not _es_de_hogwarts(casa, trabajos):
        raise DatosInvalidosException("El registro no es alumno ni docente de Hogwarts.")
    if not _nombre_personal(nombre):
        raise DatosInvalidosException("El nombre no identifica a una persona concreta.")

    return PersonajeImportado(
        fuente_id=fuente_id,
        nombre=nombre,
        slug=_slug(atributos.get("slug"), nombre),
        casa=casa,
        rol=_rol(trabajos),
        descripcion=_descripcion(atributos.get("description")),
        nacimiento_provisional=_texto(atributos.get("born"), MAXIMO_NACIMIENTO_PROVISIONAL),
        nacionalidad_provisional=_texto(atributos.get("nationality"), MAXIMO_NACIONALIDAD),
        alias=_alias(atributos.get("alias_names")),
        especie=_texto(atributos.get("species"), MAXIMO_ESPECIE),
        genero=_texto(atributos.get("gender"), MAXIMO_GENERO),
        imagen_url=_texto(atributos.get("image"), MAXIMO_IMAGEN_URL),
        huella=huella_texto(
            json.dumps(registro, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
        ),
    )


def normalizar(
    paginas: Sequence[PaginaDescargada],
) -> tuple[list[PersonajeImportado], list[Rechazo]]:
    """Normaliza las páginas en orden y devuelve las fichas aceptadas y los rechazos."""
    aceptados: list[PersonajeImportado] = []
    rechazos: list[Rechazo] = []
    vistos: set[UUID] = set()

    for pagina in paginas:
        datos = pagina.contenido.get("data")
        if not isinstance(datos, list):
            raise DatosInvalidosException(f"La página {pagina.numero} no tiene una lista 'data'.")
        for registro in datos:
            fuente = registro.get("id") if isinstance(registro, Mapping) else None
            try:
                personaje = _normalizar_registro(registro)
            except DatosInvalidosException as exc:
                rechazos.append(Rechazo(fuente_id=str(fuente or "sin-id"), motivo=exc.mensaje))
                continue
            if personaje.fuente_id in vistos:
                rechazos.append(
                    Rechazo(
                        fuente_id=str(personaje.fuente_id),
                        motivo="El registro ya apareció en este lote (fuente_id duplicado).",
                    )
                )
                continue
            vistos.add(personaje.fuente_id)
            aceptados.append(personaje)

    return aceptados, rechazos


def _slug_libre(personaje: PersonajeImportado, ocupados: dict[str, UUID | None]) -> str:
    """Devuelve un slug que no esté ocupado por otra ficha.

    Un slug ocupado por una ficha local (sin `fuente_id`) también está ocupado:
    se le añade un sufijo con los seis primeros caracteres del `fuente_id` y, si
    ese sufijo también chocara, se numera hasta encontrar uno libre.
    """
    slug = personaje.slug
    if slug not in ocupados or ocupados[slug] == personaje.fuente_id:
        ocupados[slug] = personaje.fuente_id
        return slug

    sufijo = personaje.fuente_id.hex[:6]
    candidato = f"{slug[: MAXIMO_SLUG - len(sufijo) - 1].rstrip('-')}-{sufijo}"
    intento = 1
    while candidato in ocupados and ocupados[candidato] != personaje.fuente_id:
        intento += 1
        extra = f"-{intento}"
        recorte = MAXIMO_SLUG - len(sufijo) - len(extra) - 1
        candidato = f"{slug[:recorte].rstrip('-')}-{sufijo}{extra}"
    ocupados[candidato] = personaje.fuente_id
    return candidato


def asignar_identificadores(
    personajes: Sequence[PersonajeImportado],
    *,
    identificadores: Mapping[UUID, UUID] | None = None,
    slugs: Mapping[str, UUID | None] | None = None,
) -> list[PersonajeImportado]:
    """Fija el UUID estable y un slug libre para cada ficha del lote."""
    existentes = dict(identificadores or {})
    ocupados: dict[str, UUID | None] = dict(slugs or {})
    asignados: list[PersonajeImportado] = []

    for personaje in personajes:
        existente = personaje.fuente_id in existentes
        identificador = existentes.get(personaje.fuente_id) or uuid5(
            ESPACIO_UUID, str(personaje.fuente_id)
        )
        if existente:
            # El origen puede cambiar el fuente_id; el slug sigue siendo de esta ficha.
            ocupados[personaje.slug] = personaje.fuente_id
        asignados.append(
            replace(
                personaje,
                id=identificador,
                slug=_slug_libre(personaje, ocupados),
            )
        )
    return asignados
