package ar.edu.utn.frc.tup.p4.reporting.dtos;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * DTO for an enrolled student record in a cohort roster.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CohortRosterDto {

    /** Unique course identifier. */
    private String courseId;

    /** Unique student identifier. */
    private String studentId;

    /** Timestamp when student was enrolled in the course. */
    private OffsetDateTime enrolledAt;

    /** Source synchronization system (e.g. T02_SYNC). */
    private String source;
}
