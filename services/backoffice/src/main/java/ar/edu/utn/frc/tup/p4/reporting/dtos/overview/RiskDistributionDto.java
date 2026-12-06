package ar.edu.utn.frc.tup.p4.reporting.dtos.overview;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Map;

/**
 * Enrollments (student in a course) per risk level. The risk is computed per
 * course, so a student enrolled in two courses counts twice.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RiskDistributionDto {

    /** Whether the values are shown. */
    private OverviewStatus status;

    /** Enrollments in scope, or null when the values are hidden. */
    private Long enrollments;

    /** Enrollments per level, every level present; null when hidden. */
    private Map<RiskLevel, Long> levels;
}
