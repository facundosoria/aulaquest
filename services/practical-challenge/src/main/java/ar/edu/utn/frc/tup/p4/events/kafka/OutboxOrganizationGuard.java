package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Guards pending outbox work by its aggregate owner. */
@Component
@RequiredArgsConstructor
public class OutboxOrganizationGuard {

    /** Attempt ownership lookup. */
    private final AttemptJpaRepository attempts;
    /** Challenge ownership lookup. */
    private final PracticalChallengeJpaRepository challenges;

    /**
     * Checks an outbox aggregate against its current persisted owner.
     * @param aggregateType local aggregate kind
     * @param aggregateId local aggregate identifier
     * @param organizationId organization persisted on the outbox row
     * @return whether the aggregate still belongs to the stored organization
     */
    public boolean matches(PlatformEventAggregateType aggregateType, String aggregateId, UUID organizationId) {
        if (aggregateType == PlatformEventAggregateType.CATALOG) {
            return organizationId == null;
        }
        if (organizationId == null) {
            return false;
        }
        return switch (aggregateType) {
            case ATTEMPT -> attempts.existsByIdAndOrganizationId(aggregateId, organizationId);
            case CHALLENGE -> challenges.existsByIdAndOrganizationId(aggregateId, organizationId);
            case CATALOG -> false;
        };
    }
}
