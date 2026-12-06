package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEventPayloadService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEvidenceSummaryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentTimelineQueryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptTelemetryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TelemetryAdmission;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceReadFilter;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceReadFilter.SourceFilter;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.EvidenceSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePage;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.AttemptEnvironmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.EvidenceSummaryResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.TimelinePageResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorEvidenceQueryService;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidencePage;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidenceItem;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorEvidenceSelection;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.BindParam;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Private read API a professor uses to review the evidence of an attempt (TML-022,
 * CON-200). Read only: it never changes a grade, a status or a permission (TML-020).
 */
@Tag(name = "Evidence review", description = "Teacher-facing read model of assessment evidence")
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/evidence")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class EvidenceReadController {

    /** Successful read status in OpenAPI. */
    private static final String STATUS_OK = "200";
    /** Refused read status in OpenAPI. */
    private static final String STATUS_FORBIDDEN = "403";
    /** Missing evidence status in OpenAPI. */
    private static final String STATUS_NOT_FOUND = "404";
    /** Disabled environment status in OpenAPI. */
    private static final String STATUS_UNAVAILABLE = "503";

    /** Default bounded tutor metadata page size. */
    private static final int DEFAULT_TUTOR_PAGE_SIZE = 20;
    /** Audit category shared by tutor metadata and literal reads. */
    private static final String TUTOR_READ_ACTION = "TUTOR_INTERACTIONS";
    /** Catalog permission for teacher-facing assessment evidence. */
    private static final String ASSESSMENT_EVIDENCE_READ_PERMISSION = "practical-challenge.assessment-evidence.read";
    /** Legacy role accepted while authorization is off or in shadow mode. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";

    /** Stored camelCase members of an AI event and the snake_case wire member added beside each one. */
    private static final Map<String, String> SNAKE_CASE_AI_MEMBERS = Map.of(
            "credentialScope", "credential_scope",
            "skippedKeys", "skipped_keys",
            "usedTokens", "used_tokens",
            "capTokens", "cap_tokens",
            "classifierStatus", "classifier_status");

    /** Summary read model builder. */
    private final AssessmentEvidenceSummaryService summaryService;

    /** Timeline read model builder. */
    private final AssessmentTimelineQueryService timelineService;

    /** Lazy payload reader of TML-022. */
    private final AssessmentEventPayloadService payloadService;

    /** Access policy of TML-021. */
    private final EvidenceAccessPolicy accessPolicy;

    /** Append-only access audit of TML-023. */
    private final EvidenceAccessAuditService auditService;

    /** Environment mode of the attempt (SES-017). */
    private final AttemptEnvironmentModePort environmentMode;

    /** Master switch of the assessment environment (TML-026). */
    private final AssessmentProperties assessmentProperties;

    /** Attempt lookup. */
    private final AttemptJpaRepository attempts;

    /** Source IP resolver, reused from the session module. */
    private final ClientIpResolver clientIpResolver;

    /** Local tutor evidence query, distinct from LLM history. */
    private final TutorEvidenceQueryService tutorEvidence;

    /** Bounded payload-free chart read. */
    private final AttemptTelemetryService telemetryService;

    /** Admission covers remote authorization, local queries and access audit. */
    private final TelemetryAdmission telemetryAdmission;

    /** Reads teacher telemetry without bypassing the existing private guard, even for an empty range.
     * @param attemptId attempt under review
     * @param fromTs optional inclusive UTC start
     * @param toTs optional exclusive UTC end
     * @param bucketSeconds optional catalog resolution
     * @param callerId gateway-validated actor
     * @param authentication validated authorities
     * @param request audit metadata source
     * @return bounded private telemetry
     */
    @Operation(summary = "Read bounded attempt telemetry",
            description = "UTC half-open range; observed states and payload-free aggregates. No final watermark.")
    @ApiResponses({
        @ApiResponse(responseCode = STATUS_OK, description = "Bounded private projection, including authorized empty ranges",
                content = @Content(schema = @Schema(implementation = AttemptTelemetryResponse.class))),
        @ApiResponse(responseCode = "400", description = "Invalid UTC range or unsupported/incompatible bucket"),
        @ApiResponse(responseCode = "401", description = "Missing validated identity"),
        @ApiResponse(responseCode = STATUS_FORBIDDEN, description = "Evidence or course access denied"),
        @ApiResponse(responseCode = STATUS_NOT_FOUND, description = "Attempt not found"),
        @ApiResponse(responseCode = "422", description = "Explicit projection or source-history budget overflow"),
        @ApiResponse(responseCode = "429", description = "Actor or instance concurrency exhausted; Retry-After applies"),
        @ApiResponse(responseCode = STATUS_UNAVAILABLE, description = "Environment, course source or bounded read unavailable")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/telemetry")
    public ResponseEntity<AttemptTelemetryResponse> telemetry(@PathVariable String attemptId,
            @RequestParam(name = "from_ts", required = false) String fromTs,
            @RequestParam(name = "to_ts", required = false) String toTs,
            @RequestParam(name = "bucket_seconds", required = false) Integer bucketSeconds,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        var permit = telemetryAdmission.acquire(callerId);
        try (permit) {
            authorize(attemptId, callerId, authentication, request, "TELEMETRY");
            AttemptTelemetryResponse response = telemetryService.read(attemptId, fromTs, toTs, bucketSeconds);
            // item_count counts returned projection objects, not events, buckets or HTTP retries.
            int items = response.series().size() + response.lanes().size() + response.spans().size()
                    + response.markers().size() + response.clockEpisodes().size();
            auditService.granted(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                    "TELEMETRY", null, items, clientIpResolver.resolve(request)));
            return ResponseEntity.ok().header("Cache-Control", "private, no-store").body(response);
        }
    }

    /**
     * Reads all local tutor outcomes under the existing evidence access policy.
     * @param attemptId attempt under review
     * @param query cursor, bounded page size and optional metadata predicates
     * @param callerId gateway caller
     * @param authentication gateway authorities
     * @param request request for audit metadata
     * @return stored evidence, without invoking or replaying LLM
     */
    @Operation(summary = "Read tutor request evidence",
            description = "Local questions and all outcomes; this is not the LLM conversation history.")
    @ApiResponses({
        @ApiResponse(responseCode = STATUS_OK, description = "Bounded local tutor evidence page"),
        @ApiResponse(responseCode = "400", description = "Invalid cursor or limit"),
        @ApiResponse(responseCode = "401", description = "Missing validated identity"),
        @ApiResponse(responseCode = STATUS_FORBIDDEN, description = "Evidence access denied"),
        @ApiResponse(responseCode = STATUS_NOT_FOUND, description = "Attempt not found"),
        @ApiResponse(responseCode = STATUS_UNAVAILABLE, description = "Assessment environment disabled")
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/tutor-interactions")
    public ResponseEntity<TutorEvidencePage> tutorInteractions(@PathVariable String attemptId,
            @Parameter(hidden = true) TutorQuery query,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        authorize(attemptId, callerId, authentication, request, "TUTOR_INTERACTIONS");
        UUID cursor = query.cursor();
        int limit = query.limit() == null ? DEFAULT_TUTOR_PAGE_SIZE : query.limit();
        var filter = EvidenceReadFilter.parse(query.fromTs(), query.toTs(), SourceFilter.NONE);
        boolean metadataOnly = Boolean.TRUE.equals(query.metadataOnly());
        if ((query.fromTs() != null || query.toTs() != null || query.outcome() != null) && !metadataOnly) {
            throw new IllegalArgumentException("Filtered tutor reads require metadata_only");
        }
        TutorEvidencePage page = metadataOnly ? tutorEvidence.readMetadata(attemptId, cursor, limit,
                new TutorEvidenceSelection(filter.fromTs(), filter.toTs(),
                    query.outcome() == null ? null : TutorInteractionOutcome.valueOf(query.outcome())))
                : tutorEvidence.read(attemptId, cursor, limit);
        auditService.granted(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                TUTOR_READ_ACTION, cursor == null ? null : cursor.toString(), page.items().size(),
                clientIpResolver.resolve(request)));
        return ResponseEntity.ok(page);
    }

    /** Reads one literal tutor exchange lazily through the same teacher access policy.
     * @param attemptId owning attempt
     * @param interactionId selected interaction
     * @param callerId validated actor
     * @param authentication validated authorities
     * @param request audit metadata
     * @return retained exchange or not found without cross-attempt disclosure
     */
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/tutor-interactions/{interactionId}")
    public ResponseEntity<TutorEvidenceItem> tutorInteraction(
            @PathVariable String attemptId, @PathVariable UUID interactionId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        authorize(attemptId, callerId, authentication, request, TUTOR_READ_ACTION);
        var item = tutorEvidence.readOne(attemptId, interactionId)
                .orElseThrow(() -> new EvidenceEventNotFoundException(interactionId.toString()));
        auditService.granted(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                TUTOR_READ_ACTION, interactionId.toString(), 1, clientIpResolver.resolve(request)));
        return ResponseEntity.ok().header("Cache-Control", "private, no-store").body(item);
    }

    /**
     * Returns the evidence summary of an attempt.
     * @param attemptId the attempt
     * @param callerId the caller identifier supplied by the gateway
     * @param authentication the caller, for its authorities
     * @param request the request, for the source IP
     * @return the summary, or a CON-600 problem
     */
    @Operation(
            summary = "Read the evidence summary of an attempt",
            description = "Returns the sessions, chain verdict, gaps, flags, confidence counts and anchor "
                    + "status of an attempt. Evidence only: it never changes a grade or a permission.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_OK, description = "Summary returned",
                    content = @Content(schema = @Schema(implementation = EvidenceSummaryResponse.class))),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = "Caller may not read evidence (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_NOT_FOUND, description = "The attempt does not exist (attempt-not-found)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_UNAVAILABLE, description = "Environment disabled for the attempt (assessment-disabled)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/summary")
    public ResponseEntity<EvidenceSummaryResponse> summary(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        AttemptEntity attempt = authorize(attemptId, callerId, authentication, request, "SUMMARY");
        EvidenceSummary summary = summaryService.summarize(UUID.fromString(attemptId));
        auditService.granted(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                "SUMMARY", null, summary.sessions().size(), clientIpResolver.resolve(request)));
        return ResponseEntity.ok(EvidenceSummaryResponse.from(summary, attempt.getStudentId(),
                attempt.getCourseCohortId()));
    }

    /**
     * Returns a page of the evidence timeline of an attempt.
     * @param attemptId the attempt
     * @param callerId the caller identifier supplied by the gateway
     * @param authentication the caller, for its authorities
     * @param request the request, for the source IP
     * @param query the cursor, limit and filters of the page
     * @return the page, or a CON-600 problem
     */
    @Operation(
            summary = "Read a page of the evidence timeline of an attempt",
            description = "Returns the ordered timeline with an opaque cursor. The type parameter accepts one "
                    + "event type or a comma-separated union. Optional paired from_ts/to_ts UTC bounds are "
                    + "inclusive/exclusive and at most 24 hours. Types, time and exact source predicates intersect "
                    + "before pagination; confidence matches the read-time projection. Evidence only.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_OK, description = "Page returned",
                    content = @Content(schema = @Schema(implementation = TimelinePageResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid cursor, event type selection or exact predicates"),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = "Caller may not read evidence (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_NOT_FOUND, description = "The attempt does not exist (attempt-not-found)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_UNAVAILABLE, description = "Environment disabled for the attempt (assessment-disabled)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping("/timeline")
    public ResponseEntity<TimelinePageResponse> timeline(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request,
            @Parameter(hidden = true) TimelineQuery query) {
        authorize(attemptId, callerId, authentication, request, "TIMELINE");
        TimelinePage page = timelineService.read(UUID.fromString(attemptId),
                new AssessmentTimelineQueryService.TimelineQuery(query.cursor(), query.limit(), query.type(),
                        query.confidence(), EvidenceReadFilter.parse(
                                query.fromTs(), query.toTs(), SourceFilter.parse(
                                        query.stream(), query.origin(), query.sessionId(), query.eventId())),
                                Boolean.TRUE.equals(query.includeRegistrations())));
        auditService.granted(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                "TIMELINE", query.cursor(), page.items().size(), clientIpResolver.resolve(request)));
        return ResponseEntity.ok(TimelinePageResponse.from(page));
    }

    /**
     * Returns the stored payload of one event, or its erasure marker (TML-022, CON-008).
     * @param attemptId the attempt
     * @param eventId the event
     * @param callerId the caller identifier supplied by the gateway
     * @param authentication the caller, for its authorities
     * @param request the request, for the source IP
     * @return the typed payload or the erasure marker, or a CON-600 problem
     */
    @Operation(
            summary = "Read the stored payload of an evidence event",
            description = "Returns the typed payload of the event, or its erasure marker (CON-008) when it was "
                    + "erased. Evidence only: it never changes a grade or a permission.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = STATUS_OK, description = "Payload returned"),
            @ApiResponse(responseCode = STATUS_FORBIDDEN, description = "Caller may not read evidence (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_NOT_FOUND, description = "Attempt or event not found (attempt-not-found, event-not-found)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = STATUS_UNAVAILABLE, description = "Environment disabled for the attempt (assessment-disabled)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = ASSESSMENT_EVIDENCE_READ_PERMISSION, legacyRoles = {PROFESSOR_ROLE},
            sensitive = true)
    @GetMapping("/events/{eventId}/payload")
    public ResponseEntity<JsonNode> payload(@PathVariable String attemptId, @PathVariable UUID eventId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) HttpServletRequest request) {
        authorize(attemptId, callerId, authentication, request, "PAYLOAD");
        JsonNode payload = withSnakeCaseAiMetadata(payloadService.payload(UUID.fromString(attemptId), eventId));
        auditService.granted(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                "PAYLOAD", null, 1, clientIpResolver.resolve(request)));
        Optional<UUID> auditId = payloadService.erasureAuditId(UUID.fromString(attemptId), eventId);
        if (auditId.isPresent()) {
            String auditPath = request.getRequestURI().replace("/events/" + eventId + "/payload",
                    "/events/" + auditId.orElseThrow() + "/payload");
            return ResponseEntity.ok().header("Link", "<" + auditPath + ">; rel=\"related\"").body(payload);
        }
        return ResponseEntity.ok(payload);
    }

    // The stored AI payload keeps its camelCase members (history is not renamed); the read adds the snake_case copy of
    // the members the BYOK work introduced. Only a copy is touched, and an erasure marker has none of these members.
    private static JsonNode withSnakeCaseAiMetadata(JsonNode stored) {
        if (!(stored instanceof ObjectNode) || SNAKE_CASE_AI_MEMBERS.keySet().stream().noneMatch(stored::has)) {
            return stored;
        }
        ObjectNode copy = ((ObjectNode) stored).deepCopy();
        SNAKE_CASE_AI_MEMBERS.forEach((storedName, wire) -> {
            JsonNode value = stored.get(storedName);
            if (value != null && !copy.has(wire)) {
                copy.set(wire, "skippedKeys".equals(storedName) ? onlyProviderAndReason(value) : value);
            }
        });
        return copy;
    }

    // A skipped key is shown by provider and reason only: whatever else was stored is never returned.
    private static ArrayNode onlyProviderAndReason(JsonNode skipped) {
        ArrayNode shown = JsonNodeFactory.instance.arrayNode();
        for (JsonNode item : skipped) {
            shown.addObject().put("provider", item.path("provider").asString(""))
                    .put("reason", item.path("reason").asString(""));
        }
        return shown;
    }

    private AttemptEntity authorize(String attemptId, String callerId, Authentication authentication,
            HttpServletRequest request, String action) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> accessPolicy.missingResource(new EvidenceAttemptNotFoundException(attemptId)));
        if (!accessPolicy.canReadEvidence(callerId, authorities(authentication), attempt)) {
            auditService.denied(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                    action, null, null, clientIpResolver.resolve(request)));
            throw new AssessmentAccessDeniedException();
        }
        if (!assessmentProperties.enabled()
                && environmentMode.modeOf(attemptId) != AttemptEnvironmentModePort.EnvironmentMode.ENVIRONMENT) {
            throw new AttemptEnvironmentDisabledException();
        }
        return attempt;
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(authority -> !"ROLE_PERSON".equals(authority))
                .collect(Collectors.toSet());
    }

    private String rolesOf(Authentication authentication) {
        return String.join(",", authorities(authentication));
    }

    /**
     * The cursor, limit and filters of a timeline page request (CON-502).
     *
     * @param cursor the opaque cursor of the next page, or null for the first
     * @param limit the page size, clamped to the configured bounds
     * @param type one event type or a comma-separated union, or null
     * @param confidence the confidence label filter, or null
     * @param fromTs inclusive UTC server timestamp
     * @param toTs exclusive UTC server timestamp
     * @param stream exact stream
     * @param origin exact origin
     * @param sessionId owning session
     * @param eventId exact event
     * @param includeRegistrations include registration envelopes, not independent executions
     */
    public record TimelineQuery(String cursor, Integer limit, String type, String confidence,
            @BindParam("from_ts") String fromTs,
            @BindParam("to_ts") String toTs, String stream, String origin,
            @BindParam("session_id") String sessionId,
            @BindParam("event_id") String eventId,
            @BindParam("include_registrations") Boolean includeRegistrations) {
        /** Existing query constructor for callers without chart predicates.
         * @param cursorValue opaque position
         * @param limitValue page size
         * @param typeValue exact type
         * @param confidenceValue projected confidence
         */
        public TimelineQuery(String cursorValue, Integer limitValue, String typeValue, String confidenceValue) {
            this(cursorValue, limitValue, typeValue, confidenceValue, null, null, null, null, null, null, null);
        }
    }

    /** Tutor metadata selection; default reads retain the existing literal-content contract.
     * @param cursor stable interaction cursor
     * @param limit bounded page size
     * @param fromTs inclusive UTC reservation time
     * @param toTs exclusive UTC reservation time
     * @param outcome exact local outcome
     * @param metadataOnly explicit content-free table read
     */
    public record TutorQuery(UUID cursor, Integer limit, @BindParam("from_ts") String fromTs,
            @BindParam("to_ts") String toTs, String outcome, @BindParam("metadata_only") Boolean metadataOnly) { }
}
