package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.ChallengeContentStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.TemplateFilesRead;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationService;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeContentExistsResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeContentStatusResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSavePendingResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateValidationResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFileResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceSyncResponse;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.List;
import java.util.Map;

/**
 * Template authoring controller for the professor flow: reading, committing and
 * checking the exercise template of a challenge. The authoring endpoints are
 * restricted to the professor role and to the creator of the challenge, which
 * the service resolves; the readiness read also accepts the challenge
 * microservice, which publishes the challenge.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public class TemplateAuthoringController {

    /** Piece reported as missing when the validation is enforced and found an error. */
    private static final String VALIDATION_FAILED_PIECE = "TEMPLATE_VALIDATION_FAILED";

    /**
     * Authority granted to a caller that is another microservice.
     */
    private static final String MS_AUTHORITY = "ROLE_MS";

    /**
     * Header that tells where the template files were read from.
     */
    private static final String TEMPLATE_SOURCE_HEADER = "X-Template-Source";

    /**
     * Header that carries the base commit of the snapshot the template files were served from.
     */
    private static final String SNAPSHOT_ID_HEADER = "X-Template-Snapshot-Id";

    /** Header that carries the observed main commit of a READY template. */
    private static final String MAIN_SHA_HEADER = "X-Template-Main-Sha";

    /** Header that carries the observed tests commit, absent when the branch does not exist. */
    private static final String TESTS_SHA_HEADER = "X-Template-Tests-Sha";

    /** Header that carries the latest finalized template version. */
    private static final String VERSION_ID_HEADER = "X-Template-Version-Id";

    /** Full ref name of main. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full ref name of the private tests branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** Static validation of the template; absent when the module is not wired. */
    private TemplateValidationService validation;

    /** Reads whether a challenge owns an active grading plan; absent when the module is not wired. */
    private ar.edu.utn.frc.tup.p4.services.GradingPlanActivation plans;

    /**
     * Workspace use cases.
     */
    private final WorkspaceService service;

    /**
     * Provisioning state of the challenge, which decides where the professor's
     * template files come from while the repository does not exist yet.
     */
    private final ChallengeProvisioningService provisioning;

    /**
     * Reads the template files of a challenge, without the editor projection.
     * @param id the challenge id
     * @param ref the optional branch or commit to read from
     * @param callerId the id of the calling professor, from the gateway header
     * @param authentication the authenticated caller authorities
     * @return the template files; while the challenge repository is still being
     *         created, the files of {@code main} come from the template snapshot
     *         and two headers say so, and any other read is refused with
     *         {@code challenge-provisioning}
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN", "STUDENT"})
    @GetMapping("/{id}/template/files")
    public ResponseEntity<List<WorkspaceFileResponse>> files(@PathVariable String id,
            @RequestParam(required = false) String ref,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId, Authentication authentication) {
        boolean studentOnly = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_STUDENT".equals(authority.getAuthority()))
                && authentication.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_PROFESSOR".equals(authority.getAuthority()));
        if (studentOnly) {
            return ResponseEntity.ok(WorkspaceFileMapper.toResponse(
                    service.getStudentTemplateFiles(id, callerId, null)));
        }
        TemplateFilesRead read = provisioning.professorTemplateFiles(id, callerId, ref);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (read.fromSnapshot()) {
            response.header(TEMPLATE_SOURCE_HEADER, "SNAPSHOT").header(SNAPSHOT_ID_HEADER, read.snapshotId());
        } else {
            addIfPresent(response, MAIN_SHA_HEADER, read.refSha(MAIN_REF));
            addIfPresent(response, TESTS_SHA_HEADER, read.refSha(TESTS_REF));
            addIfPresent(response, VERSION_ID_HEADER,
                    read.versionId() == null ? null : read.versionId().toString());
        }
        return response.body(WorkspaceFileMapper.toResponse(read.files()));
    }

    /**
     * Commits the professor code on the template and removes the deleted paths.
     * @param id the challenge id
     * @param request the files, paths, observed refs and mandatory commit message
     * @param callerId the id of the calling professor, from the gateway header
     * @return the commit sha, the branch and the commit instant
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.write", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PostMapping("/{id}/template/sync")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202",
            description = "Fresh save validation started; poll validation_id, then resume with operation_id",
            content = @Content(schema = @Schema(implementation = TemplateSavePendingResponse.class)))
    public WorkspaceSyncResponse sync(@PathVariable String id,
            @Valid @RequestBody TemplateSyncRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        Map<String, String> expectedRefs = new LinkedHashMap<>();
        if (request.expectedRefs() != null) {
            request.expectedRefs().forEach(ref -> expectedRefs.put(ref.ref(), ref.sha()));
        }
        CommitResult result = service.syncTemplate(id, callerId, WorkspaceFileMapper.toDomain(request.files()),
                request.deletedPaths(), request.commitMessage(), request.operationId(), expectedRefs);
        return new WorkspaceSyncResponse(result.commitSha(), result.branch(), result.committedAt());
    }

    private static void addIfPresent(ResponseEntity.BodyBuilder response, String header, String value) {
        if (value != null) {
            response.header(header, value);
        }
    }

    /**
     * Wires the grading plan reader that tells the Motor whether a challenge owns an active plan.
     * @param activation the grading plan activation service
     */
    @Autowired(required = false)
    public void setPlans(ar.edu.utn.frc.tup.p4.services.GradingPlanActivation activation) {
        this.plans = activation;
    }

    /**
     * Wires the static validation of the template. It is optional so the controller works without the module.
     * @param checks the validation service
     */
    @Autowired(required = false)
    public void setValidation(TemplateValidationService checks) {
        this.validation = checks;
    }

    /**
     * Reports the readiness of the authoring content of a challenge. The
     * professor reads it to see what is left to configure and the challenge
     * microservice reads it before publishing one.
     * @param id the challenge id
     * @param authentication the caller, a professor or the publishing service
     * @return whether the content is complete and which pieces are missing
     */
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"},
            serviceScopes = {"practical-challenge.ping.read"})
    @GetMapping("/{id}/content/status")
    public ChallengeContentStatusResponse contentStatus(@PathVariable String id,
            @Parameter(hidden = true) Authentication authentication) {
        boolean serviceCaller = authentication.getAuthorities().stream()
                .anyMatch(authority -> MS_AUTHORITY.equals(authority.getAuthority()));
        ChallengeContentStatus status = service.contentStatus(id, authentication.getName(), serviceCaller);
        TemplateValidationService checks = validation;
        return checks == null ? new ChallengeContentStatusResponse(status.complete(), status.missing())
                : checks.summary(id).map(summary -> withValidation(status, summary))
                .orElseGet(() -> new ChallengeContentStatusResponse(status.complete(), status.missing()));
    }

    // Con la validación activa (on) un error de validación vuelve incompleto el contenido, como una pieza faltante.
    private static ChallengeContentStatusResponse withValidation(ChallengeContentStatus status,
            TemplateValidationService.Summary summary) {
        List<String> missing = new java.util.ArrayList<>(status.missing());
        if (summary.blocking()) {
            missing.add(VALIDATION_FAILED_PIECE);
        }
        return new ChallengeContentStatusResponse(status.complete() && !summary.blocking(), missing,
                summary.status(), summary.errors());
    }

    /**
     * Reads the static validation report of the current version of the template. The report is private to the
     * professor who owns the challenge.
     * @param id the challenge id
     * @param authentication the calling professor
     * @return the report, or a problem when the template was never validated
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @GetMapping("/{id}/template/validation")
    public ResponseEntity<?> templateValidation(@PathVariable String id,
            @Parameter(hidden = true) Authentication authentication) {
        TemplateValidationService checks = validation;
        PracticalChallengeEntity challenge = service.requireOwnedChallenge(id, authentication.getName());
        return checks == null ? notValidated(id) : checks.currentOrLatest(challenge)
                .<ResponseEntity<?>>map(report -> report(report, challenge)).orElseGet(() -> notValidated(id));
    }

    /**
     * Validates the current version of the template now, or recalls the stored report of the same commits. It is
     * idempotent and runs whatever the deployment mode: the professor asked for it.
     * @param id the challenge id
     * @param authentication the calling professor
     * @return the report
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PostMapping("/{id}/template/validation")
    public ResponseEntity<?> validateTemplate(@PathVariable String id,
            @Parameter(hidden = true) Authentication authentication) {
        TemplateValidationService checks = validation;
        PracticalChallengeEntity challenge = service.requireOwnedChallenge(id, authentication.getName());
        if (checks == null) {
            return notValidated(id);
        }
        if (challenge.getVersionCommitSha() == null) {
            throw new ChallengeTemplateNotReadyException("The template has no committed version to validate yet");
        }
        return report(checks.revalidate(challenge), challenge);
    }

    private static ResponseEntity<?> report(TemplateValidationReport report, PracticalChallengeEntity challenge) {
        boolean newer = !Objects.equals(report.mainSha(), challenge.getVersionCommitSha())
                || !Objects.equals(report.testsSha(), challenge.getTestsVersionCommitSha());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(TemplateValidationResponse.of(report, newer));
    }

    private static ResponseEntity<?> notValidated(String id) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_VALIDATED,
                "The template of challenge " + id + " has not been validated yet");
    }

    /**
     * Backup existence check for Motor: whether a challenge's content
     * exists, with no missing-pieces detail, unlike {@link #contentStatus}.
     * For when the {@code PracticalContentPersisted} event is lost.
     * @param id the challenge id
     * @return the challenge id and whether its content exists
     */
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.ping.read')")
    @RequirePermission(value = "practical-challenge.challenge-authoring.read",
            serviceScopes = {"practical-challenge.ping.read"})
    @GetMapping("/{id}/content-exists")
    public ChallengeContentExistsResponse contentExists(@PathVariable String id) {
        // Null when the plan reader is not wired: the Motor treats an absent answer as unknown.
        Boolean planActive = plans == null ? null : plans.activePlan(id).isPresent();
        return new ChallengeContentExistsResponse(id, service.contentExists(id), planActive);
    }
}
