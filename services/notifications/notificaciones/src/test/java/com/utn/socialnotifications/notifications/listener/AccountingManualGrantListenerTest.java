package com.utn.socialnotifications.notifications.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class AccountingManualGrantListenerTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION = Organizations.ORG_A;
    private static final Instant EVENT_TIME = Instant.parse("2026-11-07T12:00:00Z");

    private ProcessedEventRepository processedEventRepository;
    private UserNotificationRepository userNotificationRepository;
    private UserNotificationService userNotificationService;
    private Acknowledgment acknowledgment;
    private AccountingManualGrantListener listener;

    @BeforeEach
    void setUp() {
        processedEventRepository = mock(ProcessedEventRepository.class);
        userNotificationRepository = mock(UserNotificationRepository.class);
        userNotificationService = mock(UserNotificationService.class);
        acknowledgment = mock(Acknowledgment.class);
        HtmlSanitizer sanitizer = mock(HtmlSanitizer.class);
        when(sanitizer.stripToPlainText(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        listener = new AccountingManualGrantListener(
                new ContractEventReader(new ObjectMapper()),
                processedEventRepository,
                userNotificationRepository,
                userNotificationService,
                sanitizer,
                new ObjectMapper());
    }

    @Test
    void notifiesStudentOnManualGrantCredit() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("BALANCE_CREDITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"amount\":15.5,\"total_balance\":20.0,\"movement_type\":\"MANUAL_GRANT_CREDIT\","
                        + "\"description\":\"Participación en clase\",\"source_reference_id\":\"" + UUID.randomUUID() + "\"}"),
                acknowledgment);

        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(notificationCaptor.capture());
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(userNotificationService).publishReceived(notificationCaptor.getValue());
        verify(acknowledgment).acknowledge();

        UserNotification saved = notificationCaptor.getValue();
        assertEquals(STUDENT, saved.getUserId());
        assertEquals(ORGANIZATION, saved.getOrganizationId());
        assertEquals("MANUAL_GRANT_CREDIT", saved.getNotificationType());
        assertEquals("Te acreditaron monedas", saved.getTitle());
        assertTrue(saved.getBody().contains("+15.50"));
        assertTrue(saved.getBody().contains("Participación en clase"));
        assertFalse(saved.isRead());
    }

    @Test
    void notifiesStudentOnManualGrantDebit() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("BALANCE_DEBITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"amount\":-5,\"movement_type\":\"MANUAL_GRANT_DEBIT\","
                        + "\"description\":\"Ajuste disciplinario\"}"),
                acknowledgment);

        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(notificationCaptor.capture());
        UserNotification saved = notificationCaptor.getValue();
        assertEquals("MANUAL_GRANT_DEBIT", saved.getNotificationType());
        assertEquals("Te descontaron monedas", saved.getTitle());
        assertTrue(saved.getBody().contains("-5.00"));
        assertTrue(saved.getBody().contains("Ajuste disciplinario"));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresBalanceEventsWithOtherMovementTypes() {
        listener.onAccountingEvent(event("BALANCE_CREDITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"amount\":10,\"movement_type\":\"CHALLENGE_REWARD\"}"),
                acknowledgment);

        verifyNoInteractions(userNotificationRepository);
        verifyNoInteractions(userNotificationService);
        verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresNonBalanceAccountingEvents() {
        listener.onAccountingEvent(event("LIFE_DEBITED", "{}"), acknowledgment);

        verifyNoInteractions(userNotificationRepository);
        verifyNoInteractions(userNotificationService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void storesGrantIdAsReferenceKeyOnGrantNotice() {
        UUID grantId = UUID.randomUUID();

        listener.onAccountingEvent(event("BALANCE_CREDITED",
                "{\"student_id\":\"" + STUDENT + "\",\"amount\":10,\"movement_type\":\"MANUAL_GRANT_CREDIT\","
                        + "\"description\":\"x\",\"source_reference_id\":\"" + grantId + "\"}"),
                acknowledgment);

        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(captor.capture());
        assertEquals(grantId.toString(), captor.getValue().getReferenceKey());
        assertEquals("MANUAL_GRANT_CREDIT", captor.getValue().getNotificationType());
    }

    @Test
    void notifiesStudentWhenManualCreditIsVoided() {
        UUID grantId = UUID.randomUUID();
        when(userNotificationRepository.existsByUserIdAndOrganizationIdAndReferenceKeyAndNotificationTypeIn(
                eq(STUDENT), eq(ORGANIZATION), eq(grantId.toString()),
                eq(Set.of("MANUAL_GRANT_CREDIT", "MANUAL_GRANT_DEBIT")))).thenReturn(true);

        listener.onAccountingEvent(event("MOVEMENT_REVERSED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"amount\":-15.5,\"total_balance\":4.5,\"movement_type\":\"COINS_REVERSAL\","
                        + "\"source_reference_id\":\"" + grantId + "\"}"),
                acknowledgment);

        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(captor.capture());
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(userNotificationService).publishReceived(captor.getValue());
        verify(acknowledgment).acknowledge();
        UserNotification saved = captor.getValue();
        assertEquals(STUDENT, saved.getUserId());
        assertEquals(ORGANIZATION, saved.getOrganizationId());
        assertEquals("MANUAL_GRANT_VOID", saved.getNotificationType());
        assertEquals("Se anuló un ajuste de monedas", saved.getTitle());
        assertTrue(saved.getBody().contains("-15.50"));
        assertTrue(saved.getBody().contains("Saldo actual: 4.50"));
    }

    @Test
    void notifiesStudentWhenManualDebitIsVoidedWithoutBalance() {
        UUID grantId = UUID.randomUUID();
        when(userNotificationRepository.existsByUserIdAndOrganizationIdAndReferenceKeyAndNotificationTypeIn(
                eq(STUDENT), eq(ORGANIZATION), eq(grantId.toString()),
                eq(Set.of("MANUAL_GRANT_CREDIT", "MANUAL_GRANT_DEBIT")))).thenReturn(true);

        listener.onAccountingEvent(event("MOVEMENT_REVERSED",
                "{\"student_id\":\"" + STUDENT + "\",\"amount\":5,\"movement_type\":\"COINS_REVERSAL\","
                        + "\"source_reference_id\":\"" + grantId + "\"}"),
                acknowledgment);

        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(userNotificationRepository).save(captor.capture());
        assertTrue(captor.getValue().getBody().contains("+5.00"));
        assertFalse(captor.getValue().getBody().contains("Saldo"));
    }

    @Test
    void doesNotNotifyTwiceForTheSameVoidedGrant() {
        UUID grantId = UUID.randomUUID();
        when(userNotificationRepository.existsByUserIdAndOrganizationIdAndReferenceKeyAndNotificationTypeIn(
                eq(STUDENT), eq(ORGANIZATION), eq(grantId.toString()), eq(Set.of("MANUAL_GRANT_CREDIT",
                        "MANUAL_GRANT_DEBIT")))).thenReturn(true);
        when(userNotificationRepository.existsByUserIdAndOrganizationIdAndReferenceKeyAndNotificationTypeIn(
                eq(STUDENT), eq(ORGANIZATION), eq(grantId.toString()), eq(Set.of("MANUAL_GRANT_VOID"))))
                .thenReturn(true);

        listener.onAccountingEvent(event("MOVEMENT_REVERSED",
                "{\"student_id\":\"" + STUDENT + "\",\"amount\":-5,\"movement_type\":\"COINS_REVERSAL\","
                        + "\"source_reference_id\":\"" + grantId + "\"}"),
                acknowledgment);

        verify(userNotificationRepository, never()).save(any(UserNotification.class));
        verifyNoInteractions(userNotificationService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresReversalThatIsNotAManualGrantVoid() {
        UUID attemptId = UUID.randomUUID();

        listener.onAccountingEvent(event("MOVEMENT_REVERSED",
                "{\"student_id\":\"" + STUDENT + "\",\"amount\":-10,\"movement_type\":\"COINS_REVERSAL\","
                        + "\"source_reference_id\":\"" + attemptId + "\"}"),
                acknowledgment);

        verify(userNotificationRepository, never()).save(any(UserNotification.class));
        verifyNoInteractions(userNotificationService);
        verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresReversalWithOtherMovementTypeOrWithoutSourceReference() {
        listener.onAccountingEvent(event("MOVEMENT_REVERSED",
                "{\"student_id\":\"" + STUDENT + "\",\"amount\":-10,\"movement_type\":\"CHALLENGE_REWARD\","
                        + "\"source_reference_id\":\"" + UUID.randomUUID() + "\"}"),
                acknowledgment);
        listener.onAccountingEvent(event("MOVEMENT_REVERSED",
                "{\"student_id\":\"" + STUDENT + "\",\"amount\":-10,\"movement_type\":\"COINS_REVERSAL\"}"),
                acknowledgment);

        verify(userNotificationRepository, never()).save(any(UserNotification.class));
        verifyNoInteractions(userNotificationService);
    }

    @Test
    void duplicateEventIsAcknowledgedWithoutNotifying() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(true);

        listener.onAccountingEvent(event("BALANCE_CREDITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"amount\":10,\"movement_type\":\"MANUAL_GRANT_CREDIT\",\"description\":\"x\"}"),
                acknowledgment);

        verifyNoInteractions(userNotificationRepository);
        verifyNoInteractions(userNotificationService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void missingStudentIsAcknowledgedWithoutNotifying() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("BALANCE_CREDITED",
                "{\"course_id\":\"" + COURSE + "\",\"amount\":10,\"movement_type\":\"MANUAL_GRANT_CREDIT\"}"),
                acknowledgment);

        verifyNoInteractions(userNotificationRepository);
        verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    private static String event(final String type, final String payloadJson) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + type + "\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-08-accounting-service\",\"organization_id\":\"" + ORGANIZATION + "\","
                + "\"payload\":" + payloadJson + "}";
    }
}
