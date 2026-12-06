-- HT-19, T-19.3 (P3, acordado con G01): el profesor elige por roadmap si sus
-- unidades espejan las secciones de Courses (COURSE) o si son propias (OWN). El
-- sync de secciones de Courses solo toca los roadmaps COURSE.
-- SQL común a PostgreSQL y H2.

-- Origen de las unidades del roadmap: COURSE por defecto, así los roadmaps que
-- ya existen siguen sincronizando con Courses como hasta ahora (retrocompat).
ALTER TABLE roadmap ADD COLUMN section_source VARCHAR(16) DEFAULT 'COURSE' NOT NULL
    CONSTRAINT ck_roadmap_section_source CHECK (section_source IN ('COURSE', 'OWN'));
