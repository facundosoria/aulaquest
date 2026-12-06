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
import lombok.Setter;

/** Confirmed challenge life debit that left the student at zero lives. */
@Entity
@Table(name = "attempt_life_depletion")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AttemptLifeDepletionEntity {

    /** Accounting LIFE_DEBITED event identity, deduplicates redeliveries. */
    @Id
    @Column(name = "event_id")
    private UUID eventId;

    /** Motor attempt whose failure was debited. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Organization of the debited attempt. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Student left without lives. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Course cohort of the life account. */
    @Column(name = "course_id", nullable = false)
    private UUID courseId;

    /** Time Accounting recorded the debit. */
    @Column(name = "debited_at", nullable = false)
    private Instant debitedAt;

    /** Time Motor received the debit. */
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    /** Whether Accounting reversed the debit. */
    @Column(name = "reversed", nullable = false)
    private boolean reversed;
}
