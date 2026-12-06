package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Schema mapping of {@code attempt_regrade_references} (V132).
 *
 * <p>Same role as {@link RetestBatchEntity}: the application writes the table with JDBC through
 * {@code RetestRepository}; this entity only lets Hibernate create it on H2 and validate it on PostgreSQL.
 */
@Entity
@Table(name = "attempt_regrade_references")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class RetestReferencesEntity {

    /** Length of the kind, as V132 declares it. */
    private static final int KIND_LENGTH = 12;

    /** Length of a commit, as V132 declares it. */
    private static final int SHA_LENGTH = 40;

    /** The re-correction the references belong to. */
    @Id
    @Column(name = "regrade_id", nullable = false, updatable = false)
    private UUID regradeId;

    /** Which kind of baseline the references name: bug fixing or refactoring. */
    @Column(name = "kind", nullable = false, updatable = false, length = KIND_LENGTH)
    private String kind;

    /** The template commit the attempt started from. */
    @Column(name = "template_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String templateSha;

    /** The tests commit the run is graded with. */
    @Column(name = "tests_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String testsSha;

    /** The ready baseline of that template and tests. */
    @Column(name = "baseline_id", nullable = false, updatable = false)
    private UUID baselineId;
}
