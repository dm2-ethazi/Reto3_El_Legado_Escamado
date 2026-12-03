"""Pruebas de la normalización de PotterDB (R3-15)."""

from __future__ import annotations

from uuid import uuid4, uuid5

import pytest
from app.importacion.normalizacion import (
    ESPACIO_UUID,
    asignar_identificadores,
    normalizar,
)
from tests.fixtures.importacion import pagina, personaje_importado, registro


def test_normaliza_casas_tipos_alias_y_nulos() -> None:
    original = registro(
        nombre="  Harry   Potter ",
        casa=" gryffindor ",
        alias_names=["The Boy Who Lived", "the boy who lived", "  ", "El Elegido"],
        born="  31 July 1980 ",
        nationality=None,
    )

    aceptados, rechazos = normalizar([pagina(1, [original])])

    assert rechazos == []
    (personaje,) = aceptados
    assert personaje.nombre == "Harry Potter"
    assert personaje.casa == "Gryffindor"
    assert personaje.slug == "harry-potter"
    assert personaje.alias == ("The Boy Who Lived", "El Elegido")
    assert personaje.nacimiento_provisional == "31 July 1980"
    assert personaje.nacionalidad_provisional is None
    assert personaje.especie == "Human"
    assert personaje.genero == "Male"
    assert personaje.imagen_url == "https://potterdb.example/harry.png"
    assert len(personaje.huella) == 64


def test_rechaza_una_casa_ajena_a_hogwarts() -> None:
    aceptados, rechazos = normalizar([pagina(1, [registro(casa="Durmstrang")])])

    assert aceptados == []
    assert "Hogwarts" in rechazos[0].motivo


def test_deriva_el_rol_del_oficio() -> None:
    oficios = [
        (["Potions Master at Hogwarts School of Witchcraft and Wizardry"], "Profesor"),
        (["Auror", "Guest lecturer on Defence Against the Dark Arts"], "Profesor"),
        ([], "Estudiante"),
        (["Auror"], "Estudiante"),
    ]

    for trabajos, esperado in oficios:
        aceptados, _ = normalizar([pagina(1, [registro(jobs=trabajos)])])

        assert aceptados[0].rol == esperado


def test_acepta_un_docente_de_hogwarts_sin_casa() -> None:
    original = registro(
        nombre="Cuthbert Binns",
        casa=None,
        jobs=["Professor of History of Magic at Hogwarts School of Witchcraft and Wizardry"],
    )

    aceptados, rechazos = normalizar([pagina(1, [original])])

    assert rechazos == []
    assert aceptados[0].casa is None
    assert aceptados[0].rol == "Profesor"


def test_rechaza_docentes_de_otras_escuelas_sin_casa() -> None:
    original = registro(casa=None, jobs=["Professor at Ilvermorny School of Witchcraft"])

    aceptados, rechazos = normalizar([pagina(1, [original])])

    assert aceptados == []
    assert "Hogwarts" in rechazos[0].motivo


@pytest.mark.parametrize(
    "nombre",
    [
        "2-Headed Baby",
        "8-year-old Muggle girl",
        "1980s Hogwarts Gobstones Tournament champion",
        "Unidentified 2010s Ravenclaw Girl",
        "Hufflepuff Wizard Duelling Champion",
        "Cho Chang's friends",
        "A",
    ],
)
def test_rechaza_nombres_que_no_son_de_una_persona(nombre: str) -> None:
    aceptados, rechazos = normalizar([pagina(1, [registro(nombre=nombre)])])

    assert aceptados == []
    assert "nombre" in rechazos[0].motivo


def test_acepta_nombres_compuestos_y_con_parentesis() -> None:
    for nombre in ("Narcissa Malfoy (née Black)", "G. Weasley", "Jo King"):
        aceptados, _ = normalizar([pagina(1, [registro(nombre=nombre)])])

        assert aceptados[0].nombre == nombre


@pytest.mark.parametrize(
    ("cambios", "motivo"),
    [
        ({"name": "   "}, "no tiene nombre"),
        ({"id": "no-es-un-uuid"}, "no es un UUID válido"),
    ],
)
def test_rechaza_registros_invalidos_sin_romper_el_lote(
    cambios: dict[str, object], motivo: str
) -> None:
    identificador = cambios.pop("id", None)
    original = registro(identificador=identificador, nombre="Hermione Granger")
    original["attributes"].update(cambios)
    if identificador is not None:
        original["id"] = str(identificador)

    aceptados, rechazos = normalizar([pagina(1, [original])])

    assert aceptados == []
    assert len(rechazos) == 1
    assert motivo in rechazos[0].motivo


def test_rechaza_fuente_duplicada_dentro_del_lote() -> None:
    fuente = uuid4()
    original = registro(identificador=fuente)

    aceptados, rechazos = normalizar([pagina(1, [original, original])])

    assert len(aceptados) == 1
    assert len(rechazos) == 1
    assert "duplicado" in rechazos[0].motivo
    assert rechazos[0].fuente_id == str(fuente)


def test_rechaza_registro_sin_atributos() -> None:
    aceptados, rechazos = normalizar([pagina(1, [{"id": str(uuid4())}])])

    assert aceptados == []
    assert "attributes" in rechazos[0].motivo


def test_genera_slug_cuando_el_de_origen_no_es_valido() -> None:
    aceptados, _ = normalizar([pagina(1, [registro(slug="Harry Potter!")])])

    assert aceptados[0].slug == "harry-potter"


def test_conserva_el_slug_valido_de_origen() -> None:
    aceptados, _ = normalizar([pagina(1, [registro(slug="el-nino-que-vivio")])])

    assert aceptados[0].slug == "el-nino-que-vivio"


def test_falla_si_una_pagina_no_trae_lista_de_datos() -> None:
    from app.core.exceptions import DatosInvalidosException
    from app.models.sincronizacion import PaginaDescargada

    with pytest.raises(DatosInvalidosException):
        normalizar(
            [
                PaginaDescargada(
                    numero=1,
                    url="https://api.potterdb.com/v1/characters",
                    registros=0,
                    huella="0" * 64,
                    contenido={"data": "nada"},
                )
            ]
        )


def test_asignar_identificadores_deriva_el_uuid_de_la_fuente() -> None:
    fuente = uuid4()
    base = personaje_importado(fuente_id=fuente, identificador=None)

    (primera,) = asignar_identificadores([base])
    (segunda,) = asignar_identificadores([base])

    assert primera.id == uuid5(ESPACIO_UUID, str(fuente))
    assert primera.id == segunda.id


def test_asignar_identificadores_conserva_el_uuid_existente() -> None:
    fuente = uuid4()
    existente = uuid4()

    (asignado,) = asignar_identificadores(
        [personaje_importado(fuente_id=fuente, identificador=None)],
        identificadores={fuente: existente},
    )

    assert asignado.id == existente


def test_slug_ocupado_por_otra_ficha_recibe_sufijo() -> None:
    fuente = uuid4()
    otra = uuid4()

    (asignado,) = asignar_identificadores(
        [personaje_importado(fuente_id=fuente, identificador=None, slug="harry-potter")],
        slugs={"harry-potter": otra},
    )

    assert asignado.slug == f"harry-potter-{fuente.hex[:6]}"


def test_el_slug_de_una_ficha_local_ocupada_recibe_sufijo() -> None:
    fuente = uuid4()

    (asignado,) = asignar_identificadores(
        [personaje_importado(fuente_id=fuente, identificador=None, slug="harry-potter")],
        slugs={"harry-potter": None},
    )

    assert asignado.slug == f"harry-potter-{fuente.hex[:6]}"


def test_dos_fichas_del_mismo_lote_no_comparten_slug() -> None:
    primera, segunda = uuid4(), uuid4()
    fichas = [
        personaje_importado(fuente_id=primera, identificador=None, slug="harry-potter"),
        personaje_importado(fuente_id=segunda, identificador=None, slug="harry-potter"),
    ]

    asignadas = asignar_identificadores(fichas, slugs={"harry-potter": None})

    assert len({ficha.slug for ficha in asignadas}) == 2
    assert all(ficha.slug.startswith("harry-potter-") for ficha in asignadas)


def test_el_slug_propio_no_se_renombra() -> None:
    fuente = uuid4()

    (asignado,) = asignar_identificadores(
        [personaje_importado(fuente_id=fuente, identificador=None, slug="harry-potter")],
        slugs={"harry-potter": fuente},
    )

    assert asignado.slug == "harry-potter"
