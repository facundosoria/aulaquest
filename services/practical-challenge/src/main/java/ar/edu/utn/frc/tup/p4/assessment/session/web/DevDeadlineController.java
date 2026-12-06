package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptCloseAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Dev-only helpers: move the mocked deadline (M2) or record a submit (M8).
 * Only in the dev profile, and only on the student's own attempt.
 */
@Tag(name = "Assessment (dev)", description = "Development helpers of the assessment module")
@RestController
@Profile("dev")
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
@RequestMapping("${app.api.private-path}/assessment/dev/attempts/{attemptId}")
public class DevDeadlineController {

    /** Mocked deadline source. */
    private final MockAttemptDeadlineAdapter deadlines;

    /** Mocked attempt close. */
    private final MockAttemptCloseAdapter closes;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Organization ownership checks for the overridden attempt. */
    private OrganizationAccess organizationAccess;

    /**
     * Creates the controller.
     * @param deadlineSource mocked deadline source
     * @param closeSource mocked attempt close
     * @param attemptRepository attempts of the students
     */
    public DevDeadlineController(MockAttemptDeadlineAdapter deadlineSource, MockAttemptCloseAdapter closeSource,
            AttemptJpaRepository attemptRepository) {
        this.deadlines = deadlineSource;
        this.closes = closeSource;
        this.attempts = attemptRepository;
    }

    /**
     * Wires organization checks for the owned development attempt.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Body of the override request and of its answer.
     * @param deadline the deadline of the attempt
     */
    public record DeadlineRequest(@NotNull Instant deadline) {
    }

    /**
     * Moves the deadline of an attempt of the caller.
     * @param attemptId the attempt
     * @param callerId the student identifier supplied by the gateway
     * @param request the new deadline
     * @return the deadline now in force
     */
    @Operation(summary = "Move the mocked deadline of an own attempt (dev profile only)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Deadline moved"),
            @ApiResponse(responseCode = "403", description = "Attempt not the caller's (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found (attempt-not-found)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PutMapping("/deadline")
    public DeadlineRequest overrideDeadline(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Valid @RequestBody DeadlineRequest request) {
        requireOwn(attemptId, callerId);
        deadlines.override(attemptId, request.deadline());
        return request;
    }

    /**
     * Mock M8 of the submit: closes the attempt of the caller from now on.
     * @param attemptId the attempt
     * @param callerId the student identifier supplied by the gateway
     * @return no content
     */
    @Operation(summary = "Record a submit of an own attempt (dev profile only)")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PostMapping("/close")
    public ResponseEntity<Void> close(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        requireOwn(attemptId, callerId);
        closes.recordSubmitNow(attemptId);
        return ResponseEntity.noContent().build();
    }

    private void requireOwn(String attemptId, String callerId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> missingAttempt(attemptId));
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        if (!AttemptOwnership.isOwner(attempt, callerId)) {
            throw new AssessmentAccessDeniedException();
        }
    }

    private RuntimeException missingAttempt(String attemptId) {
        AttemptNotFoundException legacyNotFound = new AttemptNotFoundException(attemptId);
        return organizationAccess == null ? legacyNotFound : organizationAccess.missingResource(legacyNotFound);
    }
}
