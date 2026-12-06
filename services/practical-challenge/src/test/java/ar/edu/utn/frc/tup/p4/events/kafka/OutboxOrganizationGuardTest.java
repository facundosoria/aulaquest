package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxOrganizationGuardTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);

    private final OutboxOrganizationGuard guard = new OutboxOrganizationGuard(attempts, challenges);

    @Test
    void checksAttemptOwnershipForAttemptEvents() {
        when(attempts.existsByIdAndOrganizationId("attempt-1", ORGANIZATION_ID)).thenReturn(true);

        assertThat(guard.matches(PlatformEventAggregateType.ATTEMPT, "attempt-1", ORGANIZATION_ID)).isTrue();

        verify(attempts).existsByIdAndOrganizationId("attempt-1", ORGANIZATION_ID);
    }

    @Test
    void rejectsMissingOrganizationWithoutQueryingAnAggregate() {
        assertThat(guard.matches(PlatformEventAggregateType.CHALLENGE, "challenge-1", null)).isFalse();

        org.mockito.Mockito.verifyNoInteractions(attempts, challenges);
    }

    @Test
    void acceptsAGlobalCatalogEventOnlyWithoutOrganization() {
        assertThat(guard.matches(PlatformEventAggregateType.CATALOG, "T05_PRACTICES", null)).isTrue();
        assertThat(guard.matches(PlatformEventAggregateType.CATALOG, "T05_PRACTICES", ORGANIZATION_ID)).isFalse();

        org.mockito.Mockito.verifyNoInteractions(attempts, challenges);
    }
}
