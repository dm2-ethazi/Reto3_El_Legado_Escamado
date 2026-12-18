<#
.SYNOPSIS
    Instala los hooks de pre-commit y pre-push del repositorio.

.DESCRIPTION
    Equivalente en PowerShell de scripts/instalar-hooks.sh. Comprueba que se
    ejecuta desde el clon principal, usa el interprete del entorno virtual
    api/.venv, instala las dependencias de desarrollo y registra los hooks de
    pre-commit y pre-push con pre-commit.

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/instalar-hooks.ps1
#>

[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'

function Invoke-Paso {
    param(
        [Parameter(Mandatory)] [string] $Descripcion,
        [Parameter(Mandatory)] [scriptblock] $Accion
    )

    & $Accion
    if ($LASTEXITCODE -ne 0) {
        Write-Host "$Descripcion (codigo $LASTEXITCODE)." -ForegroundColor Red
        exit $LASTEXITCODE
    }
}

$raiz = (& git rev-parse --show-toplevel).Trim()
if ($LASTEXITCODE -ne 0 -or -not $raiz) {
    Write-Host 'No se pudo localizar la raiz del repositorio Git.' -ForegroundColor Red
    exit 1
}
Set-Location -LiteralPath $raiz

$directorioGit = (& git rev-parse --path-format=absolute --git-dir).Trim()
$directorioComun = (& git rev-parse --path-format=absolute --git-common-dir).Trim()
if ($directorioGit -ne $directorioComun) {
    Write-Host 'Ejecuta este instalador desde el clon principal.' -ForegroundColor Red
    exit 1
}

$python = Join-Path $raiz 'api/.venv/Scripts/python.exe'
if (-not (Test-Path -LiteralPath $python)) {
    Write-Host 'Primero crea el entorno virtual Python 3.12 en api/.venv.' -ForegroundColor Red
    exit 1
}

$dependencias = Join-Path $raiz 'api/requirements-dev.txt'

Invoke-Paso 'No se pudieron instalar las dependencias de desarrollo' {
    & $python -m pip install -r $dependencias
}

Invoke-Paso 'La configuracion de pre-commit no es valida' {
    & $python -m pre_commit validate-config
}

Invoke-Paso 'No se pudieron instalar los hooks' {
    & $python -m pre_commit install --hook-type pre-commit --hook-type pre-push --allow-missing-config
}

Write-Host 'Pre-commit y pre-push instalados correctamente.' -ForegroundColor Green
