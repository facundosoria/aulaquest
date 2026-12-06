package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Accounting rejection of one Motor attempt closure event. */
@Entity
@Table(name = "attempt_liquidation_rejection")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AttemptLiquidationRejectionEntity {

    /** Maximum length of the Accounting reason code. */
    private static final int REASON_LENGTH = 64;

    /** Accounting event identity, used to deduplicate redeliveries. */
    @Id
    @Column(name = "event_id")
    private UUID eventId;

    /** Motor outbox event rejected by Accounting. */
    @Column(name = "closure_event_id", nullable = false)
    private UUID closureEventId;

    /** Motor attempt whose closure was rejected. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Business rejection reason from Accounting. */
    @Column(nullable = false, length = REASON_LENGTH)
    private String reason;

    /** Serialized invalidFields array, present only for INVALID_PAYLOAD. */
    @Column(name = "invalid_fields", columnDefinition = "TEXT")
    private String invalidFields;

    /** Time Motor received the rejection. */
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
}
