package com.utn.tpi.roadmap.clients.courses;

import java.util.UUID;

/**
 * Pertenencia de un profesor a una cohorte (HU-01, T-01.4).
 * Interfaz única del contrato: cambiar el doble por el cliente real
 * no toca a los consumidores.
 */
public interface CohortOwnershipClient {

    /**
     * Confirma que Courses expone la cohorte dentro de la organización de la llamada.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param organizationId organización confiable del contexto de la llamada
     * @return true si la cohorte existe y es visible en esa organización
     * @throws OwnershipUnavailableException si Courses no responde o rechaza el scope
     */
    boolean isInOrganization(UUID courseCohortId, UUID organizationId);

    /**
     * Consulta el estado vigente de la cohorte en Courses.
     * @param courseCohortId cohorte de la organización actual
     * @return true si Courses la informa como archivada
     * @throws OwnershipUnavailableException si no se puede verificar el estado
     */
    boolean isArchived(UUID courseCohortId);

    /**
     * Indica si el profesor es dueño (PROFESSOR o MANAGER) de la cohorte.
     * @param professorId profesor (X-User-Id)
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return true si puede escribir en el roadmap de la cohorte
     * @throws OwnershipUnavailableException si Courses no responde
     */
    boolean isOwner(UUID professorId, UUID courseCohortId);
}
