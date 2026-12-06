package com.utn.tpi.roadmap.clients.courses;

import java.util.UUID;

/**
 * Comisión (grupo) de una cohorte en Courses ({@code CohortGroupDto}), reducida
 * a lo que Roadmap usa. El identificador es un UUID estable (acta T-10.1 §2.2).
 * @param id identificador del grupo en Courses
 * @param name nombre visible, por ejemplo {@code 2W1}
 */
public record CourseGroup(UUID id, String name) {
}
