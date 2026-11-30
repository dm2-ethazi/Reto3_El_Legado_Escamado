FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

WORKDIR /app

COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app
COPY migraciones ./migraciones
COPY xsd ./xsd

RUN useradd --create-home --shell /usr/sbin/nologin anuario \
    && mkdir -p /app/storage \
    && chown -R anuario:anuario /app
USER anuario

EXPOSE 8000

CMD ["uvicorn", "app.main:aplicacion", "--host", "0.0.0.0", "--port", "8000"]
