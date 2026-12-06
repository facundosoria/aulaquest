package com.utn.tpi.roadmap.clients.courses;

import java.util.UUID;

/**
 * Política de IA de la cohorte en Courses ({@code ai_enabled}, #332).
 * Es la fuente autoritativa del permiso de curso: Roadmap solo la combina
 * con la marca del nodo. Una política inaccesible no concede permiso.
 */
public interface CourseAiPolicyClient {

    /**
     * Indica si la cohorte tiene habilitadas las funciones de IA.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return true si Courses informa {@code ai_enabled=true}
     * @throws CourseAiPolicyUnavailableException si Courses no responde
     */
    boolean isAiEnabled(UUID courseCohortId);
}
