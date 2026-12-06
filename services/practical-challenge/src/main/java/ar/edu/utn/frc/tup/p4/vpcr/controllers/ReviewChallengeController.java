package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewAnchorPreviewRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewAnchorPreviewResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStatusResponse;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeService;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengePreviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

/** HTTP authoring endpoints for VPCR content. */
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/challenges/{challenge_id}/review-content")
public class ReviewChallengeController {
    /** Legacy role string for permission annotations. */
    private static final String PROFESSOR = "PROFESSOR";
    /** Permission to read the VPCR authoring aggregate. */
    private static final String AUTHORING_READ = "practical-challenge.challenge-authoring.read";
    /** Path-variable name shared by authoring mappings. */
    private static final String CHALLENGE_ID = "challenge_id";

    /** Application service for authoring and preview. */
    private final ReviewChallengeService service;
    /** Application service for non-persistent previews. */
    private final ReviewChallengePreviewService previewService;

    /** Saves or replaces the current VPCR draft using the authoring contract.
     * @param challengeId practical challenge identifier
     * @param request draft payload
     * @param authentication authenticated author
     * @return persisted draft
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.write", legacyRoles = {PROFESSOR, "GESTOR", "ADMIN"})
    @PutMapping
    public ResponseEntity<ReviewChallengeAuthoringResponse> saveDraft(
            @PathVariable(CHALLENGE_ID) String challengeId,
            @RequestBody ReviewChallengeRequest request, Authentication authentication) {
        return ResponseEntity.ok(service.saveDraft(challengeId, authentication.getName(), request));
    }

    /** Reads the current VPCR authoring aggregate.
     * @param challengeId practical challenge identifier
     * @param version requested content version
     * @param authentication authenticated author
     * @return current content or not found
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR, "GESTOR", "ADMIN"})
    @GetMapping
    public ResponseEntity<ReviewChallengeAuthoringResponse> get(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestParam(value = "version", required = false) Integer version,
            Authentication authentication) {
        return service.findAuthoringByChallengeId(challengeId, authentication.getName(), version)
                .map(ResponseEntity::ok)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge not found"));
    }

    /** Reports whether the VPCR authoring content of a challenge is READY.
     * @param challengeId practical challenge identifier
     * @param authentication authenticated teacher
     * @return content readiness and the READY version number
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR, "GESTOR", "ADMIN"})
    @GetMapping("/status")
    public ResponseEntity<ReviewContentStatusResponse> status(
            @PathVariable(CHALLENGE_ID) String challengeId, Authentication authentication) {
        return ResponseEntity.ok(service.contentStatus(challengeId, authentication.getName()));
    }

    /** Generates a non-persistent structured diff preview.
     * @param challengeId practical challenge identifier
     * @param request preview payload
     * @param authentication authenticated author
     * @return structured preview
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR, "GESTOR", "ADMIN"})
    @PostMapping("/preview")
    public ResponseEntity<ReviewChallengePreviewResponse> preview(
            @PathVariable(CHALLENGE_ID) String challengeId,
            @RequestBody ReviewChallengeRequest request, Authentication authentication) {
        return ResponseEntity.ok(previewService.previewAuthoring(
                challengeId, authentication.getName(), request));
    }

    /** Previews the identity of an anchor on the served diff without persisting.
     * @param challengeId practical challenge identifier
     * @param request anchor preview request with content and anchor range
     * @param authentication authenticated author
     * @return diff hash, fingerprint, validity and problems
     */
    @RequirePerson
    @RequirePermission(value = AUTHORING_READ, legacyRoles = {PROFESSOR, "GESTOR", "ADMIN"})
    @PostMapping("/anchors/preview")
    public ResponseEntity<ReviewAnchorPreviewResponse> anchorPreview(
            @PathVariable(CHALLENGE_ID) String challengeId,
            @Valid @RequestBody ReviewAnchorPreviewRequest request, Authentication authentication) {
        ReviewAnchorPreviewRequest.AnchorInput anchor = request.getAnchor();
        ReviewAnchorPreviewResponse response = previewService.anchorPreview(
                challengeId, authentication.getName(), request.getContent(), anchor.getFilePath(), anchor.getSide(),
                anchor.getStartLine(), anchor.getEndLine());
        return ResponseEntity.ok(response);
    }

    /** Marks the current VPCR draft as ready.
     * @param challengeId practical challenge identifier
     * @param acceptLanguage language of the client, used for the default author
     * @param authentication authenticated author
     * @return ready content
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.write", legacyRoles = {PROFESSOR, "GESTOR", "ADMIN"})
    @PostMapping("/ready")
    public ResponseEntity<ReviewChallengeAuthoringResponse> ready(
            @PathVariable(CHALLENGE_ID) String challengeId,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage,
            Authentication authentication) {
        return ResponseEntity.ok(service.markReady(challengeId, authentication.getName(),
                FeedbackLanguageResolver.resolveForRead(acceptLanguage)));
    }
}
