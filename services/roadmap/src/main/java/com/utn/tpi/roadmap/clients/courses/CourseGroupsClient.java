package com.utn.tpi.roadmap.clients.courses;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lectura de las comisiones de una cohorte en Courses (HT-10, T-10.2), según
 * el acta {@code docs/contracts/courses-grupos-t-10-1.md}. Roadmap solo lee:
 * nunca crea, modifica ni da de baja comisiones ni membresías.
 */
public interface CourseGroupsClient {

    /**
     * Comisiones activas de la cohorte, ordenadas por nombre (acta §3.1).
     * Vacío = Courses respondió y la cohorte no tiene comisiones.
     * Cohorte inexistente en Courses = 404, nunca indisponibilidad.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return las comisiones
     * @throws GroupsUnavailableException si Courses no responde o rechaza la llamada
     */
    List<CourseGroup> groupsOf(UUID courseCohortId);

    /**
     * Comisiones de cada alumno con matrícula validada (acta §3.2), por lote.
     * Un alumno puede estar en varias o en ninguna (lista vacía).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return comisiones por {@code studentId}
     * @throws GroupsUnavailableException si Courses no responde o rechaza la llamada
     */
    Map<UUID, List<CourseGroup>> groupsByStudent(UUID courseCohortId);
}
