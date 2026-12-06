package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestPlan;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What a retest of a challenge would run if the professor asked for it now.
 *
 * @param publishedRevision the newest published revision, or null when the challenge was never published
 * @param outdated submissions a batch for all would take
 * @param sandboxOnly of those, the ones that only run again in the sandbox
 * @param mayNeedAi of those, the ones whose AI criteria may be scored again
 * @param maxAiCalls the most calls to the AI evaluator the batch could take
 * @param skippedByReason outdated submissions that cannot run again, counted by the name of the reason
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestPlanResponse(@JsonProperty("published_revision") Integer publishedRevision,
        @JsonProperty("outdated") int outdated, @JsonProperty("sandbox_only") int sandboxOnly,
        @JsonProperty("may_need_ai") int mayNeedAi, @JsonProperty("max_ai_calls") int maxAiCalls,
        @JsonProperty("skipped_by_reason") Map<String, Integer> skippedByReason) {

    /**
     * Maps the plan to its answer.
     * @param plan the plan
     * @return the answer
     */
    public static RetestPlanResponse from(RetestPlan plan) {
        Map<String, Integer> skipped = new LinkedHashMap<>();
        plan.skippedByReason().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> skipped.put(entry.getKey().name(), entry.getValue()));
        return new RetestPlanResponse(plan.publishedRevision(), plan.outdated(), plan.sandboxOnly(),
                plan.mayNeedAi(), plan.maxAiCalls(), skipped);
    }
}
