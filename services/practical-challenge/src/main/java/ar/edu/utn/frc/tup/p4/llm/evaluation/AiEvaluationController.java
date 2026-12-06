package ar.edu.utn.frc.tup.p4.llm.evaluation;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;

/** AI-use evaluation of an attempt, read by its student or by an assigned teacher. */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
public class AiEvaluationController {
    /** Authorized evaluation query. */
    private final AiEvaluationQueryService service;

    /**
     * Reads an attempt's evaluation: a student their own, a professor their course's.
     * @param attemptId requested attempt
     * @param authentication authenticated student or professor
     * @param response private cache policy, also applied on failures
     * @return published evaluation or 404 without revealing another learner's data
     */
    @GetMapping("/{attemptId}/ai-evaluation")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.correction.read", legacyRoles = {"STUDENT", "PROFESSOR"})
    @Operation(summary = "Read the AI-use evaluation of an attempt",
            description = "Student owner or assigned teacher. Original criterion scores and explanations from the "
                    + "locally stored evaluator event. Does not return transcripts, prompts, confidence or rubric "
                    + "anchors, and never reevaluates.")
    public ResponseEntity<AiEvaluationResponse> find(@PathVariable String attemptId,
            Authentication authentication, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return service.find(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication))
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
