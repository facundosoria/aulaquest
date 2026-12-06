package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.events.CorrectionDueSoonPayload;
import ar.edu.utn.frc.tup.p4.events.CorrectionHandedToAiPayload;
import ar.edu.utn.frc.tup.p4.events.CorrectionWithoutSuggestionPayload;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * HU96 - Los avisos al profesor viajan con los tipos, los campos y el topico acordados con Social y
 * Notificaciones (Tema 11) el 18/10.
 */
@ExtendWith(MockitoExtension.class)
class CorrectionNoticeWriterTest {

    private static final Instant NOW = Instant.parse("2026-10-20T15:00:00Z");

    private static final Instant DUE = Instant.parse("2026-10-21T15:00:00Z");

    private static final String PROFESSOR = "8f14e45f-ceea-467a-9575-1a2b3c4d5e6f";

    private static final UUID EVENT_ID = UUID.randomUUID();

    @Mock
    private OutboxEventWriter outbox;

    private CorrectionNoticeWriter writer;

    private final CorrectionNoticeWriter.Audience audience = new CorrectionNoticeWriter.Audience(PROFESSOR,
            UUID.randomUUID(), UUID.randomUUID(), TestOrganizations.PRIMARY);

    @BeforeEach
    void setUp() {
        writer = new CorrectionNoticeWriter(outbox, HandoffTestSettings.withNotifications(true));
        lenient().when(outbox.write(any(), anyString())).thenReturn(OutboxEventEntity.builder().eventId(EVENT_ID).build());
    }

    @Test
    @DisplayName("HU96 CA1 - el preaviso va a notifications.events, con clave el profesor y la fecha en hora de Argentina")
    void dueSoonGoesToNotifications() {
        assertThat(writer.writeDueSoon(audience, 3, DUE, NOW)).contains(EVENT_ID);

        final OutboxEventWriter.PendingEvent event = captured();
        assertThat(event.eventType()).isEqualTo(CorrectionNoticeWriter.DUE_SOON);
        assertThat(event.key()).isEqualTo(PROFESSOR);
        assertThat(event.aggregateId()).isEqualTo(audience.contentId().toString());
        final CorrectionDueSoonPayload payload = (CorrectionDueSoonPayload) event.payload();
        assertThat(payload.recipientUserId()).isEqualTo(PROFESSOR);
        assertThat(payload.pendingCount()).isEqualTo(3);
        assertThat(payload.teacherDueAt()).isEqualTo(DUE);
        assertThat(payload.teacherDueAtLabel()).isEqualTo("21/10 a las 12:00");
        assertThat(payload.targetUrl()).isEqualTo("/challenges/theoretical/corrections");
    }

    @Test
    @DisplayName("HU96 CA2 - los dos avisos del traspaso tienen su tipo y su contador")
    void handoffNoticesHaveTheirOwnType() {
        writer.writeHandedToAi(audience, 2, DUE, NOW);
        final OutboxEventWriter.PendingEvent withSuggestion = captured();
        assertThat(withSuggestion.eventType()).isEqualTo(CorrectionNoticeWriter.HANDED_TO_AI);
        assertThat(((CorrectionHandedToAiPayload) withSuggestion.payload()).withSuggestionCount()).isEqualTo(2);

        writer.writeWithoutSuggestion(audience, 1, DUE, NOW);
        final ArgumentCaptor<OutboxEventWriter.PendingEvent> all = ArgumentCaptor.forClass(OutboxEventWriter.PendingEvent.class);
        verify(outbox, times(2)).write(all.capture(), eq("notifications.events"));
        final OutboxEventWriter.PendingEvent withoutSuggestion = all.getAllValues().get(1);
        assertThat(withoutSuggestion.eventType()).isEqualTo(CorrectionNoticeWriter.WITHOUT_SUGGESTION);
        assertThat(((CorrectionWithoutSuggestionPayload) withoutSuggestion.payload()).withoutSuggestionCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU96 - el desafio viaja como su id, o null si el cuestionario no tiene, nunca el texto \"null\"")
    void challengeIdIsTheIdOrNull() {
        writer.writeHandedToAi(audience, 1, DUE, NOW);
        writer.writeWithoutSuggestion(new CorrectionNoticeWriter.Audience(PROFESSOR, null, UUID.randomUUID(),
                TestOrganizations.PRIMARY), 1, DUE, NOW);

        final ArgumentCaptor<OutboxEventWriter.PendingEvent> all = ArgumentCaptor.forClass(OutboxEventWriter.PendingEvent.class);
        verify(outbox, times(2)).write(all.capture(), eq("notifications.events"));
        assertThat(((CorrectionHandedToAiPayload) all.getAllValues().get(0).payload()).challengeId())
                .isEqualTo(audience.challengeId().toString());
        final OutboxEventWriter.PendingEvent withoutChallenge = all.getAllValues().get(1);
        assertThat(((CorrectionWithoutSuggestionPayload) withoutChallenge.payload()).challengeId()).isNull();
        assertThat(withoutChallenge.organizationId()).isEqualTo(TestOrganizations.PRIMARY);
    }

    @Test
    @DisplayName("HU96 - un autor que no es UUID no recibe aviso: Notificaciones lo lee como recipient_user_id")
    void skipsInvalidRecipient() {
        final CorrectionNoticeWriter.Audience invalid = new CorrectionNoticeWriter.Audience("42", UUID.randomUUID(),
                UUID.randomUUID(), TestOrganizations.PRIMARY);

        assertThat(writer.writeDueSoon(invalid, 1, DUE, NOW)).isEqualTo(Optional.empty());
        assertThat(writer.writeHandedToAi(invalid, 1, DUE, NOW)).isEmpty();
        verify(outbox, never()).write(any(), anyString());
    }

    @Test
    @DisplayName("HU96 - el payload viaja con las claves exactas del acuerdo con Notificaciones, sin datos del alumno")
    void payloadKeysMatchTheAgreement() {
        final JsonMapper mapper = JsonMapper.builder().build();
        assertThat(keys(mapper.valueToTree(new CorrectionDueSoonPayload(PROFESSOR, "c", "k", "/u", 1, DUE, "l"))))
                .containsExactly("challenge_id", "content_id", "pending_count", "recipient_user_id", "target_url",
                        "teacher_due_at", "teacher_due_at_label");
        assertThat(keys(mapper.valueToTree(new CorrectionHandedToAiPayload(PROFESSOR, "c", "k", "/u", 1, DUE, "l"))))
                .containsExactly("challenge_id", "content_id", "editable_until", "editable_until_label",
                        "recipient_user_id", "target_url", "with_suggestion_count");
        assertThat(keys(mapper.valueToTree(new CorrectionWithoutSuggestionPayload(PROFESSOR, "c", "k", "/u", 1, DUE, "l"))))
                .containsExactly("challenge_id", "content_id", "editable_until", "editable_until_label",
                        "recipient_user_id", "target_url", "without_suggestion_count");
    }

    private OutboxEventWriter.PendingEvent captured() {
        final ArgumentCaptor<OutboxEventWriter.PendingEvent> event = ArgumentCaptor.forClass(OutboxEventWriter.PendingEvent.class);
        verify(outbox).write(event.capture(), eq("notifications.events"));
        return event.getValue();
    }

    private static Set<String> keys(final JsonNode node) {
        return new TreeSet<>(node.propertyNames());
    }
}
