package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.support.KafkaInboxTestExecutor;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.events.MailEventPayloads.MailDeliveryResult;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationProgress;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationsClassified;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationEventHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.annotation.KafkaListener;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Verifies the invitation events against the payloads written in the shared contract. */
@ExtendWith(MockitoExtension.class)
class InvitationConsumersTest {

    private static final String EVENT_ID = "4b0f5c7e-0000-0000-0000-0000000000aa";

    private static final String ENTRY_ID = "11111111-1111-1111-1111-111111111111";

    private static final String COHORT_ID = "22222222-2222-2222-2222-222222222222";

    @Mock
    private InvitationEventHandler handler;

    private CohortInvitationsClassifiedConsumer classifiedConsumer;

    private CohortInvitationProgressConsumer progressConsumer;

    private MailDeliveryResultConsumer deliveryConsumer;

    @BeforeEach
    void setUp() {
        InvitationEnvelopeReader reader = new InvitationEnvelopeReader(new KafkaEventWire());
        classifiedConsumer = new CohortInvitationsClassifiedConsumer(reader, handler,
                KafkaInboxTestExecutor.executingEffects());
        progressConsumer = new CohortInvitationProgressConsumer(reader, handler,
                KafkaInboxTestExecutor.executingEffects());
        deliveryConsumer = new MailDeliveryResultConsumer(reader, handler,
                KafkaInboxTestExecutor.executingEffects());
    }

    private String envelope(String eventType, int version, String producer, String payload) {
        return """
                {"event_id":"%s","event_type":"%s","event_version":%d,
                 "timestamp":"2026-10-05T12:00:00Z","producer":"%s","organization_id":"%s","payload":%s}
                """.formatted(EVENT_ID, eventType, version, producer, TestOrganization.ID, payload);
    }

    private String classified(String producer) {
        return envelope("COHORT_INVITATIONS_CLASSIFIED", 1, producer, """
                {"batch_id":"33333333-3333-3333-3333-333333333333","course_cohort_id":"%s",
                 "entries":[{"roster_entry_id":"%s","kind":"NEW","reason":null,
                             "expires_at":"2026-10-08T12:00:00Z"}]}
                """.formatted(COHORT_ID, ENTRY_ID));
    }

    private String withoutOrganization(String message) {
        return message.replace("\"organization_id\":\"" + TestOrganization.ID + "\",", "");
    }

    @Test
    void rejectsAnEventWithoutOrganizationInsteadOfAssumingOne() {
        String classified = withoutOrganization(classified("tema-01-users-service"));
        String delivery = withoutOrganization(envelope("MAIL_DELIVERY_RESULT", 1, "tema-11-social-notifications",
                "{}"));
        String progress = withoutOrganization(envelope("COHORT_INVITATION_PROGRESS", 1, "tema-01-users-service",
                "{}"));

        assertThrows(IllegalArgumentException.class, () -> classifiedConsumer.consume(classified));
        assertThrows(IllegalArgumentException.class, () -> deliveryConsumer.consume(delivery));
        assertThrows(IllegalArgumentException.class, () -> progressConsumer.consume(progress));
        verifyNoInteractions(handler);
    }

    // --- E2 ----------------------------------------------------------------

    @Test
    void appliesTheClassificationOfABatch() {
        classifiedConsumer.consume(classified("tema-01-users-service"));

        ArgumentCaptor<CohortInvitationsClassified> captor =
                ArgumentCaptor.forClass(CohortInvitationsClassified.class);
        verify(handler).classified(any(UUID.class), captor.capture());
        CohortInvitationsClassified payload = captor.getValue();
        assertEquals(UUID.fromString(COHORT_ID), payload.courseCohortId());
        assertEquals(1, payload.entries().size());
        assertEquals("NEW", payload.entries().get(0).kind());
        assertEquals(Instant.parse("2026-10-08T12:00:00Z"), payload.entries().get(0).expiresAt());
    }

    private Boolean mailQueuedRead(String entryFields) {
        classifiedConsumer.consume(envelope("COHORT_INVITATIONS_CLASSIFIED", 1, "tema-01-users-service", """
                {"batch_id":"33333333-3333-3333-3333-333333333333","course_cohort_id":"%s",
                 "entries":[{"roster_entry_id":"%s","kind":"NEW","reason":null,
                             "expires_at":"2026-10-08T12:00:00Z"%s}]}
                """.formatted(COHORT_ID, ENTRY_ID, entryFields)));
        ArgumentCaptor<CohortInvitationsClassified> captor =
                ArgumentCaptor.forClass(CohortInvitationsClassified.class);
        verify(handler).classified(any(UUID.class), captor.capture());
        return captor.getValue().entries().get(0).mailQueued();
    }

    @Test
    void readsTheOptionalMailQueuedFlagOfAnEntry() {
        assertEquals(Boolean.FALSE, mailQueuedRead(",\"mail_queued\":false"));
    }

    @Test
    void readsAnEntryWithoutMailQueuedAsUnknownAndToleratesOtherFields() {
        assertNull(mailQueuedRead(",\"something_new\":1"));
    }

    @Test
    void passesTheEventIdSoRedeliveriesCanBeDetected() {
        classifiedConsumer.consume(classified("tema-01-users-service"));

        verify(handler).classified(org.mockito.ArgumentMatchers.eq(UUID.fromString(EVENT_ID)), any());
    }

    @Test
    void ignoresTheOtherEventTypesOfTheSharedUsersTopic() {
        classifiedConsumer.consume(envelope("STUDENT_REGISTERED", 1, "tema-01-users-service", "{}"));
        classifiedConsumer.consume(envelope("COHORT_INVITATION_PROGRESS", 1, "tema-01-users-service", "{}"));

        verifyNoInteractions(handler);
    }

    @Test
    void rejectsAnEventSentByAnotherProducer() {
        String spoofed = classified("tema-02-cursos-matricula");

        assertThrows(IllegalArgumentException.class, () -> classifiedConsumer.consume(spoofed));

        verify(handler, never()).classified(any(), any());
    }

    @Test
    void rejectsTheOldProducerNameOfTheUsersService() {
        String old = classified("tema-01-users");

        assertThrows(IllegalArgumentException.class, () -> classifiedConsumer.consume(old));
    }

    @Test
    void rejectsAnUnsupportedEventVersion() {
        String future = envelope("COHORT_INVITATIONS_CLASSIFIED", 2, "tema-01-users-service", "{}");

        assertThrows(IllegalArgumentException.class, () -> classifiedConsumer.consume(future));
    }

    @Test
    void rejectsAMalformedMessageAndAMissingPayload() {
        assertThrows(IllegalArgumentException.class, () -> classifiedConsumer.consume("not json"));
        String noPayload = """
                {"event_id":"%s","event_type":"COHORT_INVITATIONS_CLASSIFIED","event_version":1,
                 "timestamp":"2026-10-05T12:00:00Z","producer":"tema-01-users-service"}
                """.formatted(EVENT_ID);
        assertThrows(IllegalArgumentException.class, () -> classifiedConsumer.consume(noPayload));
    }

    // --- E3 ----------------------------------------------------------------

    @Test
    void appliesTheStepsOfAStudent() {
        String message = envelope("COHORT_INVITATION_PROGRESS", 1, "tema-01-users-service", """
                {"roster_entry_id":"%s","course_cohort_id":"%s","step":"REDEEMED",
                 "user_id":"44444444-4444-4444-4444-444444444444","occurred_at":"2026-10-05T12:30:00Z"}
                """.formatted(ENTRY_ID, COHORT_ID));

        progressConsumer.consume(message);

        ArgumentCaptor<CohortInvitationProgress> captor =
                ArgumentCaptor.forClass(CohortInvitationProgress.class);
        verify(handler).progress(any(UUID.class), captor.capture());
        assertEquals("REDEEMED", captor.getValue().step());
        assertEquals(UUID.fromString("44444444-4444-4444-4444-444444444444"), captor.getValue().userId());
        assertEquals(Instant.parse("2026-10-05T12:30:00Z"), captor.getValue().occurredAt());
        assertNull(captor.getValue().studentNumber());
    }

    @Test
    void readsTheLegajoOfTheAccountThatTheStepCarries() {
        String message = envelope("COHORT_INVITATION_PROGRESS", 1, "tema-01-users-service", """
                {"roster_entry_id":"%s","course_cohort_id":"%s","step":"REDEEMED",
                 "user_id":"44444444-4444-4444-4444-444444444444","student_number":"L-12345",
                 "occurred_at":"2026-10-05T12:30:00Z"}
                """.formatted(ENTRY_ID, COHORT_ID));

        progressConsumer.consume(message);

        ArgumentCaptor<CohortInvitationProgress> captor =
                ArgumentCaptor.forClass(CohortInvitationProgress.class);
        verify(handler).progress(any(UUID.class), captor.capture());
        assertEquals("L-12345", captor.getValue().studentNumber());
    }

    @Test
    void theProgressListenerIgnoresTheClassificationEvents() {
        progressConsumer.consume(classified("tema-01-users-service"));

        verifyNoInteractions(handler);
    }

    // --- E5 ----------------------------------------------------------------

    @Test
    void appliesTheDeliveryResultOfAMail() {
        String message = envelope("MAIL_DELIVERY_RESULT", 1, "tema-11-social-notifications", """
                {"mail_event_id":"55555555-5555-5555-5555-555555555555","correlation_id":"%s",
                 "recipient":"usuario25@example.com","status":"SENT","occurred_at":"2026-10-05T12:01:00Z"}
                """.formatted(ENTRY_ID));

        deliveryConsumer.consume(message);

        ArgumentCaptor<MailDeliveryResult> captor = ArgumentCaptor.forClass(MailDeliveryResult.class);
        verify(handler).deliveryResult(any(UUID.class), captor.capture());
        assertEquals(ENTRY_ID, captor.getValue().correlationId());
        assertEquals("SENT", captor.getValue().status());
        assertEquals(Instant.parse("2026-10-05T12:01:00Z"), captor.getValue().occurredAt());
    }

    @Test
    void ignoresTheMailRequestsThatShareTheNotificationsTopic() {
        deliveryConsumer.consume(envelope("EMAIL_COURSE_INVITATION_NEW", 1, "tema-01-users-service", "{}"));
        deliveryConsumer.consume(envelope("ENROLLMENT_REQUEST_PENDING", 1, "tema-02-cursos-matricula", "{}"));

        verifyNoInteractions(handler);
    }

    @Test
    void ignoresARealMailRequestOfTheUsersServiceWithoutGoingToTheDeadLetterTopic() {
        String mailRequest = """
                {"event_id":"%s","event_type":"EMAIL_COURSE_INVITATION_NEW","event_version":1,
                 "timestamp":"2026-10-05T12:00:00Z","producer":"tema-01-users-service",
                 "payload":{"to":"usuario25@example.com","correlation_id":"%s",
                            "variables":{"materia":"Programacion IV","enlace":"https://app/x","vence_en_horas":72}}}
                """.formatted(EVENT_ID, ENTRY_ID);

        deliveryConsumer.consume(mailRequest);

        verifyNoInteractions(handler);
    }

    @Test
    void ignoresTheFieldsTheContractDoesNotDeclare() {
        String message = """
                {"event_id":"%s","event_type":"MAIL_DELIVERY_RESULT","event_version":1,
                 "timestamp":"2026-10-05T12:00:00Z","producer":"tema-11-social-notifications","trace_id":"t-1",
                 "organization_id":"%s",
                 "payload":{"mail_event_id":"55555555-5555-5555-5555-555555555555","correlation_id":"%s",
                            "recipient":"usuario25@example.com","status":"SENT","attempt":2,
                            "occurred_at":"2026-10-05T12:01:00Z"}}
                """.formatted(EVENT_ID, TestOrganization.ID, ENTRY_ID);

        deliveryConsumer.consume(message);

        verify(handler).deliveryResult(any(UUID.class), any(MailDeliveryResult.class));
    }

    @Test
    void aCamelCaseEnvelopeIsNotTakenForTheEvent() {
        String camel = """
                {"eventId":"%s","eventType":"MAIL_DELIVERY_RESULT","eventVersion":1,
                 "timestamp":"2026-10-05T12:00:00Z","producer":"tema-11-social-notifications","payload":{}}
                """.formatted(EVENT_ID);

        deliveryConsumer.consume(camel);

        verifyNoInteractions(handler);
    }

    @Test
    void anUnknownDeliveryStatusStillReachesTheHandlerWhichIgnoresIt() {
        String message = envelope("MAIL_DELIVERY_RESULT", 1, "tema-11-social-notifications", """
                {"mail_event_id":"55555555-5555-5555-5555-555555555555","correlation_id":"%s",
                 "recipient":"usuario25@example.com","status":"DEFERRED","occurred_at":"2026-10-05T12:01:00Z"}
                """.formatted(ENTRY_ID));

        deliveryConsumer.consume(message);

        verify(handler).deliveryResult(any(UUID.class), any(MailDeliveryResult.class));
    }

    // --- consumer groups ---------------------------------------------------

    @Test
    void everyInvitationListenerHasItsOwnConsumerGroup() throws NoSuchMethodException {
        String classifiedGroup = groupOf(CohortInvitationsClassifiedConsumer.class);
        String progressGroup = groupOf(CohortInvitationProgressConsumer.class);
        String deliveryGroup = groupOf(MailDeliveryResultConsumer.class);

        assertEquals("course-invitations-classified", classifiedGroup);
        assertEquals("course-invitation-progress", progressGroup);
        assertEquals("course-mail-delivery-result", deliveryGroup);
        assertEquals(3, java.util.Set.of(classifiedGroup, progressGroup, deliveryGroup).size());
    }

    private String groupOf(Class<?> consumer) throws NoSuchMethodException {
        Method listener = consumer.getMethod("consume", String.class);
        return listener.getAnnotation(KafkaListener.class).groupId();
    }
}
