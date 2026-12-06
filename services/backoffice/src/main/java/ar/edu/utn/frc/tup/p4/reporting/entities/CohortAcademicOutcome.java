package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Final academic status counts of one archived cohort, as Courses sent
 * them with {@code COURSE_COHORT_ARCHIVED} (tpi-course#289). Counts only:
 * no enrollment, no student and no instant. The codes are stored
 * literally; the rates read them later.
 */
@Entity
@Table(name = "cohort_academic_outcome", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CohortAcademicOutcome {

    /** Maximum character length of the course identifier. */
    private static final int COURSE_ID_LENGTH = 64;

    /** Cohort the counts belong to. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false,
            length = COURSE_ID_LENGTH)
    private String courseId;

    /** Organization that owns the cohort. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Active VALIDATED enrollments of the cohort when it was archived. */
    @Column(name = "validated_enrollments", nullable = false)
    private int validatedEnrollments;

    /** Enrollments by final academic status code, as stored by Courses. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "status_counts", nullable = false)
    private Map<String, Integer> statusCounts = new HashMap<>();

    /**
     * Counts the enrollments that ended in any of the given statuses.
     *
     * @param codes final academic status codes to add up
     * @return the enrollments in those statuses; a missing code counts zero
     */
    public int countOf(Collection<String> codes) {
        int total = 0;
        for (String code : codes) {
            total += statusCounts.getOrDefault(code, 0);
        }
        return total;
    }
}
