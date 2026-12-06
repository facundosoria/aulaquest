package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.notifications.dto.ChallengePublishedPayload;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

@SuppressWarnings("unchecked")
class ChallengePublishNotificationServiceTest {

    private final UserNotificationRepository userNotificationRepository = mock(UserNotificationRepository.class);
    private final ProcessedEventRepository processedEventRepository = mock(ProcessedEventRepository.class);
    private final HtmlSanitizer htmlSanitizer = new HtmlSanitizer();
    private final UserNotificationService userNotificationService = mock(UserNotificationService.class);
    private final ChallengePublishNotificationService service =
            new ChallengePublishNotificationService(userNotificationRepository, processedEventRepository,
                    htmlSanitizer, userNotificationService);

    private final UUID eventId = UUID.randomUUID();
    private final UUID docenteId = UUID.randomUUID();
    private final UUID desafioId = UUID.randomUUID();
    private final UUID comisionId = UUID.randomUUID();
    private final UUID studentA = UUID.randomUUID();
    private final UUID studentB = UUID.randomUUID();
    private final Instant dueDate = Instant.parse("2026-10-01T23:59:00Z");

    private EventEnvelope<ChallengePublishedPayload> envelopeWith(final String title,
                                                                  final String customTeacherMessage,
                                                                  final List<UUID> studentUserIds) {
        ChallengePublishedPayload payload = new ChallengePublishedPayload(
                docenteId, desafioId, comisionId, title, dueDate, customTeacherMessage, studentUserIds);
        return new EventEnvelope<>(eventId, "CHALLENGE_PUBLISHED", 1, Instant.now(), "mock-desafios", Organizations.ORG_A, payload);
    }

    private List<UserNotification> processAndCaptureSaved(final EventEnvelope<ChallengePublishedPayload> envelope) {
        when(processedEventRepository.existsById(eventId)).thenReturn(false);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.process(envelope, acknowledgment);

        ArgumentCaptor<List<UserNotification>> captor = ArgumentCaptor.forClass(List.class);
        verify(userNotificationRepository).saveAll(captor.capture());
        verify(acknowledgment).acknowledge();
        return captor.getValue();
    }

    @Test
    void includesCustomTextTitleAndDueDateWhenPresent() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("TP integrador", "Presten atencion al punto 3", List.of(studentA));

        String body = processAndCaptureSaved(envelope).get(0).getBody();

        assertTrue(body.contains("Presten atencion al punto 3"));
        assertTrue(body.contains("TP integrador"));
        assertTrue(body.contains("(Vence: 01/10/2026 23:59)"));
    }

    @Test
    void usesDefaultTemplateWhenCustomTextIsBlank() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("TP integrador", "   ", List.of(studentA));

        String body = processAndCaptureSaved(envelope).get(0).getBody();

        assertTrue(body.startsWith("Nuevo desafío: TP integrador"));
        assertTrue(body.contains("Fecha límite: 01/10/2026 23:59"));
        assertFalse(body.isBlank());
    }

    @Test
    void usesDefaultTemplateWhenCustomTextIsNull() {
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith("TP integrador", null, List.of(studentA));

        String body = processAndCaptureSaved(envelope).get(0).getBody();

        assertTrue(body.contains("TP integrador"));
        assertFalse(body.isBlank());
    }

    @Test
    void sanitizesEmbeddedHtmlInCustomText() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("TP integrador", "<b>Importante</b>: revisen el punto 3", List.of(studentA));

        String body = processAndCaptureSaved(envelope).get(0).getBody();

        assertTrue(body.contains("Importante"));
        assertTrue(body.contains("revisen el punto 3"));
        assertFalse(body.contains("<b>"));
        assertFalse(body.contains("</b>"));
    }

    @Test
    void fallsBackToDefaultTemplateWhenSanitizedTextIsEmpty() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("TP integrador", "<script>alert(1)</script>", List.of(studentA));

        String body = processAndCaptureSaved(envelope).get(0).getBody();

        assertTrue(body.contains("TP integrador"));
        assertFalse(body.contains("<script>"));
        assertFalse(body.isBlank());
    }

    @Test
    void truncatesExcessivelyLongBodyAtColumnLimit() {
        String longTitle = "T".repeat(150);
        String excessivelyLongCustomText = "M".repeat(600);
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith(longTitle, excessivelyLongCustomText, List.of(studentA));

        String body = processAndCaptureSaved(envelope).get(0).getBody();

        assertTrue(body.length() <= UserNotification.BODY_LENGTH);
        assertTrue(body.contains("(Vence: 01/10/2026 23:59)"));
        assertTrue(body.contains("…"));
        assertFalse(body.contains("M".repeat(300)));
    }

    @Test
    void keepsFullDocenteTextWhenTitleAndCustomTextAreIndividuallyValid() {
        String validTitle = "T".repeat(90);
        String validCustomText = "M".repeat(290);
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith(validTitle, validCustomText, List.of(studentA));

        String body = processAndCaptureSaved(envelope).get(0).getBody();

        assertTrue(body.contains(validCustomText));
    }

    @Test
    void keepsFullDocenteTextAtRealWorldMaximums() {
        String maxCustomText = "M".repeat(300);
        String overCapTitle = "T".repeat(200);
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith(overCapTitle, maxCustomText, List.of(studentA));

        UserNotification saved = processAndCaptureSaved(envelope).get(0);

        assertTrue(saved.getTitle().length() <= UserNotification.TITLE_LENGTH);
        assertTrue(saved.getBody().contains(maxCustomText));
        assertTrue(saved.getBody().contains("(Vence: 01/10/2026 23:59)"));
        assertTrue(saved.getBody().length() <= UserNotification.BODY_LENGTH);
    }

    @Test
    void truncatesExcessivelyLongTitleInDefaultTemplateBody() {
        String longTitle = "T".repeat(150);
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith(longTitle, null, List.of(studentA));

        UserNotification saved = processAndCaptureSaved(envelope).get(0);
        String body = saved.getBody();

        assertTrue(body.startsWith("Nuevo desafío: "));
        assertTrue(body.contains(saved.getTitle()));
        assertTrue(body.length() <= UserNotification.BODY_LENGTH);
    }

    @Test
    void createsOneNotificationPerStudent() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("TP integrador", "Ojo con el punto 3", List.of(studentA, studentB));

        List<UserNotification> saved = processAndCaptureSaved(envelope);

        assertEquals(2, saved.size());
        assertTrue(saved.stream().anyMatch(notification -> notification.getUserId().equals(studentA)));
        assertTrue(saved.stream().anyMatch(notification -> notification.getUserId().equals(studentB)));
        assertEquals(desafioId, saved.get(0).getDesafioId());
        assertEquals(docenteId, saved.get(0).getDocenteId());
        assertEquals(comisionId, saved.get(0).getComisionId());
    }

    @Test
    void sanitizesTitleStrippingTagsBeforeSavingAndComposingBody() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("<b>TP</b> integrador<script>alert(1)</script>", null, List.of(studentA));

        UserNotification saved = processAndCaptureSaved(envelope).get(0);

        assertEquals("TP integrador", saved.getTitle());
        assertTrue(saved.getBody().contains("TP integrador"));
        assertFalse(saved.getBody().contains("<"));
    }

    @Test
    void keepsAmpersandInTitleDecodedInsteadOfHtmlEntity() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("TP & Algoritmos", null, List.of(studentA));

        UserNotification saved = processAndCaptureSaved(envelope).get(0);

        assertEquals("TP & Algoritmos", saved.getTitle());
    }

    @Test
    void fallsBackToDefaultTitleWhenTitleIsMarkupOnly() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("<script>alert(1)</script>", null, List.of(studentA));

        UserNotification saved = processAndCaptureSaved(envelope).get(0);

        assertEquals("Nuevo desafío", saved.getTitle());
    }

    @Test
    void fallsBackToDefaultTitleWhenTitleIsNull() {
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith(null, null, List.of(studentA));

        UserNotification saved = processAndCaptureSaved(envelope).get(0);

        assertEquals("Nuevo desafío", saved.getTitle());
    }

    @Test
    void sanitizesAndTruncatesLongMarkupTitleToFitColumn() {
        String longTitle = "<b>" + "T".repeat(150) + "</b>";
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith(longTitle, null, List.of(studentA));

        UserNotification saved = processAndCaptureSaved(envelope).get(0);

        assertTrue(saved.getTitle().length() <= UserNotification.TITLE_LENGTH);
        assertFalse(saved.getTitle().contains("<"));
    }

    @Test
    void skipsAlreadyProcessedEvent() {
        when(processedEventRepository.existsById(eventId)).thenReturn(true);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith("TP integrador", null, List.of(studentA));

        service.process(envelope, acknowledgment);

        verify(acknowledgment).acknowledge();
        verify(userNotificationRepository, never()).saveAll(any());
        verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
    }

    @Test
    void persistsProcessedEventAfterFanOut() {
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith("TP integrador", null, List.of(studentA));
        when(processedEventRepository.existsById(eventId)).thenReturn(false);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        service.process(envelope, acknowledgment);

        ArgumentCaptor<ProcessedEvent> captor = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processedEventRepository).save(captor.capture());
        assertEquals(eventId, captor.getValue().getEventId());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void publishesReceivedForEveryPersistedNotificationSoTheBadgeAndSseReact() {
        EventEnvelope<ChallengePublishedPayload> envelope =
                envelopeWith("TP integrador", "Ojo con el punto 3", List.of(studentA, studentB));

        List<UserNotification> saved = processAndCaptureSaved(envelope);

        verify(userNotificationService, times(2)).publishReceived(any(UserNotification.class));
        for (UserNotification notification : saved) {
            verify(userNotificationService).publishReceived(notification);
        }
    }

    @Test
    void skipsAlreadyProcessedEventWithoutPublishingReceived() {
        when(processedEventRepository.existsById(eventId)).thenReturn(true);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        EventEnvelope<ChallengePublishedPayload> envelope = envelopeWith("TP integrador", null, List.of(studentA));

        service.process(envelope, acknowledgment);

        verify(userNotificationService, never()).publishReceived(any());
    }
}
