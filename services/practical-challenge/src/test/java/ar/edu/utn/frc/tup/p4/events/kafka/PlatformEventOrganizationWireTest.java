package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pins the actual publisher-to-outbox bytes, not only a hand-built envelope fixture. */
class PlatformEventOrganizationWireTest {
    private static final UUID FIRST = UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b");
    private static final UUID SECOND = UUID.fromString("82000000-0000-4000-8000-000000000002");
    private static final String ATTEMPT = "82000000-0000-4000-8000-000000000003";
    private static final String CHALLENGE = "82000000-0000-4000-8000-000000000004";
    private static final Instant WHEN = Instant.parse("2026-10-28T12:00:00Z");
    private final PlatformEventOutboxRepository repository = mock(PlatformEventOutboxRepository.class);
    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final PlatformEventBusProperties properties = new PlatformEventBusProperties();
    private final EventPublisher publisher = new EventPublisher(properties,
            new PlatformEventOutboxService(repository, properties), challenges, attempts);

    @ParameterizedTest
    @ValueSource(strings = {"PRACTICAL_CONTENT_PERSISTED", "ATTEMPT_FINALIZED", "CHALLENGE_CORRECTED",
            "CHALLENGE_GRADE_RECTIFIED"})
    void everyTenantEventSerializesThePersistedOwnerWithoutRequestContext(String type) {
        for (UUID organization : new UUID[]{FIRST, SECOND}) {
            var challenge = PracticalChallengeEntity.builder().id(CHALLENGE).organizationId(organization).build();
            when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge));
            when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                    .id(ATTEMPT).practicalChallenge(challenge).organizationId(organization).build()));
            publish(type);
        }
        var captured = ArgumentCaptor.forClass(PlatformEventOutboxEntity.class);
        verify(repository, times(2)).save(captured.capture());
        for (var row : captured.getAllValues()) {
            var envelope = PlatformEventOutboxService.wireMapper().readTree(row.getEventBody());
            assertThat(envelope.propertyNames()).containsExactly("event_id", "event_type", "event_version",
                    "timestamp", "producer", "payload", "organization_id");
            assertThat(envelope.get("event_type").stringValue()).isEqualTo(type);
            assertThat(envelope.get("organization_id").stringValue()).isEqualTo(row.getOrganizationId().toString());
            assertThat(envelope.get("payload").has("organization_id")).isFalse();
        }
        assertThat(captured.getAllValues()).extracting(PlatformEventOutboxEntity::getOrganizationId)
                .containsExactly(FIRST, SECOND);
    }

    @Test
    void upgradingLegacyBytesPreservesAllFactFieldsAndDecimalPrecision() {
        String legacy = "{\"event_id\":\"stable\",\"timestamp\":\"" + WHEN
                + "\",\"payload\":{\"quality\":69.999999999999999999,\"label\":\"expected\"}}";
        String upgraded = PlatformEventWire.withOrganization(legacy, FIRST);
        assertThat(upgraded).contains("\"quality\":69.999999999999999999", "\"event_id\":\"stable\"",
                "\"timestamp\":\"" + WHEN + "\"", "\"organization_id\":\"" + FIRST + "\"");
        assertThat(PlatformEventWire.withOrganization(upgraded, FIRST)).isEqualTo(upgraded);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "1", "{}", "\"not-a-uuid\"", "\"82000000-0000-4000-8000-000000000002\""})
    void anExistingConflictingOrganizationIsNeverOverwritten(String organization) {
        assertThatThrownBy(() -> PlatformEventWire.withOrganization("{\"organization_id\":" + organization + "}", FIRST))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("different organizations");
    }

    @Test
    void currentBodiesKeepTheirExactStoredBytes() {
        String current = "{ \"payload\": {\"quality\":8.750e1}, \"organization_id\":\"" + FIRST + "\" }\n";
        assertThat(PlatformEventWire.withOrganization(current, FIRST)).isEqualTo(current);
    }

    @Test
    void globalBacklogGetsExplicitNullButCannotDiscardAnOrganization() {
        assertThat(PlatformEventWire.withOrganization("{\"event_type\":\"PARAMETER_CATALOG_DECLARED\"}", null))
                .contains("\"organization_id\":null");
        assertThatThrownBy(() -> PlatformEventWire.withOrganization("{\"organization_id\":\"" + FIRST + "\"}", null))
                .isInstanceOf(IllegalStateException.class);
    }

    private void publish(String type) {
        switch (type) {
            case "PRACTICAL_CONTENT_PERSISTED" -> publisher.publishPracticalContentPersisted(
                    new PracticalContentPersistedPayload(CHALLENGE, "content"));
            case "ATTEMPT_FINALIZED" -> publisher.publishAttemptFinalized(new AttemptFinalizedPayload(ATTEMPT, WHEN));
            case "CHALLENGE_CORRECTED" -> publisher.publishChallengeCorrected(
                    new ChallengeCorrectedPayload(ATTEMPT, BigDecimal.TEN, "COMPLETED"));
            case "CHALLENGE_GRADE_RECTIFIED" -> publisher.publishGradeRectified(new GradeRectifiedPayload(
                    ATTEMPT, 2, BigDecimal.TEN, new BigDecimal("80.50"), UUID.randomUUID(), "reason", "teacher", WHEN, null));
            default -> throw new IllegalArgumentException(type);
        }
    }
}
