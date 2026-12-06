package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.workspace.application.StatementLayout;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeNotFailedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeProvisioningStatusResponse;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Reads and drives the provisioning state of a challenge for the professor: the
 * status the editor polls, the retry of a failed provisioning, the template
 * files served from the snapshot while the repository does not exist yet, and
 * the rule that decides whether a statement can be edited without the
 * repository.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeProvisioningService {

    /** Branch the editor reads, the only one a snapshot can stand in for. */
    private static final String MAIN_BRANCH = WorkspaceService.MAIN_BRANCH;

    /** Challenge repository, source of the state. */
    private final PracticalChallengeJpaRepository repository;

    /** Authoring reads of the repository, used once the challenge is READY. */
    private final WorkspaceService workspaceService;

    /** Source of the snapshot that stands in for the repository. */
    private final TemplateSnapshotService snapshots;

    /** Authoritative branch map and version metadata of a READY template. */
    private final TemplateRefReader refReader;

    /** Ledger of finalized template versions. */
    private final TemplateWriteCoordinator versionLedger;

    /** Refuses the operations that need the repository. */
    private final ChallengeProvisioningGuard guard;

    /** Limits the retries a professor may request. */
    private final ProvisioningRetryLimiter retryLimiter;

    /** Hands a requeued challenge to the executor. */
    private final ChallengeProvisioningDispatcher dispatcher;

    /** Module properties, source of the editor root. */
    private final WorkspaceGitProperties gitProperties;

    /** Time source of the transitions. */
    private final Clock clock;

    /** The single access rule of a practical challenge: view and edit by cohort or creator. */
    private final ChallengeAccessPolicy accessPolicy;

    /** Organization ownership for challenge state and template reads. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks while preserving direct unit-test construction.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Reads the provisioning status of a challenge.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @param serviceCaller whether the caller is another microservice, which may read any challenge
     * @return the status
     * @throws PracticalChallengeNotFoundException when the challenge does not exist or the caller may not see it
     */
    public ChallengeProvisioningStatusResponse status(String challengeId, String callerId, boolean serviceCaller) {
        return toStatus(loadVisible(challengeId, callerId, serviceCaller));
    }

    /**
     * Queues a FAILED provisioning again, with a fresh attempt budget. The
     * repository a failed run left behind is reused by the new run. The manual
     * retry is rate limited per challenge: only the retry whose conditional
     * requeue wins keeps the budget, so a concurrent loser gives it back and
     * consumes nothing.
     * @param challengeId the challenge id
     * @param callerId the id of the calling professor
     * @return the status right after queueing it
     * @throws ChallengeNotFailedException when the challenge is not FAILED
     */
    public ChallengeProvisioningStatusResponse retry(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadEditable(challengeId, callerId);
        if (challenge.getProvisioningStatus() != ProvisioningStatus.FAILED) {
            throw new ChallengeNotFailedException(challengeId);
        }
        Instant retryToken = retryLimiter.acquire(challengeId);
        Instant now = clock.instant();
        if (repository.requeueFailed(challengeId, ProvisioningStatus.FAILED, ProvisioningStatus.PROVISIONING, now) == 0) {
            retryLimiter.release(challengeId, retryToken);
            throw new ChallengeNotFailedException(challengeId);
        }
        dispatcher.submitAfterCommit(challengeId);
        // The state right after the requeue is known from the update itself; reading the row again
        // would race the background job this call just started.
        return new ChallengeProvisioningStatusResponse(challengeId, ProvisioningStatus.PROVISIONING, false, null,
                null, now);
    }

    /**
     * Reads the template files of a challenge for its professor. Once the
     * repository exists this is exactly the authoring read. While it is being
     * created, the files of {@code main} come from the template snapshot (the
     * generated repository starts as a copy of the same base template); any
     * other read has to wait for the repository.
     * @param challengeId the challenge id
     * @param callerId the id of the calling professor
     * @param ref the optional branch or commit to read from
     * @return the files and, when a snapshot served them, its id
     */
    public TemplateFilesRead professorTemplateFiles(String challengeId, String callerId, String ref) {
        PracticalChallengeEntity challenge = repository.findByIdWithCatalog(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        requireOrganization(challenge);
        accessPolicy.requireView(challenge, callerId);
        if (challenge.isReady()) {
            TemplateRefMap refs = refReader.readBranchRefs(challengeId);
            List<ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile> files =
                    workspaceService.getTemplateFilesAtObservedRefs(challengeId, callerId, ref, refs);
            java.util.UUID versionId = versionLedger.latestAccepted(challengeId)
                    .map(TemplateVersion::id).orElse(null);
            return new TemplateFilesRead(files, null, refs, versionId);
        }
        boolean mainBranch = ref == null || ref.isBlank() || MAIN_BRANCH.equals(ref.trim());
        if (challenge.getProvisioningStatus() != ProvisioningStatus.PROVISIONING || !mainBranch) {
            throw guard.refusal(challenge);
        }
        TemplateSnapshot snapshot = snapshotOf(challenge);
        return new TemplateFilesRead(snapshot.files(), snapshot.snapshotId());
    }

    /**
     * Requires that the statement of a challenge without a repository can be
     * edited in the database alone: it can when the template keeps the statement
     * only in the challenge row. When the template keeps it as a file of the
     * repository (the legacy layout), or that cannot be told because the
     * snapshot is unavailable, the edit has to wait for the repository.
     * @param challenge a challenge that is not READY
     * @throws ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException
     *         when the edit needs the repository
     */
    public void requireDatabaseOnlyStatementEdit(PracticalChallengeEntity challenge) {
        if (StatementLayout.livesInRepository(gitProperties.getEditorRoot(), snapshotOf(challenge).files())) {
            throw guard.refusal(challenge);
        }
    }

    /**
     * Loads the snapshot that stands in for the repository. A snapshot that
     * cannot be read, or a type with no repository template, is refused as a
     * provisioning refusal: the detail of the provider failure is intentionally
     * replaced by the state of the challenge, which is what the caller acts on.
     * @param challenge the challenge that is not READY
     * @return the snapshot of its base template
     */
    @SuppressWarnings("PMD.PreserveStackTrace")
    private TemplateSnapshot snapshotOf(PracticalChallengeEntity challenge) {
        ChallengeType type = PracticalChallengeCatalog.typeOfId(
                challenge.getChallengeType() == null ? null : challenge.getChallengeType().getId())
                .orElse(null);
        if (type == null) {
            throw guard.refusal(challenge);
        }
        try {
            ProgrammingLanguage language = AttemptStackLanguage.ofChallenge(challenge);
            ChallengeTypeEntity challengeType = challenge.getChallengeType();
            if (challengeType.getFrontendKind() != null
                    && challengeType.getFrontendKind() != FrontendKind.NONE) {
                return snapshots.snapshotForChallengeType(type, challengeType, language,
                        challenge.getOrganizationId());
            }
            return snapshots.snapshotForType(type, language, challenge.getOrganizationId());
        } catch (TemplateSnapshotNotFoundException noSnapshot) {
            throw guard.refusal(challenge);
        }
    }

    private PracticalChallengeEntity loadChallenge(String challengeId) {
        PracticalChallengeEntity challenge = repository.findById(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        requireOrganization(challenge);
        return challenge;
    }

    /**
     * Loads a challenge the caller may see; a service caller may read any challenge.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @param serviceCaller whether the caller is another microservice
     * @return the challenge
     */
    private PracticalChallengeEntity loadVisible(String challengeId, String callerId, boolean serviceCaller) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        if (!serviceCaller) {
            accessPolicy.requireView(challenge, callerId);
        }
        return challenge;
    }

    /**
     * Loads a challenge the caller may edit.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @return the challenge
     */
    private PracticalChallengeEntity loadEditable(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        accessPolicy.requireEdit(challenge, callerId);
        return challenge;
    }

    private RuntimeException missingChallenge(String challengeId) {
        return organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? new ResourceNotFoundException() : new PracticalChallengeNotFoundException(challengeId);
    }

    private void requireOrganization(PracticalChallengeEntity challenge) {
        if (organizationAccess != null) {
            organizationAccess.requireChallenge(challenge);
        }
    }

    /**
     * Describes the provisioning state of a challenge. A row without an explicit
     * status is READY; the baseline is only reported once the challenge is READY.
     * @param challenge the challenge
     * @return the status payload
     */
    public static ChallengeProvisioningStatusResponse toStatus(PracticalChallengeEntity challenge) {
        ProvisioningStatus status = challenge.getProvisioningStatus() == null
                ? ProvisioningStatus.READY : challenge.getProvisioningStatus();
        boolean failed = status == ProvisioningStatus.FAILED;
        String errorCode = failed ? challenge.getProvisioningErrorCode() : null;
        return new ChallengeProvisioningStatusResponse(
                challenge.getId(),
                status,
                failed && ProvisioningFailure.isRetryable(errorCode),
                errorCode,
                status == ProvisioningStatus.READY ? challenge.getProvisioningBaselineMatches() : null,
                challenge.getProvisioningUpdatedAt() == null
                        ? challenge.getCreationDatetime() : challenge.getProvisioningUpdatedAt());
    }
}
