package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.AssistantUsageBudgetRequest;
import ar.edu.utn.frc.tup.p4.dtos.AssistantUsageBudgetResponse;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.services.AssistantUsageBudgetService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;

/** Teacher authoring of the per-attempt assistant usage budget (turns only). */
@RestController
@RequestMapping("${app.api.private-path}")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
public class AssistantUsageBudgetController {

    /** Wire key of the turn budget. */
    private static final String MAX_TURNS = "max_turns";

    /** The only keys a replacement may carry. */
    private static final Set<String> FIELDS = Set.of(MAX_TURNS);

    /** Reads and replaces the budget under the challenge access policy. */
    private final AssistantUsageBudgetService service;

    /**
     * Reads the budget.
     * @param id challenge id
     * @param authentication the caller
     * @return the current budget
     */
    @GetMapping("/challenges/{challenge_id}/assistant-usage-budget")
    public AssistantUsageBudgetResponse get(@PathVariable("challenge_id") String id, Authentication authentication) {
        return service.get(id, authentication.getName());
    }

    /**
     * Replaces the budget, requiring an explicit null for unlimited.
     * @param id challenge id
     * @param body the turn limit: null, or any positive integer
     * @param authentication the caller
     * @return the new budget, or the problem that rejects the body
     */
    @PutMapping("/challenges/{challenge_id}/assistant-usage-budget")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.rubric.write", legacyRoles = {"PROFESSOR"})
    public ResponseEntity<?> put(@PathVariable("challenge_id") String id, @RequestBody JsonNode body,
            Authentication authentication) {
        if (!body.isObject()) {
            return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST, "Expected an object");
        }
        for (var entry : body.properties()) {
            if (!FIELDS.contains(entry.getKey())) {
                return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST, "Unknown field");
            }
        }
        if (!validLimit(body.get(MAX_TURNS))) {
            return invalid(MAX_TURNS);
        }
        return ResponseEntity.ok(service.put(id, authentication.getName(), new AssistantUsageBudgetRequest(
                integer(body.get(MAX_TURNS)))));
    }

    private static ResponseEntity<?> invalid(String field) {
        return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.VALIDATION_ERROR,
                "validation-error", "The field must be null or a positive integer", Map.of("field", field));
    }

    private static boolean validLimit(JsonNode value) {
        if (value == null) {
            return false;
        }
        return value.isNull() || value.isIntegralNumber() && value.canConvertToInt() && value.intValue() >= 1;
    }

    private static Integer integer(JsonNode value) {
        return value.isNull() ? null : value.intValue();
    }
}
