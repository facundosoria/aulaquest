package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Roadmap eligibility decision response.
 *
 * @param eligible whether the student is eligible to start the challenge
 * @param reason ineligibility reason if not eligible, or null
 * @param isMandatory node obligatoriness (G09-HU39), or null when unreported
 * @param attemptType attempt type Roadmap reports, or null when absent or unknown
 * @param customParameters node-level challenge parameters (#302), or null when unreported
 * @param isExam whether the node is an exam, or null
 * @param aiAllowed effective node AI policy, or null when Roadmap does not report it
 * @param courseSectionId Cursos section the node is anchored to, or null when Roadmap does not report it
 * @param aiPolicy node AI assistance level (gate v1.9), or null when Roadmap predates it
 * @param studentException per-student exception for this node, or null when the student has none
 * @param effectiveUntil effective closing instant of the student's window, or null when unlimited
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoadmapEligibilityResponse(
        @JsonProperty("eligible")
        boolean eligible,
        @JsonProperty("reason")
        String reason,
        @JsonProperty("is_mandatory")
        Boolean isMandatory,
        @JsonProperty("attempt_type")
        String attemptType,
        @JsonProperty("custom_parameters")
        RoadmapNodeParameters customParameters,
        @JsonProperty("is_exam")
        Boolean isExam,
        @JsonProperty("ai_allowed")
        Boolean aiAllowed,
        @JsonProperty("course_section_id")
        UUID courseSectionId,
        @JsonProperty("ai_policy")
        String aiPolicy,
        @JsonProperty("student_exception")
        RoadmapStudentException studentException,
        @JsonProperty("effective_until")
        Instant effectiveUntil) {

    /** Creates a response without a reported course section.
     * @param eligibleValue eligibility decision
     * @param reasonValue ineligibility reason, or null
     * @param isMandatoryValue node obligatoriness, or null
     * @param attemptTypeValue attempt type Roadmap reports, or null
     * @param parametersValue node-level challenge parameters, or null
     * @param isExamValue whether the node is an exam, or null
     * @param aiAllowedValue effective node AI policy, or null
     */
    public RoadmapEligibilityResponse(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            String attemptTypeValue, RoadmapNodeParameters parametersValue, Boolean isExamValue,
            Boolean aiAllowedValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, parametersValue, isExamValue,
                aiAllowedValue, null, null, null, null);
    }

    /** Creates a response without a reported mandatory flag or attempt type.
     * @param eligibleValue eligibility decision
     * @param reasonValue ineligibility reason, or null
     */
    public RoadmapEligibilityResponse(boolean eligibleValue, String reasonValue) {
        this(eligibleValue, reasonValue, null, null, null, null, null);
    }

    /** Creates a response without a reported attempt type.
     * @param eligibleValue eligibility decision
     * @param reasonValue ineligibility reason, or null
     * @param isMandatoryValue node obligatoriness, or null
     */
    public RoadmapEligibilityResponse(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, null, null, null, null);
    }

    /** Creates a response without reported node parameters or exam flag.
     * @param eligibleValue eligibility decision
     * @param reasonValue ineligibility reason, or null
     * @param isMandatoryValue node obligatoriness, or null
     * @param attemptTypeValue attempt type Roadmap reports, or null
     */
    public RoadmapEligibilityResponse(
            boolean eligibleValue, String reasonValue, Boolean isMandatoryValue, String attemptTypeValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, null, null, null);
    }

    /** Creates a response without reported node parameters.
     * @param eligibleValue eligibility decision
     * @param reasonValue ineligibility reason, or null
     * @param isMandatoryValue node obligatoriness, or null
     * @param attemptTypeValue attempt type Roadmap reports, or null
     * @param isExamValue whether the node is an exam, or null
     */
    public RoadmapEligibilityResponse(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            String attemptTypeValue, Boolean isExamValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, null, isExamValue, null);
    }

    /** Creates a response without a top-level exam flag.
     * @param eligibleValue eligibility decision
     * @param reasonValue ineligibility reason, or null
     * @param isMandatoryValue node obligatoriness, or null
     * @param attemptTypeValue attempt type Roadmap reports, or null
     * @param parametersValue node-level challenge parameters, or null
     */
    public RoadmapEligibilityResponse(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            String attemptTypeValue, RoadmapNodeParameters parametersValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, parametersValue, null, null);
    }

    /** Creates a response without a reported node AI policy.
     * @param eligibleValue eligibility decision
     * @param reasonValue ineligibility reason, or null
     * @param isMandatoryValue node obligatoriness, or null
     * @param attemptTypeValue attempt type Roadmap reports, or null
     * @param parametersValue node-level challenge parameters, or null
     * @param isExamValue whether the node is an exam, or null
     */
    public RoadmapEligibilityResponse(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            String attemptTypeValue, RoadmapNodeParameters parametersValue, Boolean isExamValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, parametersValue, isExamValue, null);
    }

    /**
     * Convenience method to map reason to closed vocabulary enum.
     *
     * @return matching RoadmapIneligibilityReason or null
     */
    public RoadmapIneligibilityReason ineligibilityReason() {
        return RoadmapIneligibilityReason.fromString(reason);
    }
}
