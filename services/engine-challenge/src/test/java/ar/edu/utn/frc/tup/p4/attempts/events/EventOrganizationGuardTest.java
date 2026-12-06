package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.error.MissingEventOrganizationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Tenant validation for events consumed by the engine. */
@ExtendWith(MockitoExtension.class)
class EventOrganizationGuardTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID CHALLENGE_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

    @Mock
    private ChallengeRepository challenges;
    @Mock
    private AttemptRepository attempts;

    private EventOrganizationGuard guard;

    @BeforeEach
    void setUp() {
        guard = new EventOrganizationGuard(challenges, attempts);
    }

    @Test
    void rejectsAnEventWithoutOrganizationBeforeLookingUpItsRow() {
        assertThatThrownBy(() -> guard.requireChallenge(JSON.readTree("{\"event_id\":\"event\"}"), CHALLENGE_ID))
                .isInstanceOf(MissingEventOrganizationException.class);

        verifyNoInteractions(challenges, attempts);
    }

    @Test
    void rejectsNullAndMalformedOrganizations() {
        for (String organization : new String[] {"null", "\"not-a-uuid\"", "\"1-1-1-1-1\""}) {
            assertThatThrownBy(() -> guard.requireAttempt(
                    JSON.readTree("{\"organization_id\":" + organization + "}"), UUID.randomUUID()))
                    .isInstanceOf(MissingEventOrganizationException.class);
        }

        verifyNoInteractions(challenges, attempts);
    }

    @Test
    void permitsAnEventThatNamesTheRowOrganization() {
        ChallengeEntity challenge = ChallengeEntity.builder().id(CHALLENGE_ID)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        guard.requireChallenge(envelope(TestOrganizations.TEST_ORGANIZATION_ID), CHALLENGE_ID);

        verify(challenges).findById(CHALLENGE_ID);
    }

    @Test
    void rejectsAnEventThatNamesAnotherOrganization() {
        ChallengeEntity challenge = ChallengeEntity.builder().id(CHALLENGE_ID)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> guard.requireChallenge(envelope(TestOrganizations.OTHER_ID), CHALLENGE_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization does not match the organization of its row");
    }

    private static JsonNode envelope(String organizationId) {
        return JSON.readTree("{\"event_id\":\"event\",\"organization_id\":\"" + organizationId + "\"}");
    }
}
