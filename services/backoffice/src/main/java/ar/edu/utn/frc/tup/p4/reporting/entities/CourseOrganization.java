package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * First trusted organization association observed for a course event.
 */
@Entity
@Table(name = "course_organization", schema = "reporting")
@SQLRestriction("invalidated_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class CourseOrganization {

    /** Maximum length of the course identifier. */
    private static final int COURSE_ID_LENGTH = 64;

    /** Maximum length of the operator invalidation classification. */
    private static final int INVALIDATION_REASON_LENGTH = 64;

    /** Course identifier reported by the Courses producer. */
    @Id
    @Column(name = "course_id", nullable = false, length = COURSE_ID_LENGTH)
    private String courseId;

    /** Organization reported by the Courses producer. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Moment the association was first stored. */
    @Column(name = "registered_at", nullable = false, updatable = false)
    private OffsetDateTime registeredAt;

    /** Moment an operator quarantined a proven wrong association; null means active. */
    @Column(name = "invalidated_at")
    private OffsetDateTime invalidatedAt;

    /** Classification kept with the original association and its journal. */
    @Column(name = "invalidation_reason", length = INVALIDATION_REASON_LENGTH)
    private String invalidationReason;

    /**
     * Stamps the row when the Courses event establishes the association.
     */
    @PrePersist
    void stampRegistration() {
        if (registeredAt == null) {
            registeredAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
    }
}
