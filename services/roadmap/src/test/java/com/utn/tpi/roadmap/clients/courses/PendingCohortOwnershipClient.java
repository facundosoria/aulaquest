package com.utn.tpi.roadmap.clients.courses;

import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Doble pendiente hasta el acta con Courses/Tema 02: el endpoint de
 * pertenencia por cohorte ({@code professorRole}) todavía no está
 * acordado para llamadas servicio a servicio. Siempre señala
 * indisponibilidad para que el editor falle cerrado (T-01.4).
 */
@NoArgsConstructor
public final class PendingCohortOwnershipClient implements CohortOwnershipClient {

    @Override
    public boolean isInOrganization(UUID courseCohortId, UUID organizationId) {
        throw new OwnershipUnavailableException(
                new IllegalStateException("Sin acta de pertenencia con Courses/Tema 02"));
    }

    @Override
    public boolean isArchived(UUID courseCohortId) {
        throw new OwnershipUnavailableException(new IllegalStateException("Estado de la cohorte no disponible"));
    }

    @Override
    public boolean isOwner(UUID professorId, UUID courseCohortId) {
        throw new OwnershipUnavailableException(
                new IllegalStateException("Sin acta de pertenencia con Courses/Tema 02"));
    }
}
