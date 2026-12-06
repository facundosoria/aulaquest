package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Node-level challenge parameters the Roadmap gate reports alongside its eligibility
 * decision (#302). Server-to-server data: a student never sends these, so the engine can
 * apply them without trusting the request body.
 *
 * <p>Absent values mean "no override" and the pinned challenge version stays in charge.
 * An empty {@code allowed_item_types} is not an absence: it forbids every item.
 *
 * @param timeLimitMinutes session time limit in minutes, or null when the version applies
 * @param allowedRetries retries allowed by the node, or null when the version applies
 * @param allowedItemTypes exact item types the node allows, empty for none, or null
 * @param isExam whether the node runs the challenge as an exam, or null when unreported
 * @param difficulty difficulty key published by PAR-01, or null when unreported (#403)
 * @param usesAi whether the node uses AI, or null when the challenge version decides
 * @param aiRoles AI roles the node grants, empty for none, or null when the version decides
 * @param itemsAllowed whether the node admits items at all, or null when the version applies
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoadmapNodeParameters(
        @JsonProperty("time_limit_minutes")
        Integer timeLimitMinutes,

        @JsonProperty("allowed_retries")
        Integer allowedRetries,

        @JsonProperty("allowed_item_types")
        List<String> allowedItemTypes,

        @JsonProperty("is_exam")
        Boolean isExam,

        @JsonProperty("difficulty")
        String difficulty,

        @JsonProperty("uses_ai")
        Boolean usesAi,

        @JsonProperty("ai_roles")
        List<String> aiRoles,

        @JsonProperty("items_allowed")
        Boolean itemsAllowed) {

    /**
     * Backward-compatible constructor omitting the difficulty override.
     *
     * @param timeLimitMinutesValue session time limit in minutes
     * @param allowedRetriesValue retries allowed by the node
     * @param allowedItemTypesValue exact item types the node allows
     * @param isExamValue whether the node runs the challenge as an exam
     */
    public RoadmapNodeParameters(
            Integer timeLimitMinutesValue,
            Integer allowedRetriesValue,
            List<String> allowedItemTypesValue,
            Boolean isExamValue) {
        this(timeLimitMinutesValue, allowedRetriesValue, allowedItemTypesValue, isExamValue, null);
    }

    /**
     * Backward-compatible constructor omitting the AI and item overrides.
     *
     * @param timeLimitMinutesValue session time limit in minutes
     * @param allowedRetriesValue retries allowed by the node
     * @param allowedItemTypesValue exact item types the node allows
     * @param isExamValue whether the node runs the challenge as an exam
     * @param difficultyValue difficulty key published by PAR-01
     */
    public RoadmapNodeParameters(
            Integer timeLimitMinutesValue,
            Integer allowedRetriesValue,
            List<String> allowedItemTypesValue,
            Boolean isExamValue,
            String difficultyValue) {
        this(timeLimitMinutesValue, allowedRetriesValue, allowedItemTypesValue, isExamValue,
                difficultyValue, null, null, null);
    }
}
