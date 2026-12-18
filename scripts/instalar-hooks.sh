#!/usr/bin/env bash
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"

if [ "$(git rev-parse --path-format=absolute --git-dir)" != \
     "$(git rev-parse --path-format=absolute --git-common-dir)" ]; then
    echo "Ejecuta este instalador desde el clon principal."
    exit 1
fi

if [ -f api/.venv/Scripts/python.exe ]; then
    source api/.venv/Scripts/activate
elif [ -f api/.venv/bin/activate ]; then
    source api/.venv/bin/activate
else
    echo "Primero crea el entorno virtual Python 3.12 en api/.venv."
    exit 1
fi

python -m pip install -r api/requirements-dev.txt
python -m pre_commit validate-config
python -m pre_commit install --hook-type pre-commit --hook-type pre-push --allow-missing-config

echo "Pre-commit y pre-push instalados correctamente."
