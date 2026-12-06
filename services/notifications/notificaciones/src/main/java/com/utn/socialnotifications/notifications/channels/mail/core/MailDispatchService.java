package com.utn.socialnotifications.notifications.channels.mail.core;

import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateCatalog;
import com.utn.socialnotifications.notifications.channels.mail.catalog.TemplateDefinition;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload;
import com.utn.socialnotifications.notifications.channels.mail.dto.MailRequestedPayload.OrganizationBranding;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.ratelimit.MailRateLimiter;
import com.utn.socialnotifications.notifications.channels.mail.ratelimit.RateLimitResult;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import com.utn.socialnotifications.notifications.channels.mail.transport.MailTransportException;
import com.utn.socialnotifications.notifications.channels.mail.transport.MailTransportFactory;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MailDispatchService {

    private static final int SUPPORTED_VERSION = 1;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final MailLogRepository repository;
    private final TemplateCatalog catalog;
    private final TemplateRenderer renderer;
    private final MailTransportFactory transportFactory;
    private final MailRateLimiter rateLimiter;
    private final MailOutcomeRecorder outcomeRecorder;

    public MailDispatchService(final MailLogRepository mailLogRepository, final TemplateCatalog templateCatalog,
                               final TemplateRenderer templateRenderer, final MailTransportFactory mailTransportFactory,
                               final MailRateLimiter mailRateLimiter, final MailOutcomeRecorder recorder) {
        this.repository = mailLogRepository;
        this.catalog = templateCatalog;
        this.renderer = templateRenderer;
        this.transportFactory = mailTransportFactory;
        this.rateLimiter = mailRateLimiter;
        this.outcomeRecorder = recorder;
    }

    public DispatchOutcome dispatch(final EventEnvelope<MailRequestedPayload> envelope, final DeliveryOrigin origin) {
        if (envelope.eventId() == null) {
            return DispatchOutcome.terminal(FailureReason.INVALID_REQUEST, "eventId is required");
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_VERSION) {
            return DispatchOutcome.terminal(FailureReason.INVALID_REQUEST, "Missing or unsupported eventVersion");
        }
        if (origin == DeliveryOrigin.MAIN_TOPIC && repository.findByEventId(envelope.eventId()).isPresent()) {
            return DispatchOutcome.duplicate();
        }
        Optional<TemplateDefinition> maybeTemplate = catalog.resolve(envelope.eventType());
        if (maybeTemplate.isEmpty()) {
            return failOrInsert(envelope, FailureReason.UNKNOWN_TEMPLATE, "Unknown template", origin);
        }
        TemplateDefinition template = maybeTemplate.get();
        MailRequestedPayload payload = envelope.payload();
        DispatchOutcome validation = validate(envelope, payload, template, origin);
        if (validation != null) {
            return validation;
        }
        RateLimitResult limit = rateLimiter.check(envelope.producer(), payload.to());
        if (!limit.allowed()) {
            if (limit.reason() == FailureReason.PRODUCER_QUOTA) {
                ensureRow(envelope, payload.to());
                return DispatchOutcome.retryable(FailureReason.PRODUCER_QUOTA, RetryPolicyClass.QUOTA, "Producer quota exceeded");
            }
            return failOrInsert(envelope, FailureReason.RECIPIENT_QUOTA, "Recipient quota exceeded", origin);
        }
        MailLog log = rowFor(envelope, payload.to(), origin);
        if (log == null) {
            return DispatchOutcome.retryOrphaned();
        }
        return attemptSend(log, template, payload.variables(), payload.organization());
    }

    @Transactional
    public void confirmRetryHandoff(final UUID eventId, final FailureReason reason, final String error) {
        repository.findByEventId(eventId).ifPresent(log -> log.markRetrying(reason, error));
    }

    @Transactional
    public void markFailed(final UUID eventId, final FailureReason reason, final String error) {
        repository.findByEventId(eventId).ifPresent(log -> {
            if (log.markFailed(reason, error)) {
                outcomeRecorder.save(log);
            }
        });
    }

    private DispatchOutcome validate(final EventEnvelope<MailRequestedPayload> envelope, final MailRequestedPayload payload,
                                     final TemplateDefinition template, final DeliveryOrigin origin) {
        if (payload == null || payload.to() == null || !EMAIL.matcher(payload.to()).matches()) {
            return failOrInsert(envelope, FailureReason.INVALID_REQUEST, "Invalid recipient", origin);
        }
        Map<String, Object> variables = payload.variables() == null ? Map.of() : payload.variables();
        for (String variable : template.requiredVariables()) {
            if (!variables.containsKey(variable) || variables.get(variable) == null) {
                return failOrInsert(envelope, FailureReason.INVALID_REQUEST, "Missing variable: " + variable, origin);
            }
        }
        return null;
    }

    private DispatchOutcome failOrInsert(final EventEnvelope<MailRequestedPayload> envelope, final FailureReason reason,
                                         final String error, final DeliveryOrigin origin) {
        if (origin == DeliveryOrigin.RETRY_TOPIC && repository.findByEventId(envelope.eventId()).isEmpty()) {
            return DispatchOutcome.retryOrphaned();
        }
        String recipient = envelope.payload() == null ? "unknown@invalid.local" : envelope.payload().to();
        MailLog log = ensureRow(envelope, recipient == null ? "unknown@invalid.local" : recipient);
        rememberCorrelation(log, envelope.payload());
        if (log.markFailed(reason, error)) {
            outcomeRecorder.save(log);
        }
        return DispatchOutcome.terminal(reason, error);
    }

    private MailLog rowFor(final EventEnvelope<MailRequestedPayload> envelope, final String recipient,
                           final DeliveryOrigin origin) {
        Optional<MailLog> current = repository.findByEventId(envelope.eventId());
        if (origin == DeliveryOrigin.RETRY_TOPIC) {
            current.ifPresent(log -> rememberCorrelation(log, envelope.payload()));
            return current.orElse(null);
        }
        if (current.isPresent()) {
            rememberCorrelation(current.get(), envelope.payload());
            return current.get();
        }
        try {
            MailLog created = new MailLog(UUID.randomUUID(), envelope.eventId(), recipient,
                    envelope.eventType(), envelope.producer(), Instant.now());
            created.attachOrganization(envelope.organizationId());
            rememberCorrelation(created, envelope.payload());
            return repository.saveAndFlush(created);
        } catch (DataIntegrityViolationException exception) {
            return null;
        }
    }

    private MailLog ensureRow(final EventEnvelope<MailRequestedPayload> envelope, final String recipient) {
        return repository.findByEventId(envelope.eventId()).map(existing -> {
            rememberCorrelation(existing, envelope.payload());
            return existing;
        }).orElseGet(() -> {
            MailLog created = new MailLog(UUID.randomUUID(), envelope.eventId(), recipient, envelope.eventType(),
                    envelope.producer(), Instant.now());
            created.attachOrganization(envelope.organizationId());
            rememberCorrelation(created, envelope.payload());
            return repository.save(created);
        });
    }

    private void rememberCorrelation(final MailLog log, final MailRequestedPayload payload) {
        if (payload == null || payload.correlationId() == null || payload.correlationId().isBlank()) {
            return;
        }
        if (log.getCorrelationId() == null) {
            log.attachCorrelation(payload.correlationId());
        }
    }

    private DispatchOutcome attemptSend(final MailLog log, final TemplateDefinition template,
                                        final Map<String, Object> variables,
                                        final OrganizationBranding organization) {
        try {
            log.recordAttempt();
            Map<String, Object> effectiveVariables = variables == null ? Map.of() : variables;
            MailComposition composition = organization == null
                    ? renderer.render(log.getRecipient(), template, effectiveVariables)
                    : renderer.render(log.getRecipient(), template, effectiveVariables, organization);
            transportFactory.resolve().send(composition);
            if (log.markSent(Instant.now())) {
                outcomeRecorder.save(log);
            }
            return DispatchOutcome.sent();
        } catch (TemplateRenderException exception) {
            log.markRetrying(FailureReason.RENDER_ERROR, exception.getMessage());
            repository.save(log);
            return DispatchOutcome.retryable(FailureReason.RENDER_ERROR, template.retryPolicy(), exception.getMessage());
        } catch (MailTransportException exception) {
            if (exception.getReason() == FailureReason.TRANSPORT_TRANSIENT) {
                log.markRetrying(exception.getReason(), exception.getMessage());
                repository.save(log);
                return DispatchOutcome.retryable(exception.getReason(), template.retryPolicy(), exception.getMessage());
            }
            if (log.markFailed(exception.getReason(), exception.getMessage())) {
                outcomeRecorder.save(log);
            }
            return DispatchOutcome.terminal(exception.getReason(), exception.getMessage());
        }
    }

}
