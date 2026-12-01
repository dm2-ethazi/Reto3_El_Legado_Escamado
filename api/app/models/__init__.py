"""Entidades y reglas del dominio del Anuario Digital.

Las entidades son independientes de FastAPI y de la persistencia: los esquemas
Pydantic validan la entrada HTTP y los repositorios traducen entre estas clases
y PostgreSQL o BaseX.
"""
