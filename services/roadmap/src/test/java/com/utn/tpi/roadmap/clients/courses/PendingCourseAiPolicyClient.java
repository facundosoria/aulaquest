package com.utn.tpi.roadmap.clients.courses;

import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Doble pendiente de la política de IA de la cohorte (#332). Existe para que
 * los contextos que usan Courses en modo {@code stub} puedan arrancar aunque
 * el cliente HTTP no esté publicado. Siempre señala indisponibilidad para que
 * el gate falle cerrado y la consulta de autoría responda 503.
 */
@NoArgsConstructor
public final class PendingCourseAiPolicyClient implements CourseAiPolicyClient {

    @Override
    public boolean isAiEnabled(UUID courseCohortId) {
        throw new CourseAiPolicyUnavailableException(
                new IllegalStateException("Política de IA de Courses no disponible en modo stub"));
    }
}
