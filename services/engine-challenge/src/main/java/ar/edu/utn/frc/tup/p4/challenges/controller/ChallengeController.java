package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.AuthoringParametersResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogLookupRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogLookupResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeListQuery;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeListResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeStatusChangeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeOpeningResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeVersionResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.challenges.service.CourseCohortIds;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adaptation for challenge authoring, catalog and owned academic history. */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeController {
    /** OpenAPI success status. */
    private static final String HTTP_OK = "200";
    /** OpenAPI status for a missing or invalid identity. */
    private static final String HTTP_UNAUTHORIZED = "401";
    /** OpenAPI status for a refused role. */
    private static final String HTTP_FORBIDDEN = "403";
    /** OpenAPI description of {@link #HTTP_UNAUTHORIZED}. */
    private static final String NO_IDENTITY = "Missing or invalid identity";
    /** OpenAPI description of {@link #HTTP_FORBIDDEN}. */
    private static final String ACCESS_DENIED = "Access denied";

    /** Existing service catalog authority. */
    private static final String CATALOG_SCOPE = "challenges.catalog.read";
    /** Permission to read challenges of the caller's organization. */
    private static final String CHALLENGE_READ = "engine-challenge.challenge.read";
    /** Permission to author challenges of the caller's organization. */
    private static final String CHALLENGE_WRITE = "engine-challenge.challenge.write";
    /** Legacy role of professors, kept for the off and shadow modes. */
    private static final String PROFESSOR = "PROFESSOR";
    /** Legacy role of administrators. */
    private static final String ADMIN = "ADMIN";
    /** Legacy role of titular gestores, who also author challenges. */
    private static final String GESTOR = "GESTOR";
    /** Smallest allowed catalog page size. */
    private static final int MIN_PAGE_SIZE = 1;
    /** Existing bounded page size. */
    private static final int MAX_PAGE_SIZE = 100;
    /** Attempts per page when the professor review asks for none (issue #493). */
    private static final int DEFAULT_ATTEMPT_PAGE_SIZE = 20;
    /** Longest text the list accepts as a search. */
    private static final int MAX_SEARCH_LENGTH = 100;
    /** Draft and lifecycle use cases. */
    private final ChallengeLifecycle lifecycle;
    /** Versioned editing use cases. */
    private final ChallengeEditing editing;
    /** Professor-facing attempt list. */
    private final ChallengeAttemptQueries attemptQueries;
    /** Read use cases. */
    private final ChallengeReads reads;
    /** Full detail preview for teaching and management roles (issue #302). */
    private final ChallengePreview challengePreview;
    /** Global Courses defaults shown to the professor while authoring. */
    private final ChallengeAuthoringParameters authoringValues;

    /** Creates an incomplete draft.
     * @param request creation values
     * @param idempotencyKey optional key that makes a retry return the original draft
     * @param authentication gateway identity
     * @return created challenge
     */
    @PostMapping
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "create", summary = "Create a challenge as DRAFT",
            description = "Optionally accepts Idempotency-Key (8-128 visible ASCII characters). Reusing it with "
                    + "the same body replays the original 201 response; different content returns 409.")
    public ResponseEntity<ChallengeResponse> create(@Valid @RequestBody ChallengeCreateRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                lifecycle.create(request, CurrentUser.from(authentication), idempotencyKey));
    }

    /** Applies a lifecycle transition.
     * @param id identity
     * @param request requested status
     * @param authentication gateway identity
     * @return resulting challenge
     */
    @PatchMapping("/{id}/estado")
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "changeStatus", summary = "Publish or archive a challenge")
    public ChallengeResponse status(@PathVariable UUID id, @Valid @RequestBody ChallengeStatusChangeRequest request,
            Authentication authentication) {
        return lifecycle.status(id, request.status(), request.opening(), CurrentUser.from(authentication));
    }

    /** Applies a versioned academic edit.
     * @param id identity
     * @param request academic values
     * @param authentication gateway identity
     * @return resulting challenge
     */
    @PutMapping("/{id}")
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "editar", summary = "Edit a challenge definition, creating a new version if published",
            tags = {"challenge-edition-controller"})
    public ChallengeResponse edit(@PathVariable UUID id, @Valid @RequestBody ChallengeUpdateRequest request,
            Authentication authentication) {
        return editing.update(id, request, CurrentUser.from(authentication));
    }

    /** Reads identity, lifecycle and author without ownership filtering.
     * @param challengeId identity
     * @param authentication service with the catalog scope, or a person of the challenge's organization
     * @return catalog view
     */
    @GetMapping("/{challengeId}")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR},
            serviceScopes = {CATALOG_SCOPE})
    @PreAuthorize("hasAuthority('" + CATALOG_SCOPE + "') or " + GatewayPrincipal.PERSON)
    @Operation(operationId = "lookupChallenge", summary = "Look up a challenge by id",
            description = "Returns identity, lifecycle and author of a challenge: id, author id, status, "
                    + "current version and type. The author comes in and out of every status, drafts included, "
                    + "so a consumer can decide whether the caller may place the challenge. It never exposes "
                    + "the title, the instructions or the material reference. "
                    + "Reachable with a service token carrying the challenges.catalog.read scope, or with "
                    + "a professor or admin session. An archived challenge answers 200 with its status, "
                    + "never 404, so the caller can tell 'it does not exist' from 'it can no longer be used'.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Challenge found"),
            @ApiResponse(responseCode = HTTP_UNAUTHORIZED, description = NO_IDENTITY),
            @ApiResponse(responseCode = HTTP_FORBIDDEN, description = ACCESS_DENIED),
            @ApiResponse(responseCode = "404", description = "Challenge not found")
    })
    public ChallengeCatalogResponse catalog(@PathVariable UUID challengeId, Authentication authentication) {
        return catalogService(authentication)
                ? reads.catalog(challengeId)
                : reads.catalog(challengeId, CurrentUser.from(authentication));
    }

    /** Reads the name, lifecycle and attempt rules of any challenge of the caller's organization.
     * @param challengeId identity
     * @param authentication gateway identity
     * @return lightweight view
     */
    @GetMapping("/{challengeId}/summary")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "summarizeChallenge", summary = "Read the name and attempt rules of a challenge",
            description = "Returns title, type, status, difficulty, current version, retries and time limit "
                    + "of the current version. For professors, course managers and admins of the caller's "
                    + "organization, with no ownership check, so a node editor can name a colleague's "
                    + "challenge; a challenge of another organization answers 404. It never calls a content "
                    + "service, so it answers even when Tema 04 or Tema 05 are down. An archived challenge "
                    + "answers 200 with its status.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Challenge summary"),
            @ApiResponse(responseCode = HTTP_UNAUTHORIZED, description = NO_IDENTITY),
            @ApiResponse(responseCode = HTTP_FORBIDDEN, description = ACCESS_DENIED),
            @ApiResponse(responseCode = "404", description = "Challenge not found or of another organization")
    })
    public ChallengeSummaryResponse summary(@PathVariable UUID challengeId, Authentication authentication) {
        return reads.summary(challengeId, CurrentUser.from(authentication));
    }

    /** Previews the full challenge for teaching and management roles.
     * @param challengeId identity
     * @return challenge detail with its theoretical content, when it has any
     */
    @GetMapping("/{challengeId}/preview")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "previewChallenge", summary = "Preview a challenge for teaching staff",
            description = "Returns the complete detail of a challenge: statement, difficulty, current version, "
                    + "material reference and full configuration, plus Tema 04's content (questions in display "
                    + "order, without correction keys) when a theoretical challenge has content. "
                    + "It bypasses enrolment and ownership on purpose, so a professor or a gestor can verify "
                    + "a challenge from the roadmap without enrolling as a student. It never opens an attempt "
                    + "and never consumes lives, coins or items.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Challenge preview"),
            @ApiResponse(responseCode = HTTP_UNAUTHORIZED, description = NO_IDENTITY),
            @ApiResponse(responseCode = HTTP_FORBIDDEN, description = ACCESS_DENIED),
            @ApiResponse(responseCode = "404", description = "Challenge not found")
    })
    public ChallengePreviewResponse preview(@PathVariable UUID challengeId) {
        return challengePreview.preview(challengeId);
    }

    /** Pages attempts for professor review, newest first (issue #493).
     * Enforces that the caller owns the challenge or is an administrator.
     * @param id challenge identity
     * @param status optional attempt status filter
     * @param page zero-based page
     * @param size page size, at most 100
     * @param authentication caller, whose organization scopes the attempts
     * @return one page of matching attempts
     */
    @GetMapping("/{id}/intentos")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "listAttempts", summary = "List attempts for a challenge",
            description = "Returns one page of the attempts of a challenge, newest first, optionally filtered "
                    + "by status. page is zero-based and size defaults to 20, capped at 100. "
                    + "Only the authoring professor and admins can access this endpoint.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Attempts retrieved"),
            @ApiResponse(responseCode = "400", description = "page is negative or size is not between 1 and 100"),
            @ApiResponse(responseCode = HTTP_UNAUTHORIZED, description = NO_IDENTITY),
            @ApiResponse(responseCode = HTTP_FORBIDDEN, description = ACCESS_DENIED)
    })
    public ChallengeAttemptPageResponse attempts(@PathVariable UUID id,
            @RequestParam(required = false) AttemptStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + DEFAULT_ATTEMPT_PAGE_SIZE) int size,
            Authentication authentication) {
        return attemptQueries.listByChallenge(id, status, pageRequest(page, size), CurrentUser.from(authentication));
    }

    /** Reads the global Courses defaults that bound or explain what a professor configures.
     * @return global defaults the engine applies while authoring */
    @GetMapping("/authoring-parameters")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "readAuthoringParameters", summary = "Courses parameters used while authoring",
            description = "Read-only view of the global Courses defaults for PAR-01, PAR-02, PAR-04, PAR-05 "
                    + "and PAR-13: the retry ceiling a challenge may configure, the base experience by "
                    + "difficulty and complexity, and the quality and AI adjustments. These are global "
                    + "defaults, not the effective value of every cohort; the run-time retry allowance is "
                    + "also capped by the cohort ceiling. The same cached catalog validates a write.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Parameters currently applied"),
            @ApiResponse(responseCode = HTTP_UNAUTHORIZED, description = NO_IDENTITY),
            @ApiResponse(responseCode = HTTP_FORBIDDEN, description = ACCESS_DENIED),
            @ApiResponse(responseCode = "503", description = "Courses parameters are not available yet")
    })
    public AuthoringParametersResponse authoringParameters() {
        return authoringValues.read();
    }

    /** Lists matching challenge catalog entries.
     * @param status status filter
     * @param type type filter
     * @param difficulty difficulty filter
     * @param query archived, text, mandatory and content refinements
     * @param page zero-based page
     * @param size page size
     * @param authentication caller identity
     * @return matching challenge page */
    @GetMapping
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR},
            serviceScopes = {CATALOG_SCOPE})
    @PreAuthorize("hasAuthority('" + CATALOG_SCOPE + "') or " + GatewayPrincipal.PERSON)
    @Operation(operationId = "listChallenges", summary = "List challenges",
            description = "Returns challenges owned by the authenticated professor, or all challenges if ADMIN. "
                    + "A PUBLISHED status filter returns challenges from all authors. "
                    + "A service token with the challenges.catalog.read scope only sees PUBLISHED challenges "
                    + "from all authors: any other status filter returns an empty page and includeArchived is ignored. "
                    + "With course_cohort_id it sees only the published challenges of that cohort, always scoped to "
                    + "the organization of the token. "
                    + "Filters: status, type, difficulty (from current version). "
                    + "Refinements on the current version, applied before paging: search (case-insensitive, "
                    + "title and description), mandatoryOnly and hasContent. "
                    + "A service token ignores the refinements. "
                    + "Filtering by status=ARCHIVED requires includeArchived=true. "
                    + "Challenges with no current version are excluded, and size is capped at 100. "
                    + "course_cohort_id lists every challenge of that course cohort, in any state, when the caller "
                    + "teaches it (PROFESSOR, PROFESSOR_READ_ONLY or GESTOR); otherwise the answer is 403.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Challenges retrieved"),
            @ApiResponse(responseCode = HTTP_UNAUTHORIZED, description = NO_IDENTITY),
            @ApiResponse(responseCode = HTTP_FORBIDDEN, description = ACCESS_DENIED)
    })
    public ChallengeListResponse list(@RequestParam(required = false) ChallengeStatus status,
            @RequestParam(required = false) ChallengeType type, @RequestParam(required = false) ChallengeDifficulty difficulty,
            @ParameterObject ChallengeListQuery query, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size, Authentication authentication) {
        PageRequest pageable = pageRequest(page, size);
        if (query.search() != null && query.search().length() > MAX_SEARCH_LENGTH) {
            throw ValidationException.tooLong("search no puede superar " + MAX_SEARCH_LENGTH + " caracteres",
                    "search", query.search().length(), MAX_SEARCH_LENGTH);
        }
        if (catalogService(authentication)) {
            if (query.courseCohortId() == null) {
                return reads.serviceCatalog(status, type, difficulty, pageable);
            }
            String cohort = CourseCohortIds.canonical(query.courseCohortId());
            return reads.serviceCatalog(status, type, difficulty, cohort,
                    CurrentUser.organizationOf(authentication), pageable);
        }
        CurrentUser user = CurrentUser.from(authentication);
        if (query.courseCohortId() != null) {
            String cohort = CourseCohortIds.canonical(query.courseCohortId());
            return reads.listForCohort(cohort, status, type, difficulty, query, pageable, user);
        }
        UUID author = status == ChallengeStatus.PUBLISHED || user.admin() ? null : user.id();
        return reads.list(author, status, type, difficulty, query, pageable, user);
    }

    /** Looks up published challenges by identity.
     * @param request identifiers to look up
     * @return published matches */
    @PostMapping("/catalog/lookup")
    @RequirePermission(value = CHALLENGE_READ, serviceScopes = {CATALOG_SCOPE})
    @PreAuthorize("hasAuthority('" + CATALOG_SCOPE + "')")
    @Operation(operationId = "catalogLookup", summary = "Look up published challenges by identity",
            description = "Service-only: requires the challenges.catalog.read scope. Takes 1 to 100 challenge ids "
                    + "and returns id, status and title of those that are PUBLISHED. Unknown, DRAFT and ARCHIVED "
                    + "ids are omitted without error, duplicates are answered once and the order is not "
                    + "guaranteed. The title is that of the version in force and may be null.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = HTTP_OK, description = "Published challenges found"),
            @ApiResponse(responseCode = "400", description = "ids missing, empty, over 100 or not UUIDs"),
            @ApiResponse(responseCode = HTTP_UNAUTHORIZED, description = NO_IDENTITY),
            @ApiResponse(responseCode = HTTP_FORBIDDEN, description = ACCESS_DENIED)
    })
    public ChallengeCatalogLookupResponse catalogLookup(@RequestBody ChallengeCatalogLookupRequest request) {
        return reads.catalogLookup(request.ids());
    }

    /** Reads owned history.
     * @param id identity
     * @param authentication gateway identity
     * @return snapshots newest first
     */
    @GetMapping("/{id}/versiones")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "historial", summary = "List all versions of a challenge",
            tags = {"challenge-version-controller"})
    public List<ChallengeVersionResponse> history(@PathVariable UUID id, Authentication authentication) {
        return reads.history(id, CurrentUser.from(authentication));
    }

    /** Reads the opening date of an owned challenge.
     * @param id identity
     * @param authentication gateway identity
     * @return opening date
     */
    @GetMapping("/{id}/opening")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "readOpening", summary = "Read the opening date of a challenge",
            description = "Author-only. It is separate from the catalog lookup, whose contract other "
                    + "services consume.")
    public ChallengeOpeningResponse opening(@PathVariable UUID id, Authentication authentication) {
        return reads.opening(id, CurrentUser.from(authentication));
    }

    /** Reads an owned numbered snapshot.
     * @param id identity
     * @param number snapshot number
     * @param authentication gateway identity
     * @return snapshot view
     */
    @GetMapping("/{id}/versiones/{numero}")
    @RequirePermission(value = CHALLENGE_READ, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "version", summary = "Get a specific version of a challenge",
            tags = {"challenge-version-controller"})
    public ChallengeVersionResponse version(@PathVariable UUID id, @PathVariable("numero") Integer number,
            Authentication authentication) {
        return reads.version(id, number, CurrentUser.from(authentication));
    }

    private static boolean catalogService(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> CATALOG_SCOPE.equals(authority.getAuthority()));
    }

    private static PageRequest pageRequest(int page, int size) {
        if (page < 0) {
            throw ValidationException.outOfRange("page no puede ser negativo", "page", page, 0, null);
        }
        if (size < MIN_PAGE_SIZE) {
            throw ValidationException.outOfRange("size debe ser al menos 1", "size", size, MIN_PAGE_SIZE, MAX_PAGE_SIZE);
        }
        if (size > MAX_PAGE_SIZE) {
            throw ValidationException.outOfRange("size no puede superar " + MAX_PAGE_SIZE, "size", size,
                    MIN_PAGE_SIZE, MAX_PAGE_SIZE);
        }
        return PageRequest.of(page, size);
    }
}
