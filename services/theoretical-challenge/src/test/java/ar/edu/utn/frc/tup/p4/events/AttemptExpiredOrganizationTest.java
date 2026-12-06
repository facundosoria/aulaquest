package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** HU112 CA7 / BDD 6 - An event can act only on rows of its asserted organization. */
class AttemptExpiredOrganizationTest {

    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final EvaluationService evaluations = mock(EvaluationService.class);
    private final ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
    private final DraftAttemptRepository drafts = mock(DraftAttemptRepository.class);

    private final UUID attempt = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();

    @BeforeEach
    void anExpirableAttempt() {
        when(evaluations.expire(any(), any(), any())).thenReturn(true);
    }

    private AttemptExpiredHandler handler() {
        final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new AttemptExpiredHandler(mapper, new PlatformEventProperties(), evaluations, processed, drafts,
                new EventOrganizationCheck(), clock);
    }

    private String envelope(final String organizationField) {
        return """
                {"event_id": "%s", "event_type": "ATTEMPT_EXPIRED", "event_version": 1,
                 "timestamp": "2026-10-20T11:00:00Z", "producer": "tema-03-challenges-service",%s
                 "payload": {"id_attempt": "%s", "content_type": "THEORETICAL"}}
                """.formatted(event, organizationField, attempt);
    }

    private static String org(final UUID organization) {
        return " \"organization_id\": \"" + organization + "\",";
    }

    @Test
    @DisplayName("HU112 BDD 6: an event from one organization cannot close another organization's attempt")
    void anEventOfAnotherOrganizationChangesNothing() {
        when(drafts.findOrganizationIdByDeliveryId(attempt)).thenReturn(Optional.of(TestOrganizations.OTHER));

        assertThat(handler().handle(envelope(org(TestOrganizations.PRIMARY)))).isFalse();

        verifyNoInteractions(evaluations, processed);
    }

    @Test
    @DisplayName("HU112 CA7: a missing event organization raises an error before the attempt lookup")
    void anEventWithoutOrganizationIsRejectedForRetry() {
        assertThatThrownBy(() -> handler().handle(envelope("")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization_id is required");

        verifyNoInteractions(drafts, evaluations, processed);
    }

    @Test
    @DisplayName("HU112 CA7: a header that disagrees with the envelope raises a contract error")
    void aHeaderThatDisagreesWithTheEnvelopeIsRejected() {
        assertThatThrownBy(() -> handler().handle(envelope(org(TestOrganizations.PRIMARY)),
                TestOrganizations.OTHER_HEADER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization_id differs between envelope and header");

        verifyNoInteractions(drafts, evaluations, processed);
    }

    @Test
    @DisplayName("HU112 CA7: a valid header supplies the organization when the envelope omits it")
    void aValidHeaderSuppliesTheOrganization() {
        when(drafts.findOrganizationIdByDeliveryId(attempt)).thenReturn(Optional.of(TestOrganizations.PRIMARY));

        assertThat(handler().handle(envelope(""), TestOrganizations.PRIMARY_HEADER)).isTrue();

        verify(processed).saveAndFlush(any(ProcessedEventEntity.class));
    }

    @Test
    @DisplayName("HU112 CA7: the local organization is recorded as the idempotency key")
    void theSameOrganizationAppliesAndRecordsPerOrganization() {
        when(drafts.findOrganizationIdByDeliveryId(attempt)).thenReturn(Optional.of(TestOrganizations.OTHER));

        assertThat(handler().handle(envelope(org(TestOrganizations.OTHER)), TestOrganizations.OTHER_HEADER)).isTrue();

        verify(processed).existsById(new ProcessedEventEntity.Key(TestOrganizations.OTHER, event));
        final ArgumentCaptor<ProcessedEventEntity> saved = ArgumentCaptor.forClass(ProcessedEventEntity.class);
        verify(processed).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(TestOrganizations.OTHER);
        assertThat(saved.getValue().getEventId()).isEqualTo(event);
    }

    @Test
    @DisplayName("HU112 CA7: the same event id remains independent across organizations")
    void theSameEventIdInTwoOrganizationsIsTwoFacts() {
        when(drafts.findOrganizationIdByDeliveryId(attempt)).thenReturn(Optional.of(TestOrganizations.OTHER));
        when(processed.existsById(new ProcessedEventEntity.Key(TestOrganizations.PRIMARY, event))).thenReturn(true);

        assertThat(handler().handle(envelope(org(TestOrganizations.OTHER)))).isTrue();

        verify(processed).existsById(new ProcessedEventEntity.Key(TestOrganizations.OTHER, event));
        verify(processed, never()).existsById(new ProcessedEventEntity.Key(TestOrganizations.PRIMARY, event));
    }

    @Test
    @DisplayName("HU112 CA7: a malformed event organization raises a contract error")
    void aMalformedOrganizationIsRejected() {
        assertThatThrownBy(() -> handler().handle(envelope(" \"organization_id\": \"invalid\",")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization_id is invalid");

        verifyNoInteractions(drafts, evaluations, processed);
    }
}
