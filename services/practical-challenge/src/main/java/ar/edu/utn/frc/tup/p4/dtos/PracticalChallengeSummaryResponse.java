package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Practical challenge summary for listing.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PracticalChallengeSummaryResponse {

    /**
     * The challenge id.
     */
    private String id;

    /**
     * The challenge title.
     */
    private String title;

    /**
     * The challenge difficulty.
     */
    private Difficulty difficulty;

    /**
     * The challenge creation date and time.
     */
    @JsonProperty("creation_datetime")
    private Instant creationDatetime;

    /**
     * The number of test cases of the current version, or {@code null}
     * when it cannot be counted (the test files live in the challenge's
     * Git repository, not in the database).
     */
    @JsonProperty("test_count")
    private Integer testCount;

    /**
     * The number of rows of the challenge's pool, the base included; 1 for a
     * challenge without variants.
     */
    @JsonProperty("variant_count")
    private int variantCount;
}
