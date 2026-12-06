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

/** Accounting release of one life hold, recorded without touching academic state. */
@Entity
@Table(name = "attempt_life_hold_release")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AttemptLifeHoldReleaseEntity {

    /** Maximum length of the Accounting release reason code. */
    private static final int REASON_LENGTH = 64;

    /** Maximum length of the Accounting life hold identifier. */
    private static final int HOLD_LENGTH = 36;

    /** Accounting event identity, used to deduplicate redeliveries. */
    @Id
    @Column(name = "event_id")
    private UUID eventId;

    /** Motor attempt whose reservation the hold belonged to. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Accounting life hold identifier that was released. */
    @Column(name = "life_hold_id", nullable = false, length = HOLD_LENGTH)
    private String lifeHoldId;

    /** Accounting release reason code, stored as sent. */
    @Column(name = "release_reason", nullable = false, length = REASON_LENGTH)
    private String releaseReason;

    /** Instant Accounting released the hold. */
    @Column(name = "released_at", nullable = false)
    private Instant releasedAt;

    /** Time Motor received the release. */
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
}
