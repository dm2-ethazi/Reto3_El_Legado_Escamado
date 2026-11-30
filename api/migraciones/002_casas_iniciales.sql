-- Migración 002 — datos iniciales de las cuatro casas válidas.
--
-- Los identificadores son fijos para que clientes y pruebas puedan referirse a
-- cada casa sin depender del orden de inserción.

INSERT INTO casas (id, nombre) VALUES
    ('6b1f0d2a-0001-4a1e-9c3d-000000000001', 'Gryffindor'),
    ('6b1f0d2a-0002-4a1e-9c3d-000000000002', 'Hufflepuff'),
    ('6b1f0d2a-0003-4a1e-9c3d-000000000003', 'Ravenclaw'),
    ('6b1f0d2a-0004-4a1e-9c3d-000000000004', 'Slytherin')
ON CONFLICT (nombre) DO NOTHING;
