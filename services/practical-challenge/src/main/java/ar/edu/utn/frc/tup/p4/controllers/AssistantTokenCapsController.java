package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.AssistantTokenCapsRequest;
import ar.edu.utn.frc.tup.p4.dtos.AssistantTokenCapsResponse;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.services.AssistantTokenCapsService;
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

/** Teacher authoring of per-level assistant limits. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequirePerson
@RequirePermission(value = "practical-challenge.rubric.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
public class AssistantTokenCapsController {

    /** Wire key of the limit of the socratic tutor level. */
    private static final String SOCRATIC = "socratic_tutor_max_tokens";

    /** Wire key of the limit of the assisted level. */
    private static final String ASSISTED = "assisted_max_tokens";

    /** Wire key of the limit of the agent level. */
    private static final String AGENT = "agent_max_tokens";

    /** The only keys a replacement may carry. */
    private static final Set<String> FIELDS = Set.of(SOCRATIC, ASSISTED, AGENT);

    /** Largest limit a teacher may set. */
    private static final int MAX_TOKENS = 100_000_000;

    /** Reads and replaces the limits under the challenge access policy. */
    private final AssistantTokenCapsService service;

    /**
     * Reads all three limits.
     * @param id challenge id
     * @param authentication the caller
     * @return the current limits
     */
    @GetMapping("/challenges/{challenge_id}/assistant-token-caps")
    public AssistantTokenCapsResponse get(@PathVariable("challenge_id") String id, Authentication authentication) {
        return service.get(id, authentication.getName());
    }

    /**
     * Replaces all three limits, requiring explicit nulls for unset limits.
     * @param id challenge id
     * @param body the three limits, each null or an integer from 1 to the maximum
     * @param authentication the caller
     * @return the new limits, or the problem that rejects the body
     */
    @PutMapping("/challenges/{challenge_id}/assistant-token-caps")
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
        for (String field : FIELDS) {
            if (!validLimit(body.get(field))) {
                return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.VALIDATION_ERROR,
                        "validation-error", "Each field must be null or an integer between 1 and " + MAX_TOKENS,
                        Map.of("field", field));
            }
        }
        return ResponseEntity.ok(service.put(id, authentication.getName(), new AssistantTokenCapsRequest(
                integer(body.get(SOCRATIC)), integer(body.get(ASSISTED)), integer(body.get(AGENT)))));
    }

    private static boolean validLimit(JsonNode value) {
        if (value == null) {
            return false;
        }
        return value.isNull() || value.isIntegralNumber() && value.canConvertToInt()
                && value.intValue() >= 1 && value.intValue() <= MAX_TOKENS;
    }

    private static Integer integer(JsonNode value) {
        return value.isNull() ? null : value.intValue();
    }
}
