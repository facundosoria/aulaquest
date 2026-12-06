package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Doble fijo de pertenencia por cohorte para escenarios BDD del editor.
 * Los pasos Cucumber no procesan {@code @MockitoBean}: este doble mutable
 * se registra {@code @Primary} en {@code BddSpringConfiguration} y cada
 * escenario fija si el profesor es dueño antes de actuar.
 */
public final class FixedOwnershipClient implements CohortOwnershipClient {

    /** Dueño por defecto: los escenarios lo cambian según el caso. */
    private final AtomicBoolean owner = new AtomicBoolean(true);

    @Override
    public boolean isInOrganization(UUID courseCohortId, UUID organizationId) {
        return true;
    }

    @Override
    public boolean isArchived(UUID courseCohortId) {
        return false;
    }

    @Override
    public boolean isOwner(UUID professorId, UUID courseCohortId) {
        return owner.get();
    }

    /**
     * Fija si el profesor es dueño de la cohorte.
     * @param owner true si puede escribir en el roadmap
     */
    public void setOwner(boolean owner) {
        this.owner.set(owner);
    }
}
