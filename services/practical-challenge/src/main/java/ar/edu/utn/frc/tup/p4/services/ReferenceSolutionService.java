package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRevisionResponse;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ReferenceSolutionException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Private teacher confirmations, independent of student Git and tutor evidence. */
@Service
@RequiredArgsConstructor
public class ReferenceSolutionService {
    /** Bounded authoring size in UTF-8 bytes; not an agreed provider request limit. */
    public static final int MAX_CONTENT_BYTES = 65536;
    /** Challenge ownership and authoring snapshots. */
    private final PracticalChallengeJpaRepository challenges;
    /** Append-only reference revisions. */
    private final ReferenceSolutionJpaRepository revisions;
    /** Who may see and who may edit the challenge. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Organization ownership for private challenge references. */
    private OrganizationAccess organizationAccess;

    /**
     * Refuses a confirmation whose challenge has no template repository yet,
     * because there is no version commit to pin. The default instance refuses
     * with the default {@code Retry-After} hint until Spring wires the
     * configured one.
     */
    private ChallengeProvisioningGuard provisioningGuard = ChallengeProvisioningGuard.withDefaultHint();

    /**
     * Wires the guard configured by Spring.
     * @param guard the guard of the challenge provisioning state
     */
    @Autowired(required = false)
    public void setProvisioningGuard(ChallengeProvisioningGuard guard) {
        this.provisioningGuard = guard;
    }

    /**
     * Wires organization checks for private challenge references.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Reads private authoring state after checking that the caller may see the
     * challenge.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher
     * @return current authoring state
     */
    @Transactional(readOnly = true)
    public ReferenceSolutionResponse get(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = visibleChallenge(challengeId, callerId);
        return response(challenge, revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(challengeId).orElse(null));
    }

    /**
     * Confirms a new snapshot without overwriting a previous revision.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher
     * @param request confirmed content and reviewed versions
     * @return newly confirmed private revision
     */
    @Transactional
    public ReferenceSolutionResponse confirm(String challengeId, String callerId, ReferenceSolutionRequest request) {
        PracticalChallengeEntity challenge = editableChallenge(challengeId, callerId);
        provisioningGuard.requireReady(challenge);
        validateContent(request);
        ReferenceSolutionEntity previous = revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(challengeId)
                .orElse(null);
        if (!Objects.equals(request.baseRevisionId(), previous == null ? null : previous.getId())
                || !Objects.equals(request.templateCommitSha(), challenge.getVersionCommitSha())
                || !Objects.equals(request.statementHash(), hash(challenge.getStatement()))) {
            throw new ReferenceSolutionException(HttpStatus.CONFLICT,
                    "The reference or challenge changed; reload and review before confirming");
        }
        ReferenceSolutionEntity revision = ReferenceSolutionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId)
                .revisionNumber(previous == null ? 1 : Math.incrementExact(previous.getRevisionNumber()))
                .content(request.content()).contentHash(hash(request.content()))
                .templateCommitSha(challenge.getVersionCommitSha()).statementHash(hash(challenge.getStatement()))
                .createdBy(callerId).createdAt(Instant.now()).build();
        return response(challenge, revisions.saveAndFlush(revision));
    }

    /**
     * Loads the challenge of a read. Reading the private reference is viewing it.
     * @param challengeId the challenge id
     * @param callerId the caller id
     * @return the challenge
     * @throws ReferenceSolutionException when the challenge does not exist; one the
     *     caller may not see answers the normal not-found
     */
    private PracticalChallengeEntity visibleChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> missingChallenge());
        challengeAccess.requireView(challenge, callerId);
        return challenge;
    }

    /**
     * Loads a challenge for editing; view-only callers are rejected.
     * @param challengeId the challenge id
     * @param callerId the caller id
     * @return the locked challenge
     */
    private PracticalChallengeEntity editableChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> missingChallenge());
        challengeAccess.requireEdit(challenge, callerId);
        return challenge;
    }

    private RuntimeException missingChallenge() {
        var missing = new ReferenceSolutionException(HttpStatus.NOT_FOUND, "The challenge was not found");
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }

    private void validateContent(ReferenceSolutionRequest request) {
        if (request == null || request.content() == null || request.content().isBlank()
                || request.content().length() > MAX_CONTENT_BYTES
                || request.content().indexOf('\0') >= 0
                || !StandardCharsets.UTF_8.newEncoder().canEncode(request.content())
                || request.content().getBytes(StandardCharsets.UTF_8).length > MAX_CONTENT_BYTES) {
            throw new ReferenceSolutionException(HttpStatus.BAD_REQUEST,
                    "Reference content must be nonblank UTF-8 text of at most 65536 bytes");
        }
    }

    private ReferenceSolutionResponse response(PracticalChallengeEntity challenge, ReferenceSolutionEntity revision) {
        String statementHash = hash(challenge.getStatement());
        String state = revision == null ? "UNCONFIGURED" : "READY";
        if (revision != null && (!Objects.equals(revision.getTemplateCommitSha(), challenge.getVersionCommitSha())
                || !Objects.equals(revision.getStatementHash(), statementHash))) {
            state = "REQUIRES_REVIEW";
        }
        ReferenceSolutionRevisionResponse projection = revision == null ? null : new ReferenceSolutionRevisionResponse(
                revision.getId(), revision.getRevisionNumber(), revision.getContent(), revision.getContentHash(),
                revision.getTemplateCommitSha(), revision.getStatementHash(), revision.getCreatedBy(), revision.getCreatedAt());
        return new ReferenceSolutionResponse(state, challenge.getVersionCommitSha(), statementHash, projection);
    }

    private String hash(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }
}
