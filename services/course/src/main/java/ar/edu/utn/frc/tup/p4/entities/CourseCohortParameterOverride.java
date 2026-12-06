package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/** Cohort-specific override of a COURSE parameter. */
@Entity
@Table(name = "course_cohort_parameter_override", uniqueConstraints = @UniqueConstraint(
        name = "uq_course_cohort_parameter_override", columnNames = {"course_cohort_id", "param_key"}))
@Getter
@Setter
@NoArgsConstructor
@SuppressWarnings("PMD.CommentRequired")
public class CourseCohortParameterOverride {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    @Column(name = "param_key", nullable = false, length = 50)
    private String paramKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "parameter_value", nullable = false)
    private String value;

    @Column(name = "based_on_global_version", nullable = false)
    private Integer basedOnGlobalVersion;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Version
    @Column(nullable = false)
    private Integer revision;
}
