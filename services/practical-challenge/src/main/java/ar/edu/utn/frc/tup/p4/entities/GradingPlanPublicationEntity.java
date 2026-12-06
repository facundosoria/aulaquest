package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Immutable global automatic result; teacher text/grade amendments do not rewrite it. */
@Entity
@Table(name = "grading_plan_publications")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanPublicationEntity {
    /** Stable academic identity of the original run. */
    @Id @Column(name = "run_id", updatable = false) private UUID id;
    /** One initial automatic publication per attempt. */
    @Column(name = "attempt_id", nullable = false, updatable = false, unique = true, length = GradingPlanLimits.RESOURCE_ID_LENGTH)
    private String attemptId;
    /** Original canonical policy, never the latest candidate. */
    @Column(name = "plan_version_id", nullable = false, updatable = false) private UUID planVersionId;
    /** Original automatic grade, separate from any authoritative rectification. */
    @Column(name = "automatic_grade", nullable = false, updatable = false, precision = GradingPlanLimits.PERCENTAGE_PRECISION, scale = 2)
    private BigDecimal automaticGrade;
    /** Safe numeric breakdown and suggested minima verdict only. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "result_content", nullable = false, updatable = false) private String resultContent;
    /** Initial academic finality instant. */
    @Column(name = "published_at", nullable = false, updatable = false) private Instant publishedAt;

    /**
     * Creates the initial immutable numeric result under attempt/run locks.
     * @param run original run
     * @param grade calculated total
     * @param content safe original breakdown
     * @param now publication instant
     */
    public GradingPlanPublicationEntity(GradingPlanRunEntity run, BigDecimal grade, String content, Instant now) {
        id = run.getId();
        attemptId = run.getAttemptId();
        planVersionId = run.getPlanVersionId();
        automaticGrade = grade;
        resultContent = content;
        publishedAt = now.truncatedTo(ChronoUnit.MICROS);
    }
}
