package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Earlier fact counted against an attempt's XP, frozen at opening. */
@Entity
@Table(name = "attempt_xp_penalty_source")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AttemptXpPenaltySourceEntity {
    /** Source kind of a failed attempt of the same series. */
    public static final String FAILED_ATTEMPT = "FAILED_ATTEMPT";
    /** Source kind of a recovery that resolved a depletion of the series. */
    public static final String RECOVERY = "RECOVERY";

    /** Row identity. */
    @Id
    private UUID id;

    /** Attempt the fact counts against. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** FAILED_ATTEMPT or RECOVERY. */
    @Column(name = "kind", nullable = false)
    private String kind;

    /** Failed attempt or recovery attempt named by the fact. */
    @Column(name = "source_attempt_id", nullable = false)
    private UUID sourceAttemptId;

    /** FAILED, ABANDONED or EXPIRED for a failure; null for a recovery. */
    @Column(name = "outcome")
    private String outcome;

    /** Whether Accounting confirmed the life the failure cost; null for a recovery. */
    @Column(name = "life_lost")
    private Boolean lifeLost;

    /** Depletion a recovery resolved; null for a failure. */
    @Column(name = "depletion_id")
    private UUID depletionId;

    /** Order of the fact within its kind. */
    @Column(name = "position", nullable = false)
    private int position;
}
