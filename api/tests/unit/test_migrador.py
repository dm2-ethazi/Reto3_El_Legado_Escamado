"""Pruebas del registro de migraciones."""

from __future__ import annotations

from app.db.migrador import _suma_control


def test_suma_control_ignora_los_saltos_de_linea() -> None:
    """Un mismo archivo en Windows (CRLF) y en Linux (LF) comparte huella."""
    lf = b"CREATE TABLE prueba (id int);\nCREATE INDEX prueba_id_idx ON prueba (id);\n"
    crlf = lf.replace(b"\n", b"\r\n")

    assert _suma_control(crlf) == _suma_control(lf)
