-- V5__add_system_parameters.sql
-- Carga inicial de catalogos descriptivos dinamicos en system_parameter
-- y actualizacion de roles de profesores de cohorte a espanol

INSERT INTO system_parameter (category, code, name, description)
VALUES
    -- Estados academicos finales
    ('FINAL_ACADEMIC_STATUS', 'PROMOTED', 'Promocionado', 'Alumno que promociono la materia'),
    ('FINAL_ACADEMIC_STATUS', 'REGULAR', 'Regular', 'Alumno en condicion regular'),
    ('FINAL_ACADEMIC_STATUS', 'NOT_REGULAR', 'Libre', 'Alumno en condicion libre'),
    ('FINAL_ACADEMIC_STATUS', 'DROPPED_OUT', 'Abandono', 'Alumno que abandono la cursada'),

    -- Tipos/vias de inscripcion
    ('ENROLLMENT_TYPE', 'ROSTER_MATCH', 'Matricula por padron', 'Inscripcion validada automaticamente contra el padron de alumnos'),
    ('ENROLLMENT_TYPE', 'INVITATION_CODE', 'Codigo de invitacion', 'Inscripcion solicitada con codigo de invitacion pendiente de autorizacion'),
    ('ENROLLMENT_TYPE', 'MANUAL_TEACHER', 'Carga manual docente', 'Inscripcion realizada manualmente por el equipo docente'),

    -- Modalidades de cohorte
    ('COHORT_MODALITY', 'PRESENTIAL', 'Presencial', 'Cursada en aula fisica'),
    ('COHORT_MODALITY', 'VIRTUAL', 'Virtual', 'Cursada 100% remota o sincronica'),
    ('COHORT_MODALITY', 'HYBRID', 'Hibrida', 'Combinacion de instancias presenciales y virtuales'),

    -- Tipos de restricciones de actividades
    ('RESTRICTION_TYPE', 'ACTIVITY_COMPLETION', 'Completitud de actividad previa', 'Requiere haber completado una actividad anterior'),
    ('RESTRICTION_TYPE', 'DATE', 'Fecha de disponibilidad', 'Requiere que se alcance una fecha u hora especifica'),
    ('RESTRICTION_TYPE', 'GRADE', 'Calificacion minima', 'Requiere alcanzar una nota minima en una evaluacion'),
    ('RESTRICTION_TYPE', 'GROUP', 'Pertenencia a grupo', 'Restringido a miembros de un grupo especifico'),

    -- Esquemas de calificacion
    ('GRADING_SCHEME', 'NUMERIC_1_10', 'Escala 1 a 10', 'Calificacion numerica del 1 al 10'),
    ('GRADING_SCHEME', 'PERCENTAGE_0_100', 'Escala 0 a 100%', 'Calificacion porcentual del 0 al 100%'),
    ('GRADING_SCHEME', 'PASS_FAIL', 'Aprobado / No Aprobado', 'Calificacion binaria de aptitud')
ON CONFLICT DO NOTHING;
