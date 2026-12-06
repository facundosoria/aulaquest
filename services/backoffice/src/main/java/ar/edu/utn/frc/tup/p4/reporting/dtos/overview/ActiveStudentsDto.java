package ar.edu.utn.frc.tup.p4.reporting.dtos.overview;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Distinct students, and how many of them had activity recently.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ActiveStudentsDto {

    /** Whether the values are shown. */
    private OverviewStatus status;

    /** Distinct students in scope, or null when hidden. */
    private Long students;

    /** Students with activity in the last 7 days, or null when hidden. */
    @JsonProperty("last_seven_days")
    private Long lastSevenDays;

    /** Students with activity in the last 30 days, or null when hidden. */
    @JsonProperty("last_thirty_days")
    private Long lastThirtyDays;
}
