package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Idempotency receipt for a Tema 05 attempt event. */
@Entity
@Table(name = "practical_attempt_event_receipt")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PracticalAttemptEventReceiptEntity {

    /** Precision supported by the academic score column. */
    private static final int SCORE_PRECISION = 5;
    /** Scale supported by the academic score column. */
    private static final int SCORE_SCALE = 2;
    /** Maximum length of the Tema 05 correction reference. */
    private static final int CORRECTION_ID_LENGTH = 100;

    /** Platform event identifier. */
    @Id
    private UUID eventId;
    /** Referenced Motor attempt. */
    private UUID attemptId;
    /** Platform event type. */
    private String eventType;
    /** Whether the event has changed the attempt state. */
    @Setter
    private boolean processed;
    /** Original Tema 05 correction status, when awaiting finalization. */
    private String correctionStatus;
    /** Original Tema 05 score, when awaiting finalization. */
    @Column(precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal quality;
    /** Tema 05 correction, kept for a deferred apply (#316). */
    @Column(name = "correction_id", length = CORRECTION_ID_LENGTH)
    private String correctionId;

    /** Original constraint survives deferred application and process restart. */
    @Column(name = "required_minimums_met")
    @Setter
    private Boolean requiredMinimumsMet;

    /** Legacy receipt with a correction reference but no minimum constraint.
     * @param eventIdParam event identifier
     * @param attemptIdParam Motor attempt
     * @param eventTypeParam event type
     * @param processedParam whether it changed the attempt
     * @param correctionStatusParam correction status
     * @param qualityParam original score
     * @param correctionIdParam remote reference
     */
    public PracticalAttemptEventReceiptEntity(UUID eventIdParam, UUID attemptIdParam, String eventTypeParam,
            boolean processedParam, String correctionStatusParam, BigDecimal qualityParam, String correctionIdParam) {
        this(eventIdParam, attemptIdParam, eventTypeParam, processedParam, correctionStatusParam,
                qualityParam, correctionIdParam, null);
    }

    /** Receipt without a correction reference.
     * @param eventIdParam event identifier
     * @param attemptIdParam Motor attempt
     * @param eventTypeParam event type
     * @param processedParam whether it changed the attempt
     * @param correctionStatusParam correction status, or null
     * @param qualityParam score, or null
     */
    public PracticalAttemptEventReceiptEntity(UUID eventIdParam, UUID attemptIdParam, String eventTypeParam,
            boolean processedParam, String correctionStatusParam, BigDecimal qualityParam) {
        this(eventIdParam, attemptIdParam, eventTypeParam, processedParam, correctionStatusParam, qualityParam, null);
    }
}
