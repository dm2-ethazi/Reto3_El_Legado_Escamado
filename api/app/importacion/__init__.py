"""Importación de PotterDB: descarga, normalización y artefactos del lote.

El flujo de R3-15 es reproducible y auditable: se descarga PotterDB página a
página guardando el JSON original con su huella, se normalizan los registros
registrando los rechazos, se escribe y relee el CSV técnico, se construye el XML
validado contra el XSD, se serializa el binario versionado con HMAC y sólo
entonces se persiste en PostgreSQL.
"""
