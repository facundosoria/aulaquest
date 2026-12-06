-- HU-61, T-61.1: cada roadmap de un curso se asigna a una o más comisiones de
-- Courses, o a todos los alumnos del curso. SQL común a PostgreSQL y H2.
-- V58: V52 ya está en develop y las PRs abiertas reservan de V53 a V57.

-- Visible para todos los alumnos del curso. TRUE por defecto: los roadmaps que ya
-- existen los siguen viendo todos hasta que el profesor les asigne comisiones.
ALTER TABLE roadmap ADD COLUMN visible_to_all BOOLEAN DEFAULT TRUE NOT NULL;

-- Comisiones de Courses que ven el roadmap cuando no es para todos. Roadmap solo
-- guarda el id: la comisión vive en Courses (acta T-10.1), por eso no hay FK.
CREATE TABLE roadmap_group (
    roadmap_id UUID NOT NULL REFERENCES roadmap (id),
    group_id   UUID NOT NULL,
    CONSTRAINT pk_roadmap_group PRIMARY KEY (roadmap_id, group_id)
);
