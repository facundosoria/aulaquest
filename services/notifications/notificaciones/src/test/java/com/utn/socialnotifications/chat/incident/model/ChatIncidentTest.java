package com.utn.socialnotifications.chat.incident.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.incident.exception.InvalidIncidentStateTransitionException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ChatIncident} domain entity and lifecycle transitions (HU 5/3 - T01, BR-01, BR-03).
 */
@DisplayName("ChatIncident Entity and Lifecycle Transitions (HU 5/3 - T01)")
class ChatIncidentTest {

    @Test
    @DisplayName("An incident is created in ABIERTO status with origin message and context")
    void incidentIsCreatedOpenWithOriginAndContext() {
        final UUID courseId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final UUID originMessageId = UUID.randomUUID();
        final UUID prevMessageId = UUID.randomUUID();
        final UUID nextMessageId = UUID.randomUUID();
        final UUID reporterId = UUID.randomUUID();

        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOriginMessageId(originMessageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .build();

        assertThat(incident.getStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);
        assertThat(incident.getCourseId()).isEqualTo(courseId);
        assertThat(incident.getChannelId()).isEqualTo(channelId);
        assertThat(incident.getOriginMessageId()).isEqualTo(originMessageId);
        assertThat(incident.getReporterId()).isEqualTo(reporterId);
        assertThat(incident.getReason()).isEqualTo(ChatIncidentReason.USER_REPORT);
        assertThat(incident.getOpenedAt()).isNotNull();
        assertThat(incident.getResolvedAt()).isNull();
        assertThat(incident.getResolvedBy()).isNull();

        incident.addRetainedMessage(originMessageId, IncidentMessageRole.ORIGIN);
        incident.addRetainedMessage(prevMessageId, IncidentMessageRole.PREVIOUS_CONTEXT);
        incident.addRetainedMessage(nextMessageId, IncidentMessageRole.NEXT_CONTEXT);

        assertThat(incident.getRetainedMessages()).hasSize(3);
        assertThat(incident.getRetainedMessages())
                .extracting(ChatIncidentMessage::getRole)
                .containsExactlyInAnyOrder(
                        IncidentMessageRole.ORIGIN,
                        IncidentMessageRole.PREVIOUS_CONTEXT,
                        IncidentMessageRole.NEXT_CONTEXT);
    }

    @Test
    @DisplayName("BR-03: Attempting to associate duplicate roles in the same incident is rejected")
    void attachingDuplicateRoleThrowsException() {
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.MODERATION_BLOCK)
                .build();

        incident.addRetainedMessage(UUID.randomUUID(), IncidentMessageRole.PREVIOUS_CONTEXT);

        assertThatThrownBy(() -> incident.addRetainedMessage(UUID.randomUUID(), IncidentMessageRole.PREVIOUS_CONTEXT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Incident already has a message with role PREVIOUS_CONTEXT");
    }

    @Test
    @DisplayName("An open incident transitions to RESUELTO successfully")
    void openIncidentTransitionsToResolved() {
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT)
                .build();

        final UUID resolverId = UUID.randomUUID();
        final Instant resolvedAt = Instant.now();

        incident.resolve(resolverId, resolvedAt);

        assertThat(incident.getStatus()).isEqualTo(ChatIncidentStatus.RESUELTO);
        assertThat(incident.getResolvedBy()).isEqualTo(resolverId);
        assertThat(incident.getResolvedAt()).isEqualTo(resolvedAt);
    }

    @Test
    @DisplayName("BR-01: A resolved incident cannot be reopened")
    void resolvedIncidentCannotBeReopened() {
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT)
                .build();

        incident.resolve(UUID.randomUUID(), Instant.now());

        assertThatThrownBy(incident::reopen)
                .isInstanceOf(InvalidIncidentStateTransitionException.class)
                .hasMessageContaining("cannot transition from RESUELTO to ABIERTO");
    }

    @Test
    @DisplayName("BR-01: A resolved incident cannot be resolved again")
    void resolvedIncidentCannotBeResolvedAgain() {
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.MODERATION_BLOCK)
                .build();

        incident.resolve(UUID.randomUUID(), Instant.now());

        assertThatThrownBy(() -> incident.resolve(UUID.randomUUID(), Instant.now()))
                .isInstanceOf(InvalidIncidentStateTransitionException.class)
                .hasMessageContaining("cannot transition from RESUELTO to RESUELTO");
    }

    @Test
    @DisplayName("Resolving an incident requires a non-null resolver ID")
    void resolvingWithoutResolverThrowsException() {
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT)
                .build();

        assertThatThrownBy(() -> incident.resolve(null, Instant.now()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("resolvedBy must not be null");
    }

    @Test
    @DisplayName("Building an incident without mandatory fields throws NullPointerException")
    void buildingWithoutMandatoryFieldsThrowsException() {
        assertThatThrownBy(() -> ChatIncident.builder()
                .withChannelId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT)
                .build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("courseId must not be null");

        assertThatThrownBy(() -> ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT)
                .build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("channelId must not be null");

        assertThatThrownBy(() -> ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT)
                .build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("originMessageId must not be null");

        assertThatThrownBy(() -> ChatIncident.builder()
                .withCourseId(UUID.randomUUID())
                .withChannelId(UUID.randomUUID())
                .withOriginMessageId(UUID.randomUUID())
                .build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("reason must not be null");
    }
}
