# Integración continua del backend

## Objetivo

Automatizar la validación del backend del Anuario Digital de Hogwarts
mediante Ruff, pytest, pre-commit, pre-push y GitHub Actions.

## Preparación del entorno

Se requiere Python 3.12 y Docker Compose.

Crear y activar un entorno virtual en api/.venv e instalar:

    python -m pip install -r api/requirements-dev.txt

## Hooks locales

Desde el clon principal del repositorio:

    bash scripts/instalar-hooks.sh

Los hooks deben instalarse una vez por clon.
Mantener activo el entorno virtual durante el trabajo con el backend.

### Pre-commit

- Comprobación de conflictos y espacios.
- Análisis estático con Ruff.
- Validación del formato del código.

### Pre-push

- Análisis estático con Ruff.
- Pruebas unitarias y de contrato.

## Validación local

Desde el directorio api:

    python -m ruff check .
    python -m ruff format --check .
    python -m pytest -m "not integracion"

Para ejecutar también las pruebas de integración, utilizar
instancias locales de PostgreSQL y BaseX destinadas a pruebas:

    docker compose up -d postgres basex

Cuando ambos servicios estén disponibles:

    python -m pytest --cov=app --cov-report=term-missing --cov-fail-under=80

## GitHub Actions

El workflow ci-backend.yml ejecuta tres comprobaciones:

- Ruff: análisis estático y formato.
- pytest: pruebas unitarias, de contrato e integración.
- Arranque FastAPI: migraciones, Health y OpenAPI.

La cobertura mínima exigida es del 80 %.
No se permiten pruebas fallidas ni omitidas.

Las credenciales de los servicios de CI son temporales
y se enmascaran en los logs.

## Tratamiento de errores

Si una comprobación falla:

1. Consultar los logs del hook o de GitHub Actions.
2. Identificar el archivo o la prueba afectada.
3. Corregir el problema.
4. Ejecutar nuevamente las comprobaciones locales.
5. Subir la corrección a la rama de trabajo.

## Protección de ramas

Las ramas main y develop deberán requerir Pull Request,
revisión y comprobaciones satisfactorias antes del merge.

## Resultados de la validación local

Fecha: 01/12/2026.

- Ruff: sin errores.
- Formato: 63 archivos correctos.
- Pruebas superadas: 130 de 130.
- Pruebas fallidas: 0.
- Pruebas omitidas: 0.
- Cobertura: 88,71 %.
- Pre-commit: validado manualmente.
- Pre-push: validado manualmente.

Pendiente de verificar mediante una Pull Request real
y activar la protección de ramas.

## Alcance del pipeline

GitHub Actions ejecuta las tres comprobaciones del backend
únicamente cuando una Pull Request modifica:

- El directorio api/.
- El workflow ci-backend.yml.
- La configuración de pre-commit.
- El script de instalación de hooks.

Los cambios exclusivos de Android, JavaFX o Unity no
ejecutan Ruff, pytest ni la comprobación de arranque de FastAPI.

Los checks del backend no se exigen globalmente mediante
el ruleset, para evitar bloquear las PR de otros módulos.
