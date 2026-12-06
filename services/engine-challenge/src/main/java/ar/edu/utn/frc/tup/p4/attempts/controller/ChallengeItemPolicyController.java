package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.ChallengeItemPolicyQuery;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ChallengeItemPolicyResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Translates the student's pre-opening item-policy read to HTTP (#489). */
@RestController
public class ChallengeItemPolicyController {
    /** Authority the Gateway gives to students. */
    private static final String STUDENT_ROLE = "ROLE_STUDENT";
    /** Permission to read what a roadmap node holds for a student. */
    private static final String NODE_READ = "engine-challenge.node-attempt.read";

    /** Item-policy reader. */
    private final ChallengeItemPolicyQuery policies;

    /**
     * Creates the controller.
     * @param query item-policy reader
     */
    public ChallengeItemPolicyController(ChallengeItemPolicyQuery query) {
        this.policies = query;
    }

    /**
     * Reads the item rules the student's attempt would follow, before opening it.
     * @param courseId course or cohort the challenge is opened from
     * @param challengeId challenge identity
     * @param nodeId Roadmap node the attempt opens from
     * @param authentication identity propagated by the Gateway
     * @return items allowed, Accounting effect codes, maximum and exam flag
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/challenges/{challengeId}/item-policy")
    @RequirePermission(value = NODE_READ, legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "getChallengeItemPolicy", summary = "Read the item rules of the next attempt",
            description = "Returns the item rules the student's attempt of a published challenge would follow: "
                    + "the version's rules narrowed by the node decisions the Roadmap gate reports (its switch and "
                    + "its list), exactly as the opening applies them before reserving. An attempt already open "
                    + "answers the rules it froze. Effects travel as Accounting codes. Without node_id only the "
                    + "version's rules apply. Nothing is reserved and no attempt is created.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Item rules of the attempt"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity"),
            @ApiResponse(responseCode = "403", description = "Access denied or not enrolled in the course"),
            @ApiResponse(responseCode = "404",
                    description = "Challenge not found, not published, of another organization, or no organization"),
            @ApiResponse(responseCode = "503", description = "Roadmap or Courses could not answer")
    })
    public ChallengeItemPolicyResponse itemPolicy(@PathVariable UUID courseId, @PathVariable UUID challengeId,
            @Parameter(description = "Roadmap node the attempt opens from")
            @RequestParam(value = "node_id", required = false) UUID nodeId,
            Authentication authentication) {
        return policies.read(courseId, challengeId, nodeId, CurrentUser.from(authentication),
                isStudent(authentication));
    }

    private static boolean isStudent(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> STUDENT_ROLE.equals(authority.getAuthority()));
    }
}
