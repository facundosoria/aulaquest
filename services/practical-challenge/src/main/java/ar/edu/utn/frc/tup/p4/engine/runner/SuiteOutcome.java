package ar.edu.utn.frc.tup.p4.engine.runner;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Outcome of one suite of the answer, as the run reported it. It is what the
 * correction remembers of a suite, so the student projection can show the state
 * and the score of the suites a professor allows without a second read of the
 * sandbox.
 *
 * <p>{@code visibility} is the professor's setting and never reaches a student:
 * the projection of a student response drops it. {@code approved} and the two
 * amounts are nullable because the answer reports them only for a completed,
 * gradable run, and because a suite whose visibility is the score alone must not
 * tell the student whether it was approved.
 *
 * @param id id of the suite in the grading manifest
 * @param visibility what the student may see of it
 * @param approved whether the suite evaluated something and passed it all
 * @param earned points earned, null when the answer reported none
 * @param max points available, null when the answer reported none
 * @param completed whether the suite was completed
 * @param componentId component the suite belongs to, null unless the run is multi-component
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record SuiteOutcome(String id, SuiteVisibility visibility, Boolean approved, BigDecimal earned,
        BigDecimal max, boolean completed, @JsonProperty("component_id") String componentId) {

    /**
     * Backward-compatible creator for JSON deserialization and callers
     * that omit the completed flag.
     * @param suiteId id of the suite
     * @param suiteVisibility visibility setting
     * @param approvedState whether approved
     * @param earnedScore earned score
     * @param maxScore max score
     * @param owner component the suite belongs to, may be null
     */
    @JsonCreator
    public SuiteOutcome(
            @JsonProperty("id") String suiteId,
            @JsonProperty("visibility") SuiteVisibility suiteVisibility,
            @JsonProperty("approved") Boolean approvedState,
            @JsonProperty("earned") BigDecimal earnedScore,
            @JsonProperty("max") BigDecimal maxScore,
            @JsonProperty("component_id") String owner) {
        this(suiteId, suiteVisibility, approvedState, earnedScore, maxScore, true, owner);
    }

    /**
     * Completed suite of a run with no components.
     * @param suiteId id of the suite
     * @param suiteVisibility visibility setting
     * @param approvedState whether approved
     * @param earnedScore earned score
     * @param maxScore max score
     */
    public SuiteOutcome(String suiteId, SuiteVisibility suiteVisibility, Boolean approvedState, BigDecimal earnedScore,
            BigDecimal maxScore) {
        this(suiteId, suiteVisibility, approvedState, earnedScore, maxScore, true, null);
    }

    /**
     * Suite of a run with no components.
     * @param suiteId id of the suite
     * @param suiteVisibility visibility setting
     * @param approvedState whether approved
     * @param earnedScore earned score
     * @param maxScore max score
     * @param suiteCompleted whether the suite was completed
     */
    public SuiteOutcome(String suiteId, SuiteVisibility suiteVisibility, Boolean approvedState, BigDecimal earnedScore,
            BigDecimal maxScore, boolean suiteCompleted) {
        this(suiteId, suiteVisibility, approvedState, earnedScore, maxScore, suiteCompleted, null);
    }

    /** Completion is internal execution evidence, not part of the public result. */
    @JsonIgnore
    @Override
    public boolean completed() {
        return completed;
    }
}
