package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateCatalog;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload.OrganizationBranding;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import com.utn.socialnotifications.notifications.channels.mail.ratelimit.MailRateLimiter;
import com.utn.socialnotifications.notifications.channels.mail.ratelimit.RateLimitResult;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import com.utn.socialnotifications.notifications.channels.mail.transport.MailTransport;
import com.utn.socialnotifications.notifications.channels.mail.transport.MailTransportException;
import com.utn.socialnotifications.notifications.channels.mail.transport.MailTransportFactory;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class MailDispatchServiceTest {

    private final MailLogRepository repository = mock(MailLogRepository.class);
    private final TemplateCatalog catalog = mock(TemplateCatalog.class);
    private final TemplateRenderer renderer = mock(TemplateRenderer.class);
    private final MailTransportFactory transportFactory = mock(MailTransportFactory.class);
    private final MailTransport transport = mock(MailTransport.class);
    private final MailRateLimiter rateLimiter = mock(MailRateLimiter.class);
    private final MailOutcomeRecorder outcomeRecorder = mock(MailOutcomeRecorder.class);
    private final MailDispatchService service =
            new MailDispatchService(repository, catalog, renderer, transportFactory, rateLimiter, outcomeRecorder);

    private final UUID eventId = UUID.randomUUID();
    private final TemplateDefinition template =
            new TemplateDefinition("code-2fa.html", "email.2fa.subject", List.of("firstNames"), RetryPolicyClass.SHORT);

    @BeforeEach
    void setUp() {
        when(transportFactory.resolve()).thenReturn(transport);
        when(catalog.resolve("EMAIL_2FA")).thenReturn(Optional.of(template));
        when(rateLimiter.check(any(String.class), any(String.class))).thenReturn(RateLimitResult.accepted());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void requiresEventId() {
        EventEnvelope<MailRequestedPayload> missing =
                new EventEnvelope<>(null, "EMAIL_2FA", 1, Instant.now(), "prod", null);
        DispatchOutcome outcome = service.dispatch(missing, DeliveryOrigin.MAIN_TOPIC);
        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsUnsupportedVersion() {
        EventEnvelope<MailRequestedPayload> oldVersion = new EventEnvelope<>(
                eventId, "EMAIL_2FA", 2, Instant.now(), "prod", new MailRequestedPayload("a@b.com", Map.of()));
        DispatchOutcome outcome = service.dispatch(oldVersion, DeliveryOrigin.MAIN_TOPIC);
        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
    }

    @Test
    void returnsDuplicateWhenRowAlreadyExistsOnMainTopic() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(newMailLog()));
        DispatchOutcome outcome = service.dispatch(envelope((MailRequestedPayload) null), DeliveryOrigin.MAIN_TOPIC);
        assertEquals(DispatchOutcome.Type.DUPLICATE, outcome.type());
        verifyNoInteractions(outcomeRecorder);
    }

    @Test
    void theRowKeepsTheOrganizationOfTheRequest() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        EventEnvelope<MailRequestedPayload> request = new EventEnvelope<>(eventId, "EMAIL_2FA", 1, Instant.now(),
                "prod", com.utn.socialnotifications.support.Organizations.ORG_A,
                new MailRequestedPayload("a@b.com", Map.of("firstNames", "Ana")));

        service.dispatch(request, DeliveryOrigin.MAIN_TOPIC);

        org.mockito.ArgumentCaptor<MailLog> row = org.mockito.ArgumentCaptor.forClass(MailLog.class);
        org.mockito.Mockito.verify(repository).saveAndFlush(row.capture());
        assertEquals(com.utn.socialnotifications.support.Organizations.ORG_A, row.getValue().getOrganizationId());
    }

    @Test
    void unknownTemplateFailsOnMainTopic() {
        when(catalog.resolve("EMAIL_2FA")).thenReturn(Optional.empty());
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.UNKNOWN_TEMPLATE, outcome.reason());
        ArgumentCaptor<MailLog> captor = ArgumentCaptor.forClass(MailLog.class);
        verify(repository, atLeastOnce()).save(captor.capture());
        assertEquals(MailStatus.FAILED, captor.getValue().getStatus());
        assertEquals(FailureReason.UNKNOWN_TEMPLATE, captor.getValue().getFailureReason());
    }

    @Test
    void unknownTemplateOnRetryTopicWithoutRowIsOrphaned() {
        when(catalog.resolve("EMAIL_2FA")).thenReturn(Optional.empty());
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.RETRY_TOPIC);

        assertEquals(DispatchOutcome.Type.RETRY_ORPHANED, outcome.type());
        verifyNoInteractions(rateLimiter);
    }

    @Test
    void invalidRecipientFailsFast() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        EventEnvelope<MailRequestedPayload> bad = new EventEnvelope<>(
                eventId, "EMAIL_2FA", 1, Instant.now(), "prod",
                new MailRequestedPayload("not-an-email", Map.of("firstNames", "Ana")));

        DispatchOutcome outcome = service.dispatch(bad, DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
    }

    @Test
    void missingVariableFailsFast() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        DispatchOutcome outcome = service.dispatch(envelope(new MailRequestedPayload("a@b.com", Map.of())),
                DeliveryOrigin.MAIN_TOPIC);
        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
        assertEquals("Missing variable: firstNames", outcome.error());
    }

    @Test
    void producerQuotaRoutesToQuotaRetry() {
        when(rateLimiter.check(any(String.class), any(String.class)))
                .thenReturn(RateLimitResult.rejected(FailureReason.PRODUCER_QUOTA));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.RETRYABLE, outcome.type());
        assertEquals(FailureReason.PRODUCER_QUOTA, outcome.reason());
        assertEquals(RetryPolicyClass.QUOTA, outcome.retryPolicy());
        verify(repository).save(any(MailLog.class));
    }

    @Test
    void recipientQuotaFailsTerminal() {
        when(rateLimiter.check(any(String.class), any(String.class)))
                .thenReturn(RateLimitResult.rejected(FailureReason.RECIPIENT_QUOTA));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.RECIPIENT_QUOTA, outcome.reason());
    }

    @Test
    void sendsCompositionOnSuccess() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        MailComposition composition = new MailComposition("a@b.com", "subject", "html");
        when(renderer.render(eq("a@b.com"), eq(template), eq(Map.of("firstNames", "Ana")))).thenReturn(composition);

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.SENT, outcome.type());
        verify(transport).send(composition);
        ArgumentCaptor<MailLog> captor = ArgumentCaptor.forClass(MailLog.class);
        verify(outcomeRecorder).save(captor.capture());
        assertEquals(MailStatus.SENT, captor.getValue().getStatus());
        assertEquals(1, captor.getValue().getAttempts());
    }

    @Test
    void passesOrganizationBrandingToRendererWhenMailRequestHasIt() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        OrganizationBranding organization = new OrganizationBranding("Universidad de Buenos Aires", null,
                "#004b8d", "uba.example.test");
        MailRequestedPayload payload = new MailRequestedPayload("a@b.com", Map.of("firstNames", "Ana"),
                null, organization);
        MailComposition composition = new MailComposition("a@b.com", "subject", "html",
                "no-reply@uba.example.test", "Universidad de Buenos Aires");
        when(renderer.render(eq("a@b.com"), eq(template), eq(Map.of("firstNames", "Ana")), eq(organization)))
                .thenReturn(composition);

        DispatchOutcome outcome = service.dispatch(envelope(payload), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.SENT, outcome.type());
        verify(renderer).render(eq("a@b.com"), eq(template), eq(Map.of("firstNames", "Ana")), eq(organization));
        verify(transport).send(composition);
    }

    @Test
    void renderErrorIsRetryableWithTemplatePolicy() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(renderer.render(any(String.class), any(TemplateDefinition.class), any(Map.class)))
                .thenThrow(new TemplateRenderException("boom", new RuntimeException("x")));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.RETRYABLE, outcome.type());
        assertEquals(FailureReason.RENDER_ERROR, outcome.reason());
        assertEquals(RetryPolicyClass.SHORT, outcome.retryPolicy());
    }

    @Test
    void transientTransportFailureIsRetryable() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(renderer.render(any(String.class), any(TemplateDefinition.class), any(Map.class)))
                .thenReturn(new MailComposition("a@b.com", "subject", "html"));
        doThrow(new MailTransportException(FailureReason.TRANSPORT_TRANSIENT, "down", new RuntimeException()))
                .when(transport).send(any(MailComposition.class));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.RETRYABLE, outcome.type());
        assertEquals(FailureReason.TRANSPORT_TRANSIENT, outcome.reason());
        assertEquals(RetryPolicyClass.SHORT, outcome.retryPolicy());
        ArgumentCaptor<MailLog> captor = ArgumentCaptor.forClass(MailLog.class);
        verify(repository).save(captor.capture());
        assertEquals(MailStatus.RETRYING, captor.getValue().getStatus());
    }

    @Test
    void permanentTransportFailureIsTerminal() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(renderer.render(any(String.class), any(TemplateDefinition.class), any(Map.class)))
                .thenReturn(new MailComposition("a@b.com", "subject", "html"));
        doThrow(new MailTransportException(FailureReason.TRANSPORT_PERMANENT, "rejected", new RuntimeException()))
                .when(transport).send(any(MailComposition.class));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.TRANSPORT_PERMANENT, outcome.reason());
        ArgumentCaptor<MailLog> captor = ArgumentCaptor.forClass(MailLog.class);
        verify(outcomeRecorder).save(captor.capture());
        assertEquals(MailStatus.FAILED, captor.getValue().getStatus());
    }

    @Test
    void concurrentInsertConflictReturnsOrphaned() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenThrow(new DataIntegrityViolationException("dup"));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.RETRY_ORPHANED, outcome.type());
    }

    @Test
    void retryTopicReusesExistingRow() {
        MailLog existing = newMailLog();
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(existing));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(renderer.render(any(String.class), any(TemplateDefinition.class), any(Map.class)))
                .thenReturn(new MailComposition("a@b.com", "subject", "html"));

        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.RETRY_TOPIC);

        assertEquals(DispatchOutcome.Type.SENT, outcome.type());
        assertEquals(MailStatus.SENT, existing.getStatus());
    }

    @Test
    void retryTopicWithoutRowIsOrphaned() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        DispatchOutcome outcome = service.dispatch(envelope(Map.of("firstNames", "Ana")), DeliveryOrigin.RETRY_TOPIC);
        assertEquals(DispatchOutcome.Type.RETRY_ORPHANED, outcome.type());
    }

    @Test
    void confirmRetryHandoffMarksLogRetrying() {
        MailLog log = newMailLog();
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(log));
        service.confirmRetryHandoff(eventId, FailureReason.TRANSPORT_TRANSIENT, "down");
        assertEquals(MailStatus.RETRYING, log.getStatus());
        assertEquals(FailureReason.TRANSPORT_TRANSIENT, log.getFailureReason());
    }

    @Test
    void confirmRetryHandoffIgnoresMissingRow() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        service.confirmRetryHandoff(eventId, FailureReason.TRANSPORT_TRANSIENT, "down");
        verify(repository).findByEventId(eventId);
    }

    @Test
    void markFailedMarksLogFailed() {
        MailLog log = newMailLog();
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(log));
        service.markFailed(eventId, FailureReason.INVALID_REQUEST, "bad");
        assertEquals(MailStatus.FAILED, log.getStatus());
        assertEquals(FailureReason.INVALID_REQUEST, log.getFailureReason());
    }

    @Test
    void markFailedIgnoresMissingRow() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        service.markFailed(eventId, FailureReason.INVALID_REQUEST, "bad");
        verify(repository).findByEventId(eventId);
    }

    @Test
    void markFailedNeverDowngradesFailedStatus() {
        MailLog log = newMailLog();
        log.markFailed(FailureReason.INVALID_REQUEST, "first");
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(log));
        service.markFailed(eventId, FailureReason.PRODUCER_QUOTA, "second");
        assertEquals(FailureReason.INVALID_REQUEST, log.getFailureReason());
    }

    @Test
    void nullableVariablesNormalizedToEmptyMap() {
        TemplateDefinition noVariables = new TemplateDefinition("code-2fa.html", "email.2fa.subject",
                List.of(), RetryPolicyClass.SHORT);
        when(catalog.resolve("EMAIL_2FA")).thenReturn(Optional.of(noVariables));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(renderer.render(any(String.class), any(TemplateDefinition.class), eq(Map.of())))
                .thenReturn(new MailComposition("a@b.com", "subject", "html"));

        EventEnvelope<MailRequestedPayload> nullVariables = new EventEnvelope<>(
                eventId, "EMAIL_2FA", 1, Instant.now(), "prod",
                new MailRequestedPayload("a@b.com", null));

        DispatchOutcome outcome = service.dispatch(nullVariables, DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.SENT, outcome.type());
    }

    @Test
    void duplicateRequestDoesNotPublishASecondResult() {
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(renderer.render(any(String.class), any(TemplateDefinition.class), any(Map.class)))
                .thenReturn(new MailComposition("a@b.com", "subject", "html"));
        EventEnvelope<MailRequestedPayload> request = new EventEnvelope<>(eventId, "EMAIL_2FA", 1, Instant.now(), "prod",
                new MailRequestedPayload("a@b.com", Map.of("firstNames", "Ana"), "roster-9"));

        service.dispatch(request, DeliveryOrigin.MAIN_TOPIC);
        ArgumentCaptor<MailLog> captor = ArgumentCaptor.forClass(MailLog.class);
        verify(outcomeRecorder).save(captor.capture());
        assertEquals("roster-9", captor.getValue().getCorrelationId());

        when(repository.findByEventId(eventId)).thenReturn(Optional.of(captor.getValue()));
        DispatchOutcome duplicate = service.dispatch(request, DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.DUPLICATE, duplicate.type());
        verify(outcomeRecorder, times(1)).save(any(MailLog.class));
    }

    @Test
    void missingEnlaceVariableForWhitelistInvitationIsInvalidRequest() {
        TemplateDefinition wlInvitation = new TemplateDefinition("whitelist-registration-invitation.html",
                "email.wl.registration.invitation.subject", List.of("enlace"),
                RetryPolicyClass.STANDARD);
        when(catalog.resolve("EMAIL_WHITELIST_REGISTRATION_INVITATION")).thenReturn(Optional.of(wlInvitation));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        EventEnvelope<MailRequestedPayload> request = new EventEnvelope<>(
                eventId, "EMAIL_WHITELIST_REGISTRATION_INVITATION", 1,
                Instant.now(), "tema-01-users-service",
                new MailRequestedPayload("professor@example.com", Map.of("role", "PROFESSOR")));

        DispatchOutcome outcome = service.dispatch(request, DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
        assertEquals("Missing variable: enlace", outcome.error());
    }

    @Test
    void whitelistRegistrationInvitationIsDispatched() {
        TemplateDefinition wlInvitation = new TemplateDefinition("whitelist-registration-invitation.html",
                "email.wl.registration.invitation.subject", List.of("enlace"),
                RetryPolicyClass.STANDARD);
        when(catalog.resolve("EMAIL_WHITELIST_REGISTRATION_INVITATION")).thenReturn(Optional.of(wlInvitation));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.save(any(MailLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        Map<String, Object> variables = Map.of("enlace", "https://app.example/register");
        MailComposition composition = new MailComposition(
                "professor@example.com", "Te invitaron a registrarte en la plataforma", "<html/>");
        when(renderer.render(eq("professor@example.com"), eq(wlInvitation), eq(variables))).thenReturn(composition);

        EventEnvelope<MailRequestedPayload> request = new EventEnvelope<>(
                eventId, "EMAIL_WHITELIST_REGISTRATION_INVITATION", 1,
                Instant.now(), "tema-01-users-service",
                new MailRequestedPayload("professor@example.com", variables));

        DispatchOutcome outcome = service.dispatch(request, DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.SENT, outcome.type());
        verify(transport).send(composition);
    }

    @Test
    void missingInvitationVariableIsInvalidRequest() {
        TemplateDefinition invitation = new TemplateDefinition("course-invitation-new.html",
                "email.course.invitation.new.subject", List.of("materia", "enlace", "vence_en_horas"),
                RetryPolicyClass.STANDARD);
        when(catalog.resolve("EMAIL_COURSE_INVITATION_NEW")).thenReturn(Optional.of(invitation));
        when(repository.findByEventId(eventId)).thenReturn(Optional.empty());
        EventEnvelope<MailRequestedPayload> request = new EventEnvelope<>(eventId, "EMAIL_COURSE_INVITATION_NEW", 1,
                Instant.now(), "tema-01-users-service",
                new MailRequestedPayload("a@b.com", Map.of("materia", "Programacion IV")));

        DispatchOutcome outcome = service.dispatch(request, DeliveryOrigin.MAIN_TOPIC);

        assertEquals(DispatchOutcome.Type.TERMINAL, outcome.type());
        assertEquals(FailureReason.INVALID_REQUEST, outcome.reason());
    }

    @Test
    void mailTransportExceptionCarriesReason() {
        MailTransportException exception = new MailTransportException(
                FailureReason.TRANSPORT_PERMANENT, "rejected", new RuntimeException("cause"));
        assertEquals(FailureReason.TRANSPORT_PERMANENT, exception.getReason());
        assertEquals("rejected", exception.getMessage());
        assertEquals("cause", exception.getCause().getMessage());
    }

    @Test
    void templateRenderExceptionWrapsCause() {
        RuntimeException cause = new RuntimeException("boom");
        TemplateRenderException exception = new TemplateRenderException("message", cause);
        assertSame(cause, exception.getCause());
    }

    @Test
    void compositionSummaryLenghts() {
        MailComposition composition = new MailComposition("a@b.com", "subject", "html");
        assertEquals("MailComposition{to=a@b.com, subjectLength=7, htmlLength=4}", composition.toString());
    }

    private EventEnvelope<MailRequestedPayload> envelope(final MailRequestedPayload payload) {
        return new EventEnvelope<>(eventId, "EMAIL_2FA", 1, Instant.now(), "prod", payload);
    }

    private EventEnvelope<MailRequestedPayload> envelope(final Map<String, Object> variables) {
        return new EventEnvelope<>(eventId, "EMAIL_2FA", 1, Instant.now(), "prod",
                new MailRequestedPayload("a@b.com", variables));
    }

    private MailLog newMailLog() {
        return new MailLog(UUID.randomUUID(), eventId, "a@b.com", "EMAIL_2FA", "prod", Instant.now());
    }
}
