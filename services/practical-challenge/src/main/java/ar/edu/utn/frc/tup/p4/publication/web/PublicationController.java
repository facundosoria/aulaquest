package ar.edu.utn.frc.tup.p4.publication.web;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService.Answer;

import io.swagger.v3.oas.annotations.Operation;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Service-to-service endpoint through which Motor asks Practical to freeze a draft. */
@RestController
@RequestMapping("${app.api.private-path}/publications")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PublicationController {

    /** Logger of the refusals. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PublicationController.class);

    /** Signed identity of the person on whose behalf the calling service acts. */
    static final String DELEGATED_USER = "X-Delegated-User";

    /** Freezes, replays or refuses. */
    private final PublicationFreezeService freezes;

    /**
     * Freezes a draft by challenge and operation.
     * @param request the draft to freeze and who asks
     * @param organizationId the explicit tenant selector, which must own the persisted challenge
     * @param delegatedUser the signed delegated identity, which must be the professor in {@code requested_by}
     * @return 201 when frozen, 200 when replayed, 409 on a conflict, 422 when it cannot be frozen and 503 while
     *         the feature is disabled
     */
    @PostMapping("/freeze")
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.publication.freeze')")
    @Operation(summary = "Freeze a draft into an immutable publication",
            description = "Service-only and idempotent by (challenge_id, operation_id). Practical observes the refs, "
                    + "hashes and runtime digests itself and refuses unless every item is verified. A retry of a "
                    + "frozen operation replays the stored identity; the same operation with another "
                    + "draft_revision is OPERATION_REUSED. The organization_id query parameter must own the "
                    + "challenge (otherwise the generic 404, replays included) and requested_by must equal "
                    + "X-Delegated-User (otherwise 403). Disabled (503) unless app.publication.freeze-enabled.")
    public ResponseEntity<FreezePublicationResponse> freeze(@RequestBody FreezePublicationRequest request,
            @RequestParam("organization_id") UUID organizationId,
            @RequestHeader(value = DELEGATED_USER, required = false) String delegatedUser) {
        if (!actsFor(request.requestedBy(), delegatedUser)) {
            throw new AccessDeniedException("requested_by does not match the delegated identity");
        }
        Answer answer = freezes.freeze(request.challengeId(), request.operationId(), request.draftRevision(),
                request.requestedBy(), organizationId);
        logRefusal(request.challengeId(), answer);
        return ResponseEntity.status(statusOf(answer)).body(FreezePublicationResponse.of(answer));
    }

    /**
     * Records why a freeze was refused. The diagnostics only travel in the response body, so without this line
     * the reason a draft could not be published is not recoverable from the logs. Only stable codes and component
     * ids are written, never file content.
     * @param challengeId the challenge whose freeze was requested
     * @param answer the outcome of the freeze
     */
    private static void logRefusal(String challengeId, Answer answer) {
        if (answer.diagnostics().isEmpty()) {
            return;
        }
        String reasons = answer.diagnostics().stream()
                .map(item -> item.componentId() == null ? item.code() : item.code() + "@" + item.componentId())
                .collect(java.util.stream.Collectors.joining(","));
        LOGGER.warn("PUBLICATION_FREEZE_REFUSED challengeId={} outcome={} diagnostics={}", challengeId,
                answer.outcome(), reasons);
    }

    private static boolean actsFor(String requestedBy, String delegatedUser) {
        return requestedBy != null && delegatedUser != null && !delegatedUser.isBlank()
                && requestedBy.trim().equalsIgnoreCase(delegatedUser.trim());
    }

    private static HttpStatus statusOf(Answer answer) {
        return switch (answer.outcome()) {
            case FROZEN -> HttpStatus.CREATED;
            case REPLAYED -> HttpStatus.OK;
            case CONFLICT -> HttpStatus.CONFLICT;
            case REJECTED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case DISABLED -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }
}
