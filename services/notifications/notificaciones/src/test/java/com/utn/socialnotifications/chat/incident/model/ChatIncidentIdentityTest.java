package com.utn.socialnotifications.chat.incident.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** An incident and the messages it retains are told apart by their ids alone. */
class ChatIncidentIdentityTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    @Test
    void aResolvedIncidentCanBeRebuiltFromStorage() {
        final UUID id = UUID.randomUUID();
        final UUID resolver = UUID.randomUUID();

        final ChatIncident incident = incident(id).withResolvedAt(AT).withResolvedBy(resolver)
                .withResolutionNotes("sin incumplimiento").build();

        assertThat(incident.getResolvedAt()).isEqualTo(AT);
        assertThat(incident.getResolvedBy()).isEqualTo(resolver);
        assertThat(incident.getResolutionNotes()).isEqualTo("sin incumplimiento");
        assertThat(incident.getOrganizationId()).isNull();
    }

    @Test
    void twoIncidentsAreTheSameWhenTheirIdsAre() {
        final UUID id = UUID.randomUUID();
        final ChatIncident incident = incident(id).build();

        assertThat(incident).isEqualTo(incident).isEqualTo(incident(id).withResolutionNotes("otra").build())
                .hasSameHashCodeAs(incident(id).build())
                .isNotEqualTo(incident(UUID.randomUUID()).build())
                .isNotEqualTo("incident");
    }

    @Test
    void aRetainedMessageBelongsToItsIncidentAndIsTheSameWhenItsIdIs() {
        final ChatIncident incident = incident(UUID.randomUUID()).build();
        final UUID message = UUID.randomUUID();

        final ChatIncidentMessage retained = incident.addRetainedMessage(message, IncidentMessageRole.ORIGIN);

        assertThat(retained.getId()).isNotNull();
        assertThat(retained.getIncident()).isSameAs(incident);
        assertThat(retained.getMessageId()).isEqualTo(message);
        assertThat(retained.getRole()).isEqualTo(IncidentMessageRole.ORIGIN);
        assertThat(retained.getCreatedAt()).isNotNull();
        assertThat(retained).isEqualTo(retained).hasSameHashCodeAs(retained)
                .isNotEqualTo(incident.addRetainedMessage(UUID.randomUUID(), IncidentMessageRole.NEXT_CONTEXT))
                .isNotEqualTo("message");
    }

    private static ChatIncident.Builder incident(final UUID id) {
        return ChatIncident.builder().withId(id).withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT).withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.SPAM).withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID()).withOpenedAt(AT);
    }
}
