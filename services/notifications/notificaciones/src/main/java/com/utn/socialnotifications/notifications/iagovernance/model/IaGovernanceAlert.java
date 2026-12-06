package com.utn.socialnotifications.notifications.iagovernance.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Audit record of an AI-governance alert addressed to a docente titular or to an ADMIN (G02, T01).
 *
 * <p>Maps to table {@code ia_governance_alerts} created by migration
 * {@code V17__ia_governance_alerts.sql}. It is the source of truth for the governance console
 * (T05); the copy that reaches the bell is dispatched separately (T04).
 *
 * <p>Business rules enforced here:
 * <ul>
 *   <li>{@code deviationMetric} is mandatory for {@link GovernanceEventType#DESVIO_RECALIBRACION}
 *       and must never be negative.</li>
 *   <li>{@code targetUrl} is always derived from the course, so an alert can never point at the
 *       wrong calibration console.</li>
 *   <li>Every other listed field is mandatory.</li>
 * </ul>
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "ia_governance_alerts")
public class IaGovernanceAlert {

    /** Path template of the calibration console the alert links to. */
    public static final String TARGET_URL_TEMPLATE = "/admin/ia-governance/calibration/%s";

    /** Column length of {@code target_url}. */
    private static final int TARGET_URL_LENGTH = 2048;

    /** Alert identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Organization of the calibrated course; the alert is visible to that organization only. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Docente titular or admin the alert was addressed to. */
    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipientId;

    /** Role the alert was addressed to. */
    @Enumerated(EnumType.STRING)
    @Column(name = "recipient_type", nullable = false, updatable = false)
    private GovernanceRecipientType recipientType;

    /** Governance condition that produced the alert. */
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false)
    private GovernanceEventType eventType;

    /** Affected course or comision. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Reported deviation percentage; null for preventive alerts. */
    @Column(name = "deviation_metric", updatable = false)
    private Double deviationMetric;

    /** Severity surfaced in the bell and in the alert text. */
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, updatable = false)
    private GovernanceSeverity severity;

    /** Deep link to the calibration console of the affected course. */
    @Column(name = "target_url", nullable = false, updatable = false, length = TARGET_URL_LENGTH)
    private String targetUrl;

    /** Moment the governance condition was detected, in UTC. */
    @Column(name = "event_date", nullable = false, updatable = false)
    private Instant eventDate;

    /** Whether the recipient already opened the alert. */
    @Column(name = "is_read", nullable = false)
    private boolean read;

    /** Moment the recipient opened the alert; null while unread. */
    @Column(name = "read_at")
    private Instant readAt;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Identifier of the consumed event that produced this alert; null when it came from the
     * preventive job, which is driven by a schedule rather than by an event. It is what makes the
     * event-driven path idempotent under at-least-once delivery.
     */
    @Column(name = "source_event_id", updatable = false)
    private UUID sourceEventId;

    /**
     * Required by JPA.
     */
    protected IaGovernanceAlert() {
        // Required by JPA.
    }

    /**
     * Creates an alert, validating every business rule of the record.
     *
     * @param recipient docente titular or admin the alert is addressed to, and as which role.
     * @param alertEventType governance condition that produced the alert.
     * @param alertCourseId affected course.
     * @param alertDeviationMetric reported deviation percentage, mandatory for deviation alerts.
     * @param alertSeverity severity of the alert.
     * @param alertEventDate moment the condition was detected.
     * @param createdTimestamp creation timestamp.
     */
    public IaGovernanceAlert(final AlertRecipient recipient,
                             final GovernanceEventType alertEventType,
                             final UUID alertCourseId,
                             final Double alertDeviationMetric,
                             final GovernanceSeverity alertSeverity,
                             final Instant alertEventDate,
                             final Instant createdTimestamp) {
        Objects.requireNonNull(recipient, "recipient must not be null");
        this.id = UUID.randomUUID();
        this.recipientId = recipient.id();
        this.recipientType = recipient.type();
        this.eventType = Objects.requireNonNull(alertEventType, "eventType must not be null");
        this.courseId = Objects.requireNonNull(alertCourseId, "courseId must not be null");
        this.severity = Objects.requireNonNull(alertSeverity, "severity must not be null");
        this.eventDate = Objects.requireNonNull(alertEventDate, "eventDate must not be null");
        this.createdAt = Objects.requireNonNull(createdTimestamp, "createdAt must not be null");
        this.deviationMetric = requireDeviationMetric(alertEventType, alertDeviationMetric);
        this.targetUrl = targetUrlFor(alertCourseId);
        this.read = false;
    }

    /**
     * Assigns the alert to the organization that owns the course. A new alert has no organization
     * until this is called, and cannot be saved without one: every producer calls this with the
     * organization of the calibrated course, so the alert is visible to that organization and to no other.
     *
     * @param owner organization that owns the calibrated course.
     * @return this alert.
     */
    public IaGovernanceAlert inOrganization(final UUID owner) {
        this.organizationId = Objects.requireNonNull(owner, "organizationId must not be null");
        return this;
    }

    /**
     * Builds the preventive alert for a draft course about to start without an approved calibration
     * (RF-IA-36b).
     *
     * @param recipient docente titular or admin to notify.
     * @param role role the alert is addressed to.
     * @param course affected course.
     * @param alertSeverity warning for the 7-day notice, critical for the 48-hour one.
     * @param detectedAt moment the job detected the condition.
     * @return the alert.
     */
    public static IaGovernanceAlert forMissingCalibration(final UUID recipient,
                                                          final GovernanceRecipientType role,
                                                          final UUID course,
                                                          final GovernanceSeverity alertSeverity,
                                                          final Instant detectedAt) {
        return new IaGovernanceAlert(new AlertRecipient(recipient, role),
                GovernanceEventType.CURSO_SIN_CALIBRACION, course, null, alertSeverity, detectedAt, detectedAt);
    }

    /**
     * Builds the immediate alert for a re-calibration deviation above the threshold (RF-IA-32).
     *
     * @param recipient docente titular or admin to notify.
     * @param role role the alert is addressed to.
     * @param course affected course.
     * @param deviation reported deviation percentage.
     * @param detectedAt moment the evaluator finished its run.
     * @return the alert.
     */
    public static IaGovernanceAlert forDeviation(final UUID recipient,
                                                 final GovernanceRecipientType role,
                                                 final UUID course,
                                                 final double deviation,
                                                 final Instant detectedAt) {
        return new IaGovernanceAlert(new AlertRecipient(recipient, role),
                GovernanceEventType.DESVIO_RECALIBRACION, course, deviation,
                GovernanceSeverity.CRITICA, detectedAt, detectedAt);
    }

    /**
     * Builds the deviation alert for an incident that arrived as a consumed event, keeping the
     * event identifier so a redelivery cannot produce the alert twice.
     *
     * @param recipient docente titular or admin to notify.
     * @param role role the alert is addressed to.
     * @param course affected course.
     * @param deviation reported deviation percentage.
     * @param detectedAt moment the evaluator finished its run.
     * @param eventId identifier of the consumed event.
     * @return the alert.
     */
    public static IaGovernanceAlert forDeviationFromEvent(final UUID recipient,
                                                          final GovernanceRecipientType role,
                                                          final UUID course,
                                                          final double deviation,
                                                          final Instant detectedAt,
                                                          final UUID eventId) {
        IaGovernanceAlert alert = forDeviation(recipient, role, course, deviation, detectedAt);
        alert.sourceEventId = Objects.requireNonNull(eventId, "sourceEventId must not be null");
        return alert;
    }

    /**
     * Builds the deep link to the calibration console of a course.
     *
     * @param course affected course.
     * @return the target URL.
     */
    public static String targetUrlFor(final UUID course) {
        return String.format(TARGET_URL_TEMPLATE, Objects.requireNonNull(course, "courseId must not be null"));
    }

    /**
     * Validates the deviation metric against the kind of alert.
     *
     * @param type governance condition.
     * @param metric reported deviation percentage.
     * @return the validated metric, possibly null for preventive alerts.
     */
    private static Double requireDeviationMetric(final GovernanceEventType type, final Double metric) {
        if (type == GovernanceEventType.DESVIO_RECALIBRACION && metric == null) {
            throw new IllegalArgumentException("deviationMetric is mandatory for DESVIO_RECALIBRACION alerts");
        }
        if (metric != null && metric < 0) {
            throw new IllegalArgumentException("deviationMetric must not be negative");
        }
        return metric;
    }

    /**
     * Marks the alert as read, as required when the recipient opens the calibration console (CA3).
     *
     * <p>Marking an already-read alert keeps the original timestamp.
     *
     * @param readTimestamp moment the recipient opened the alert.
     */
    public void markRead(final Instant readTimestamp) {
        Objects.requireNonNull(readTimestamp, "readAt must not be null");
        if (!this.read) {
            this.read = true;
            this.readAt = readTimestamp;
        }
    }

    /**
     * Gets the organization of the calibrated course.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets the alert identifier.
     *
     * @return alert identifier.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the recipient identifier.
     *
     * @return recipient identifier.
     */
    public UUID getRecipientId() {
        return recipientId;
    }

    /**
     * Gets the recipient role.
     *
     * @return recipient role.
     */
    public GovernanceRecipientType getRecipientType() {
        return recipientType;
    }

    /**
     * Gets the governance condition.
     *
     * @return governance condition.
     */
    public GovernanceEventType getEventType() {
        return eventType;
    }

    /**
     * Gets the affected course.
     *
     * @return affected course.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the reported deviation percentage.
     *
     * @return deviation percentage, or null for preventive alerts.
     */
    public Double getDeviationMetric() {
        return deviationMetric;
    }

    /**
     * Gets the severity.
     *
     * @return severity.
     */
    public GovernanceSeverity getSeverity() {
        return severity;
    }

    /**
     * Gets the deep link to the calibration console.
     *
     * @return target URL.
     */
    public String getTargetUrl() {
        return targetUrl;
    }

    /**
     * Gets the detection timestamp.
     *
     * @return detection timestamp.
     */
    public Instant getEventDate() {
        return eventDate;
    }

    /**
     * Tells whether the recipient already opened the alert.
     *
     * @return true when the alert was read.
     */
    public boolean isRead() {
        return read;
    }

    /**
     * Gets the moment the alert was read.
     *
     * @return read timestamp, or null while unread.
     */
    public Instant getReadAt() {
        return readAt;
    }

    /**
     * Gets the identifier of the consumed event that produced this alert.
     *
     * @return the source event id, or null when the alert came from the preventive job.
     */
    public UUID getSourceEventId() {
        return sourceEventId;
    }

    /**
     * Gets the creation timestamp.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
