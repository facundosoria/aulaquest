package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeIntro;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeIntroResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Translates the student's challenge introduction to HTTP. */
@RestController
public class ChallengeIntroController {
    /** Authority the Gateway gives to students. */
    private static final String STUDENT_ROLE = "ROLE_STUDENT";
    /** Permission to read what a roadmap node holds for a student. */
    private static final String NODE_READ = "engine-challenge.node-attempt.read";

    /** Introduction reader. */
    private final ChallengeIntro introductions;

    /**
     * Creates the controller.
     *
     * @param reader introduction reader
     */
    public ChallengeIntroController(ChallengeIntro reader) {
        this.introductions = reader;
    }

    /**
     * Reads what a student sees before opening an attempt.
     *
     * @param courseId course or cohort the challenge is opened from
     * @param challengeId challenge identity
     * @param authentication identity propagated by the Gateway
     * @return the statement and the attempt rules
     */
    @GetMapping("${app.api.private-path}/courses/{courseId}/challenges/{challengeId}/intro")
    @RequirePermission(value = NODE_READ, legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "getChallengeIntro", summary = "Read a challenge introduction",
            description = "Returns the author's HTML statement of a published challenge of the caller's "
                    + "organization and the rules of its attempts (retries, time limit, deadline, threshold and "
                    + "rewards), so the student reads them before opening an attempt. The statement is the raw "
                    + "HTML the author saved: the client must sanitize it before rendering. A student must be "
                    + "enrolled in the course when the Courses check is enabled; courseId only scopes that check. "
                    + "A draft, an archived challenge or one of another organization answers 404. It never opens "
                    + "an attempt.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Challenge introduction"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity"),
            @ApiResponse(responseCode = "403", description = "Access denied or not enrolled in the course"),
            @ApiResponse(responseCode = "404",
                    description = "Challenge not found, not published, of another organization, or no organization"),
            @ApiResponse(responseCode = "503", description = "Courses could not confirm the enrollment")
    })
    public ChallengeIntroResponse intro(@PathVariable UUID courseId, @PathVariable UUID challengeId,
            Authentication authentication) {
        return introductions.intro(courseId, challengeId, CurrentUser.from(authentication), isStudent(authentication));
    }

    private static boolean isStudent(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> STUDENT_ROLE.equals(authority.getAuthority()));
    }
}
