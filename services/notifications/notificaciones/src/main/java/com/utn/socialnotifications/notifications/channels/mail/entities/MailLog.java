package com.utn.socialnotifications.notifications.channels.mail.entities;

import com.utn.socialnotifications.notifications.channels.mail.core.MailErrorMessages;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mail_log")
public class MailLog {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    @Column(nullable = false, length = 320)
    private String recipient;

    @Column(name = "template_id", nullable = false, length = 64)
    private String templateId;

    @Column(nullable = false, length = 64)
    private String producer;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MailStatus status;

    @Column(nullable = false)
    private int attempts;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_reason", length = 32)
    private FailureReason failureReason;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "correlation_id", length = 255)
    private String correlationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "notified_status", length = 16)
    private MailStatus notifiedStatus;

    @Column(name = "bounced_at")
    private Instant bouncedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "bounce_kind", length = 8)
    private BounceKind bounceKind;

    @Column(name = "bounce_reason", length = 512)
    private String bounceReason;

    /** Organization of the mail request; null for a request from a platform account. */
    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    protected MailLog() {
    }

    public MailLog(final UUID idValue, final UUID eventIdValue, final String recipientValue,
                   final String templateIdValue, final String producerValue, final Instant createdAtValue) {
        this.id = idValue;
        this.eventId = eventIdValue;
        this.recipient = recipientValue;
        this.templateId = templateIdValue;
        this.producer = producerValue;
        this.status = MailStatus.PENDING;
        this.attempts = 0;
        this.createdAt = createdAtValue;
    }

    public void attachOrganization(final UUID organization) {
        this.organizationId = organization;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void recordAttempt() {
        this.attempts++;
    }

    public void markRetrying(final FailureReason reason, final String rawError) {
        this.status = MailStatus.RETRYING;
        this.failureReason = reason;
        this.lastError = MailErrorMessages.sanitize(rawError);
    }

    public void attachCorrelation(final String correlation) {
        this.correlationId = correlation;
    }

    public boolean markSent(final Instant sentAtValue) {
        if (this.status == MailStatus.SENT || this.status == MailStatus.FAILED || this.status == MailStatus.BOUNCED) {
            return false;
        }
        this.status = MailStatus.SENT;
        this.sentAt = sentAtValue;
        this.failureReason = null;
        this.lastError = null;
        return true;
    }

    public boolean markFailed(final FailureReason reason, final String rawError) {
        if (this.status == MailStatus.FAILED || this.status == MailStatus.BOUNCED) {
            return false;
        }
        this.status = MailStatus.FAILED;
        this.failureReason = reason;
        this.lastError = MailErrorMessages.sanitize(rawError);
        return true;
    }

    public boolean markBounced(final BounceKind kind, final String rawReason, final Instant bouncedAtValue) {
        if (this.status != MailStatus.SENT || kind == null) {
            return false;
        }
        this.status = MailStatus.BOUNCED;
        this.bounceKind = kind;
        this.bounceReason = MailErrorMessages.sanitize(rawReason);
        this.bouncedAt = bouncedAtValue;
        return true;
    }

    public boolean claimResultPublication() {
        if (this.status != MailStatus.SENT && this.status != MailStatus.FAILED && this.status != MailStatus.BOUNCED) {
            return false;
        }
        if (this.status == this.notifiedStatus) {
            return false;
        }
        this.notifiedStatus = this.status;
        return true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getRecipient() {
        return recipient;
    }

    public String getTemplateId() {
        return templateId;
    }

    public String getProducer() {
        return producer;
    }

    public MailStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public FailureReason getFailureReason() {
        return failureReason;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public MailStatus getNotifiedStatus() {
        return notifiedStatus;
    }

    public Instant getBouncedAt() {
        return bouncedAt;
    }

    public BounceKind getBounceKind() {
        return bounceKind;
    }

    public String getBounceReason() {
        return bounceReason;
    }

    @Override
    public String toString() {
        return "MailLog{eventId=%s, templateId=%s, status=%s, attempts=%d}"
                .formatted(eventId, templateId, status, attempts);
    }
}
