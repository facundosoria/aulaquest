package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_regrade_plan_evidence} (V132).
 *
 * <p>Same role as {@link RetestBatchEntity}: the application writes the table with JDBC through
 * {@code RetestRepository}; this entity only lets Hibernate create it on H2 and validate it on PostgreSQL. The
 * foreign key lives only in V132.
 */
@Entity
@Table(name = "attempt_regrade_plan_evidence")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class RetestPlanEvidenceEntity {

    /** The re-correction the measurements belong to. */
    @Id
    @Column(name = "regrade_id", nullable = false, updatable = false)
    private UUID regradeId;

    /** The measurement of each deterministic criterion, as JSON: states and scores only. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "item_results", nullable = false, updatable = false)
    private String itemResults;

    /** When the measurements were taken. */
    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    /** The sandbox execution the aggregate facts belong to, or a stand-in for a local run. */
    @Column(name = "sandbox_execution_id", updatable = false)
    private String sandboxExecutionId;

    /** How many test cases the run reported (V133). */
    @Column(name = "tests_total", updatable = false)
    private Integer testsTotal;

    /** How many of them passed (V133). */
    @Column(name = "tests_passed", updatable = false)
    private Integer testsPassed;

    /** How many of them timed out (V133). */
    @Column(name = "tests_timed_out", updatable = false)
    private Integer testsTimedOut;
    /** Whether the mandatory condition of the challenge type held for this run (V147); null when none applies. */
    @Column(name = "type_gate_met")
    private Boolean typeGateMet;
}
