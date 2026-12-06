package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeVariantRequest;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeVariantResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeService;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Practical challenge authoring and query controller. The caller identity
 * comes from the headers the API Gateway propagates; each endpoint
 * authorizes by role, and the creator teacher id is the id of the
 * authenticated caller.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PracticalChallengeController {

    /**
     * Authority granted to a caller with the student role.
     */
    private static final String STUDENT_AUTHORITY = "ROLE_STUDENT";

    /**
     * HTTP status code of an internal server error, documented on every endpoint.
     */
    private static final String CODE_INTERNAL_SERVER_ERROR = "500";

    /**
     * Reason phrase of an internal server error, documented on every endpoint.
     */
    private static final String INTERNAL_SERVER_ERROR = "Internal Server Error";

    /** Role required to author practical challenges. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Coordinator role accepted by the cohort rule. */
    private static final String GESTOR_ROLE = "GESTOR";

    /** Platform administrator role accepted by the cohort rule. */
    private static final String ADMIN_ROLE = "ADMIN";

    /** Permission code that creates and edits challenges. */
    private static final String CHALLENGE_WRITE = "practical-challenge.challenge.write";

    /** Default page size when pagination parameters are provided without size. */
    private static final int DEFAULT_PAGE_SIZE = 50;

    /** Maximum allowed page size for challenge listings. */
    private static final int MAX_PAGE_SIZE = 100;

    /**
     * HTTP status code of a successful read, documented on those endpoints.
     */
    private static final String CODE_OK = "200";

    /**
     * HTTP status code of a caller who may see a challenge but not act on it.
     */
    private static final String CODE_FORBIDDEN = "403";

    /**
     * HTTP status code of a challenge that does not exist or is hidden.
     */
    private static final String CODE_NOT_FOUND = "404";

    /**
     * Documented answer of a challenge that does not exist or is hidden.
     */
    private static final String NOT_FOUND_DESCRIPTION =
            "The practical challenge does not exist or is hidden from the caller";

    /**
     * Closing sentence of the summary of the endpoints a teacher may call.
     */
    private static final String REQUIRES_PROFESSOR = "Requires the PROFESSOR role";

    /**
     * Practical challenge service.
     */
    private final PracticalChallengeService service;

    /**
     * Creates a practical challenge from the complete data, or materializes
     * the challenge Motor hands over from only its id. Idempotent: a challenge
     * that already exists is answered as it is. Only teachers can create.
     * @param request the data of the challenge to create, or its Motor id
     * @param authentication the caller, whose id is stored as the creator
     * @return the challenge, created or already present
     */
    @Operation(
            summary = "Create a practical challenge",
            description = "Creates or materializes a practical challenge and the reference repository "
                    + "that holds its content. It accepts the complete challenge data, or only the "
                    + "challengeId of a challenge Motor owns, whose metadata is read from Motor's "
                    + "authoring context. Idempotent: an existing challenge is answered as it is. "
                    + REQUIRES_PROFESSOR)
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = CODE_OK,
                    description = "The challenge, created or already present",
                    content = @Content(schema = @Schema(implementation = PracticalChallengeResponse.class))),
            @ApiResponse(
                    responseCode = "201",
                    description = "The challenge was accepted and its template repository is still being created "
                            + "(provisioning_status PROVISIONING)",
                    content = @Content(schema = @Schema(implementation = PracticalChallengeResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid data: neither the complete challenge data nor a bare Motor id",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_FORBIDDEN,
                    description = "The Motor challenge belongs to another professor or is not a practical challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "A concurrent creation of the same challenge won the race",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "503",
                    description = "Motor has no authoring context for the challenge, or cannot be reached",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_INTERNAL_SERVER_ERROR,
                    description = INTERNAL_SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR_ROLE, GESTOR_ROLE, ADMIN_ROLE})
    @PostMapping
    public ResponseEntity<PracticalChallengeResponse> create(
            @Valid @RequestBody PracticalChallengeRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        PracticalChallengeResponse challenge = service.create(request, authentication.getName());
        // A challenge whose repository is still being created was accepted, not completed: 201.
        // A challenge that already exists and is READY (or FAILED) answers 200.
        HttpStatus status = challenge.getProvisioningStatus() == ProvisioningStatus.PROVISIONING
                ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(challenge);
    }

    /**
     * Lists the practical challenges created by the caller, or, when a course cohort is named, the challenges
     * of that cohort whoever created them.
     * @param courseCohortId the cohort to list, or {@code null} for the caller's own challenges
     * @param page 0-based page number, or {@code null} for unpaged listing
     * @param size page size between 1 and 100 (default 50), or {@code null}
     * @param authentication the caller, a teacher
     * @return the challenges, from the most recent to the oldest
     */
    @Operation(
            summary = "List the practical challenges of the caller or of a course cohort",
            description = "Returns the summary of the practical challenges created by the caller. With "
                    + "course_cohort_id it returns the challenges of that cohort, whoever created them, to a caller "
                    + "who teaches the cohort; otherwise it answers 403. " + REQUIRES_PROFESSOR)
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = CODE_OK,
                    description = "Successful operation",
                    content = @Content(schema = @Schema(oneOf = {
                            PracticalChallengeSummaryResponse[].class,
                            PracticalChallengePagedResponse.class}))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid pagination parameters",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_FORBIDDEN,
                    description = "course_cohort_id names a cohort the caller does not teach",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_INTERNAL_SERVER_ERROR,
                    description = INTERNAL_SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR_ROLE, GESTOR_ROLE, ADMIN_ROLE})
    @GetMapping
    public Object findAll(
            @Parameter(description = "Cohort whose challenges are listed, whoever created them")
            @RequestParam(name = "course_cohort_id", required = false) String courseCohortId,
            @Parameter(description = "0-based page number")
            @RequestParam(name = "page", required = false) Integer page,
            @Parameter(description = "Page size between 1 and 100 (default 50)")
            @RequestParam(name = "size", required = false) Integer size,
            @Parameter(hidden = true) Authentication authentication) {
        if (size != null && page == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size requires page parameter");
        }
        if (page != null) {
            if (page < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be greater than or equal to 0");
            }
            int resolvedSize = size != null ? size : DEFAULT_PAGE_SIZE;
            if (resolvedSize < 1 || resolvedSize > MAX_PAGE_SIZE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size must be between 1 and 100");
            }
            if (courseCohortId == null) {
                return service.findPaged(authentication.getName(), page, resolvedSize);
            }
            return service.findPagedOfCourse(courseCohortId, authentication.getName(), page, resolvedSize);
        }
        if (courseCohortId == null) {
            return service.findAll(authentication.getName());
        }
        return service.findAllOfCourse(courseCohortId, authentication.getName());
    }

    /**
     * Finds the detail of a practical challenge by id. The creator sees all
     * of it and a student sees it without the content repository reference.
     * @param id the challenge id
     * @param authentication the caller, a teacher or a student
     * @return the challenge found
     */
    @Operation(
            summary = "Find a practical challenge by id",
            description = "Returns the detail of a practical challenge. The creator sees all of it; "
                    + "a student does not receive the content repository reference. "
                    + "Requires the PROFESSOR or STUDENT role")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = CODE_OK,
                    description = "Successful operation",
                    content = @Content(schema = @Schema(implementation = PracticalChallengeResponse.class))),
            @ApiResponse(
                    responseCode = CODE_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_INTERNAL_SERVER_ERROR,
                    description = INTERNAL_SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.read", legacyRoles = {PROFESSOR_ROLE, GESTOR_ROLE, ADMIN_ROLE, "STUDENT"})
    @GetMapping("/{id}")
    public PracticalChallengeResponse findById(
            @PathVariable String id,
            @Parameter(hidden = true) Authentication authentication) {
        boolean student = authentication.getAuthorities().stream()
                .anyMatch(authority -> STUDENT_AUTHORITY.equals(authority.getAuthority()));
        return service.findById(id, authentication.getName(), student);
    }

    /**
     * Edits the statement of a practical challenge. The challenge belongs to its course cohort: a professor or
     * coordinator of the cohort may edit it; the statement is re-derived into the template repository.
     * @param id the challenge id
     * @param request the new statement
     * @param authentication the caller, who must be allowed to edit the challenge
     * @return the challenge updated
     */
    @Operation(
            summary = "Edit the statement of a practical challenge",
            description = "Updates the statement of a practical challenge and re-derives the consigna file "
                    + "of its template repository. A professor or coordinator of the challenge's course cohort may "
                    + "edit it; a read-only teacher gets 403. " + REQUIRES_PROFESSOR)
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = CODE_OK,
                    description = "Practical challenge updated",
                    content = @Content(schema = @Schema(implementation = PracticalChallengeResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid data",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_FORBIDDEN,
                    description = "The caller sees the challenge but may not edit it (a read-only teacher)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "503",
                    description = "The Git workspace of the course is not available",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_INTERNAL_SERVER_ERROR,
                    description = INTERNAL_SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR_ROLE, GESTOR_ROLE, ADMIN_ROLE})
    @PatchMapping("/{id}")
    public PracticalChallengeResponse update(
            @PathVariable String id,
            @Valid @RequestBody PracticalChallengeUpdateRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        return service.update(id, request, authentication.getName());
    }

    /**
     * Creates an extra variant of a practical challenge. The variant shares the Motor id of the pool base
     * and is provisioned like it, but Motor is not told about it. Whoever may edit the base may add one.
     * @param id the id of the pool base the variant is created from
     * @param request the optional body with the name the teacher gives the variant
     * @param authentication the caller, who must be allowed to edit the base
     * @return the variant, still PROVISIONING
     */
    @Operation(
            summary = "Create a variant of a practical challenge",
            description = "Adds an extra variant to the pool of a practical challenge. The variant copies the "
                    + "statement and the course of the base and gets its own template repository, provisioned in "
                    + "the background. Motor is not notified. Sokoban challenges and variants cannot have "
                    + "variants. A professor or coordinator of the challenge's course cohort may add one; a "
                    + "read-only teacher gets 403. Requires the PROFESSOR role")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "201",
                    description = "The variant was accepted and its template repository is still being created "
                            + "(provisioning_status PROVISIONING)",
                    content = @Content(schema = @Schema(implementation = PracticalChallengeResponse.class))),
            @ApiResponse(
                    responseCode = CODE_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_FORBIDDEN,
                    description = "The caller sees the challenge but may not edit it (a read-only teacher)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "422",
                    description = "The challenge cannot have variants: it is a variant, or a Sokoban challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_INTERNAL_SERVER_ERROR,
                    description = INTERNAL_SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR_ROLE, GESTOR_ROLE, ADMIN_ROLE})
    @PostMapping("/{id}/variants")
    public ResponseEntity<PracticalChallengeResponse> createVariant(
            @PathVariable String id,
            @Valid @RequestBody(required = false) ChallengeVariantRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        String name = request == null ? null : request.getName();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createVariant(id, authentication.getName(), name));
    }

    /**
     * Lists the rows of the pool of a practical challenge the caller may see: the base first, then the variants.
     * @param id the id of a row of the pool
     * @param authentication the caller, who must be allowed to see the challenge
     * @return the rows of the pool, oldest first after the base
     */
    @Operation(
            summary = "List the variants of a practical challenge",
            description = "Returns every row of the pool of a practical challenge, the base first and then its "
                    + "variants in creation order. A professor, read-only teacher or coordinator of the challenge's "
                    + "course cohort may read it. " + REQUIRES_PROFESSOR)
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = CODE_OK,
                    description = "Successful operation"),
            @ApiResponse(
                    responseCode = CODE_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = CODE_INTERNAL_SERVER_ERROR,
                    description = INTERNAL_SERVER_ERROR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.read", legacyRoles = {PROFESSOR_ROLE, GESTOR_ROLE, ADMIN_ROLE})
    @GetMapping("/{id}/variants")
    public List<ChallengeVariantResponse> findVariants(
            @PathVariable String id,
            @Parameter(hidden = true) Authentication authentication) {
        return service.findVariants(id, authentication.getName());
    }

    /**
     * Removes a failed variant from the pool. The row is kept for audit; the pool stops listing it.
     * @param id the id of the pool base
     * @param variantId the id of the failed variant
     * @param authentication the caller, who must be allowed to edit the base
     */
    @Operation(
            summary = "Remove a failed variant of a practical challenge",
            description = "Logically removes a FAILED variant from the pool of its base. The row, its content and "
                    + "its audit stay; the pool and the editor stop seeing it. " + REQUIRES_PROFESSOR)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "The variant was removed from the pool"),
            @ApiResponse(
                    responseCode = CODE_NOT_FOUND,
                    description = NOT_FOUND_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "422",
                    description = "The base is not a pool base or the variant is not FAILED",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR_ROLE, GESTOR_ROLE, ADMIN_ROLE})
    @DeleteMapping("/{id}/variants/{variantId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeVariant(@PathVariable String id, @PathVariable String variantId,
            @Parameter(hidden = true) Authentication authentication) {
        service.removeVariant(id, variantId, authentication.getName());
    }
}
