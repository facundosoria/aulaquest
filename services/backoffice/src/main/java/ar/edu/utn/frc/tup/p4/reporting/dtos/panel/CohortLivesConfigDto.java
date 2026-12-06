package ar.edu.utn.frc.tup.p4.reporting.dtos.panel;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Effective PAR-12 of one cohort (HU24): how many lives a student starts with
 * and how many hearts the panel draws. It is the same for every student of the
 * cohort; the current lives of each student come from T08.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CohortLivesConfigDto {

    /** Lives a student starts with. */
    @JsonProperty("initial_lives")
    private int initialLives;

    /** Upper bound of the lives of a student: the number of hearts to draw. */
    @JsonProperty("max_lives")
    private int maxLives;

    /** Where the values were read from. */
    private LivesConfigSource source;
}
