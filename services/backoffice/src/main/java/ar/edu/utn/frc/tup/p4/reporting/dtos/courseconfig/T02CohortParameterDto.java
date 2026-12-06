package ar.edu.utn.frc.tup.p4.reporting.dtos.courseconfig;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One course parameter of a cohort as T02 answers it: DEFAULT or OVERRIDDEN
 * and the effective value. The mode is plain text, so a mode that T02 adds
 * later never breaks the read.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T02CohortParameterDto {

    /** DEFAULT (inherits the global value) or OVERRIDDEN (own value of the cohort). */
    private String mode;

    /** Effective value, free JSON; PAR-12 holds initial_lives and max_lives. */
    private Object value;

    /** Global version the override was based on; null in DEFAULT. */
    @JsonProperty("based_on_global_version")
    private Integer basedOnGlobalVersion;
}
