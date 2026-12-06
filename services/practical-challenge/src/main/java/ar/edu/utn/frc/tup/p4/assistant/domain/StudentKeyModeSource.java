package ar.edu.utn.frc.tup.p4.assistant.domain;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.StudentKeyMode;

import java.util.UUID;

/**
 * Puerto que consulta al servicio llm el modo de clave propia de un curso.
 */
public interface StudentKeyModeSource {

    /**
     * Reads the course mode. An absent policy is SYSTEM_ONLY; a failed or
     * invalid lookup is UNRESOLVED.
     * @param organizationId organizacion del intento
     * @param courseCohortId cohorte del intento, o null
     * @return el modo del curso, nunca null
     */
    StudentKeyMode practiceMode(UUID organizationId, String courseCohortId);
}
