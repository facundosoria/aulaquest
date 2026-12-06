package com.utn.tpi.roadmap.clients.courses;

import java.util.Set;
import java.util.UUID;

/**
 * Lectura del lote de matrículas validadas de una cohorte en Courses
 * (acta {@code docs/contracts/courses-grupos-t-10-1.md} §3.2). Es el fallback
 * pull de HU-48 (T9): cuando el evento {@code STUDENT_ENROLLED} no llegó,
 * Roadmap reconcilia contra la fuente de verdad de Courses antes de responder.
 */
public interface CourseParticipantsClient {

    /**
     * Alumnos con matrícula validada de la cohorte, en un solo lote paginado.
     * Vacío = Courses respondió y la cohorte no tiene alumnos validados.
     * Cohorte inexistente en Courses = 404, nunca indisponibilidad.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los {@code studentId} de las matrículas validadas, sin duplicados
     * @throws ParticipantsUnavailableException si Courses no responde
     */
    Set<UUID> validatedStudentIds(UUID courseCohortId);

    /**
     * Profesores asignados a la cohorte en Courses.
     * @param courseCohortId cohorte
     * @return los IDs de profesores asignados, sin duplicados
     */
    default Set<UUID> assignedProfessorIds(UUID courseCohortId) {
        return Set.of();
    }
}
