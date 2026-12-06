package com.utn.socialnotifications.chat.incident.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentMessage;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.IncidentMessageRole;
import com.utn.socialnotifications.chat.incident.model.ReportReason;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.message.thread.ContextMessage;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A user report keeps the reported message and its neighbours out of retention. */
class IncidentRetentionOnReportTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    private final ChatIncidentRepository incidents = mock(ChatIncidentRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final IncidentRetentionServiceImpl service = new IncidentRetentionServiceImpl(incidents, messages);

    private final UUID course = UUID.randomUUID();
    private final UUID reporter = UUID.randomUUID();
    private ChatMessage origin;

    @BeforeEach
    void setUp() {
        origin = ChatMessage.builder().id(UUID.randomUUID()).channelId(UUID.randomUUID())
                .author(UUID.randomUUID(), AuthorRole.STUDENT).content("hola").retentionClass(RetentionClass.SOCIAL)
                .moderationStatus(ModerationStatus.ALLOWED).createdAt(AT).publishedAt(AT).build();
        when(incidents.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void aReportOpensAnIncidentAndRetainsTheMessageAndItsNeighbours() {
        final UUID previous = UUID.randomUUID();
        final UUID next = UUID.randomUUID();
        final ThreadContext context = new ThreadContext(Optional.empty(), Optional.of(line(previous)),
                Optional.of(line(next)));

        final ChatIncident incident = service.retainOnUserReport(origin, course, reporter, ReportReason.HARASSMENT,
                "me molesta", context);

        assertThat(incident.getReason()).isEqualTo(ChatIncidentReason.USER_REPORT);
        assertThat(incident.getStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);
        assertThat(incident.getReporterId()).isEqualTo(reporter);
        assertThat(incident.getReportReason()).isEqualTo(ReportReason.HARASSMENT);
        assertThat(incident.getReportComment()).isEqualTo("me molesta");
        assertThat(incident.getRetainedMessages()).extracting(ChatIncidentMessage::getRole)
                .containsExactly(IncidentMessageRole.ORIGIN, IncidentMessageRole.PREVIOUS_CONTEXT,
                        IncidentMessageRole.NEXT_CONTEXT);
        verify(messages).updateRetainedByIncident(Set.of(origin.getId(), previous, next), true);
    }

    @Test
    void neighboursWithoutIdOrRepeatingTheMessageAreNotRetainedTwice() {
        final ThreadContext context = new ThreadContext(Optional.empty(), Optional.of(line(null)),
                Optional.of(line(origin.getId())));

        final ChatIncident incident = service.retainOnUserReport(origin, course, reporter, ReportReason.SPAM, null,
                context);

        assertThat(incident.getRetainedMessages()).hasSize(1);
        verify(messages).updateRetainedByIncident(eq(Set.of(origin.getId())), eq(true));
    }

    @Test
    void withoutContextOnlyTheMessageIsRetained() {
        final ChatIncident incident = service.retainOnUserReport(origin, course, reporter, ReportReason.SPAM, null,
                null);

        assertThat(incident.getRetainedMessages()).hasSize(1);
    }

    @Test
    void aReportNeedsTheMessageCourseReporterAndReason() {
        assertThrows(NullPointerException.class,
                () -> service.retainOnUserReport(null, course, reporter, ReportReason.SPAM, null, null));
        assertThrows(NullPointerException.class,
                () -> service.retainOnUserReport(origin, null, reporter, ReportReason.SPAM, null, null));
        assertThrows(NullPointerException.class,
                () -> service.retainOnUserReport(origin, course, null, ReportReason.SPAM, null, null));
        assertThrows(NullPointerException.class,
                () -> service.retainOnUserReport(origin, course, reporter, null, null, null));
    }

    private static ContextMessage line(final UUID id) {
        return new ContextMessage(id, UUID.randomUUID(), AuthorRole.STUDENT, "texto", AT);
    }
}
