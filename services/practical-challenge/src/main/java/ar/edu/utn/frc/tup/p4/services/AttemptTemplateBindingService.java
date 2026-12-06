package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Persists attempts and their verified private binding in one short transaction. */
@Service
@RequiredArgsConstructor
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptTemplateBindingService {
    /** Rechecks the exact baseline after the asynchronous provisioning work. */
    private final BugFixBaselineService bugFixBaselines;

    /** Challenge snapshot and authoring lock. */
    private final PracticalChallengeJpaRepository challenges;
    /** Immutable teacher confirmations. */
    private final ReferenceSolutionJpaRepository references;
    /** Attempt lifecycle rows. */
    private final AttemptJpaRepository attempts;
    /** Fixed template and reference facts. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /** Pins the rubric inside the same transaction as the attempt and template binding. */
    private final EvaluationRubricService rubrics;

    /** Rechecks the refactoring baseline after the asynchronous provisioning work. */
    private RefactoringBaselineService refactoringBaselines;

    /** Frozen publications; absent in a context that never publishes. */
    private PublicationStore publications;

    /** Certifies the template on demand; absent in a context without the authoring service. */
    private ObjectProvider<WorkspaceService> templateCertifier;

    /**
     * Wires the refactoring baseline gate.
     * @param baselines the refactoring baseline service
     */
    @Autowired(required = false)
    public void setRefactoringBaselines(RefactoringBaselineService baselines) {
        this.refactoringBaselines = baselines;
    }

    /**
     * Wires the publication store that pins a published challenge to its frozen main.
     * @param store the append-only publication store
     */
    @Autowired(required = false)
    public void setPublications(PublicationStore store) {
        this.publications = store;
    }

    /**
     * Wires the authoring service that certifies a template on demand. It is looked up lazily because the
     * certification normally runs right after the save, on another thread.
     * @param service provider of the authoring service
     */
    @Autowired(required = false)
    public void setTemplateCertifier(ObjectProvider<WorkspaceService> service) {
        this.templateCertifier = service;
    }

    /**
     * Certifies the current template version now when the post-save certification has not finished yet, so an
     * attempt that starts right after a save waits for the readback instead of being refused. When the readback
     * fails the challenge stays uncertified and the usual {@link ChallengeTemplateNotReadyException} follows.
     * @param challenge the challenge about to be attempted; its in-memory certificate is refreshed on success
     */
    public void ensureCertified(PracticalChallengeEntity challenge) {
        String version = challenge.getVersionCommitSha();
        if (!isPresent(version) || Objects.equals(version, challenge.getSanitizedTemplateCommitSha())
                || templateCertifier == null) {
            return;
        }
        WorkspaceService service = templateCertifier.getIfAvailable();
        if (service != null && service.certifyCurrentVersionOnDemand(challenge.getId())) {
            challenge.certifySanitizedTemplateCommitSha(version);
        }
    }

    /**
     * Tells which commits a new attempt is built from. A published challenge builds it from the revision the Motor
     * named (the newest one for an attempt opened before revisions), so a professor editing the challenge never
     * reaches a student and never blocks one. A challenge that was never published, and a deployment without the
     * store, use the current certified template.
     * @param challenge the challenge being attempted
     * @param requestedPublicationId the revision the Motor opened the attempt on, may be null
     * @return the source of the attempt
     * @throws ChallengeTemplateNotReadyException when the named revision does not exist for the challenge
     */
    @Transactional(readOnly = true)
    public AttemptTemplateSource sourceFor(PracticalChallengeEntity challenge, UUID requestedPublicationId) {
        if (publications == null) {
            return AttemptTemplateSource.CURRENT;
        }
        Optional<StoredPublication> revision = requestedPublicationId == null
                ? publications.findLatest(challenge.getId())
                : publications.findByPublicationId(challenge.getId(), requestedPublicationId);
        if (revision.isEmpty()) {
            if (requestedPublicationId != null) {
                throw new ChallengeTemplateNotReadyException(
                        "The publication the attempt was opened on does not exist for the challenge");
            }
            return AttemptTemplateSource.CURRENT;
        }
        return new AttemptTemplateSource(revision.get().snapshot());
    }

    /**
     * The commits a new attempt is built from: a publication revision, or the current certified template of a
     * challenge that was never published.
     * @param publication the revision, null for the current template
     */
    public record AttemptTemplateSource(PublicationSnapshot publication) {

        /** The current certified template of a challenge that was never published. */
        public static final AttemptTemplateSource CURRENT = new AttemptTemplateSource(null);

        /** Git's zero sha, the value of an absent tests branch in a publication. */
        private static final String ZERO_SHA = "0".repeat(40);

        /**
         * Tells whether the attempt is built from a revision whose commits are no longer the current ones.
         * @param challenge the challenge as stored now
         * @return true while a published challenge is being edited, or for an attempt on an older revision
         */
        public boolean fromRevision(PracticalChallengeEntity challenge) {
            return publication != null && !(Objects.equals(publication.mainSha(), challenge.getVersionCommitSha())
                    && Objects.equals(testsSha(), challenge.getTestsVersionCommitSha()));
        }

        /**
         * The main commit of the revision.
         * @return the commit, or null for the current template
         */
        public String mainSha() {
            return publication == null ? null : publication.mainSha();
        }

        /**
         * The tests commit of the revision.
         * @return the commit, or null for the current template or a revision with no tests branch
         */
        public String testsSha() {
            return publication == null || ZERO_SHA.equals(publication.testsSha()) ? null : publication.testsSha();
        }
    }

    /**
     * Requires the challenge to carry a sanitized certificate equal to its
     * current version, so an attempt can only be provisioned from the certified
     * immutable commit.
     * @param challenge the challenge being attempted
     * @throws ChallengeTemplateNotReadyException when the certificate is missing, blank or stale
     */
    public static void requireCertifiedSanitizedTemplate(PracticalChallengeEntity challenge) {
        String version = challenge.getVersionCommitSha();
        String sanitized = challenge.getSanitizedTemplateCommitSha();
        if (!isPresent(sanitized) || !Objects.equals(version, sanitized)) {
            throw new ChallengeTemplateNotReadyException(
                    "The challenge template version is not certified as sanitized");
        }
    }

    /**
     * Captures server facts before any external provisioning, for an attempt that names no publication revision:
     * the newest revision of a published challenge, or the current template.
     * @param challenge observed challenge
     * @param template server-resolved template
     * @return captured facts without solution content
     */
    @Transactional(readOnly = true)
    public PreparedTemplateBinding prepare(PracticalChallengeEntity challenge, ResolvedBaseTemplate template) {
        return prepare(challenge, template, sourceFor(challenge, null));
    }

    /**
     * Captures server facts before any external provisioning, from the commits the attempt is built from.
     * @param challenge observed challenge
     * @param template server-resolved template
     * @param source the publication revision the attempt is built from, or the current template
     * @return captured facts without solution content
     */
    @Transactional(readOnly = true)
    public PreparedTemplateBinding prepare(PracticalChallengeEntity challenge, ResolvedBaseTemplate template,
            AttemptTemplateSource source) {
        rubrics.requireServedLanguage(challenge);
        boolean fromRevision = source.fromRevision(challenge);
        if (!fromRevision) {
            requireCertifiedSanitizedTemplate(challenge);
        }
        // A frozen main was certified when it was frozen (the publication gate refuses an uncertified one).
        String certifiedMain = fromRevision ? source.mainSha() : challenge.getSanitizedTemplateCommitSha();
        if (template.commitSha() == null || template.commitSha().isBlank()) {
            throw new ChallengeTemplateNotReadyException("The template has no immutable version to verify");
        }
        if (!Objects.equals(template.commitSha(), certifiedMain)) {
            throw new ChallengeTemplateNotReadyException(
                    "The resolved template is not the certified sanitized commit of the challenge");
        }
        String statementHash = hash(challenge.getStatement());
        ReferenceSolutionEntity latest = latest(challenge.getId());
        UUID compatible = latest != null && Objects.equals(template.commitSha(), latest.getTemplateCommitSha())
                && Objects.equals(statementHash, latest.getStatementHash()) ? latest.getId() : null;
        PublicationSnapshot publication = source.publication();
        return PreparedTemplateBinding.builder().challengeId(challenge.getId()).courseId(challenge.getCourseId())
                .challengeRepository(challenge.getRepositoryUrl())
                .challengeCommitSha(fromRevision ? source.mainSha() : challenge.getVersionCommitSha())
                .sanitizedTemplateCommitSha(certifiedMain)
                .templateRepository(template.repositoryUrl()).templateCommitSha(template.commitSha())
                .testsCommitSha(fromRevision ? source.testsSha() : challenge.getTestsVersionCommitSha())
                .statementHash(statementHash).latestRevisionId(latest == null ? null : latest.getId())
                .referenceRevisionId(compatible)
                .publicationId(publication == null ? null : publication.publicationId())
                .publicationRevision(publication == null ? null : publication.revision())
                .fromRevision(fromRevision).build();
    }

    /**
     * Rechecks preflight facts and atomically inserts both rows, with no Git calls.
     * @param attempt new attempt
     * @param prepared captured server facts
     * @param verified provider verification result
     * @return persisted attempt
     */
    @Transactional
    public AttemptEntity persist(AttemptEntity attempt, PreparedTemplateBinding prepared,
            VerifiedTemplateSnapshot verified) {
        PracticalChallengeEntity current = lockAndCheck(prepared, attempt.getPracticalChallenge().getId());
        assertVerified(prepared, verified);
        if (attempts.existsById(attempt.getId())) {
            throw new RepositoryConflictException("The attempt already exists");
        }
        rubrics.pinNewAttempt(attempt, current);
        AttemptEntity saved = attempts.saveAndFlush(attempt);
        bindings.saveAndFlush(newBinding(saved.getId(), prepared, verified, Instant.now(), current));
        return saved;
    }

    /**
     * Completes the asynchronous provisioning of an attempt: rechecks the same
     * preflight facts as {@link #persist}, pins the rubric and writes the
     * immutable binding in the transaction that flips the row to READY. The row
     * lock serializes two racing runs and the claim token fences the transition:
     * only the run that still owns the lease can complete the attempt, so a stale
     * run whose lease expired can never mark a live run's row READY (or bind a
     * workspace the live run is still verifying). A missing or blank token is
     * never an owner and is rejected before the comparison, so a future caller
     * cannot accidentally complete an attempt by passing no token.
     * @param attemptId the attempted row queued in PROVISIONING
     * @param prepared captured server facts
     * @param verified provider verification result
     * @param workspace the provisioned student repository
     * @param claimToken the token of the run that holds the lease, required
     * @return the completed attempt
     */
    @Transactional
    public AttemptEntity completeProvisioning(String attemptId, PreparedTemplateBinding prepared,
            VerifiedTemplateSnapshot verified, WorkspaceRepository workspace, String claimToken) {
        if (claimToken == null || claimToken.isBlank()) {
            throw new RepositoryConflictException(
                    "The provisioning claim token is required to complete the attempt");
        }
        PracticalChallengeEntity current = lockAndCheck(prepared, null);
        assertVerified(prepared, verified);
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!Objects.equals(attempt.getPracticalChallenge().getId(), prepared.getChallengeId())) {
            throw new RepositoryConflictException("The attempt does not belong to the prepared challenge");
        }
        if (attempt.getProvisioningStatus() != ProvisioningStatus.PROVISIONING) {
            throw new RepositoryConflictException("The attempt left provisioning before the workspace was bound");
        }
        if (!Objects.equals(attempt.getProvisioningClaimToken(), claimToken)) {
            throw new RepositoryConflictException(
                    "The provisioning lease of the attempt belongs to another run");
        }
        rubrics.pinNewAttempt(attempt, current);
        attempt.completeProvisioning(workspace.httpUrl(), verified.workspaceCommitSha(), workspace.id(),
                Instant.now());
        AttemptEntity saved = attempts.saveAndFlush(attempt);
        bindings.saveAndFlush(newBinding(saved.getId(), prepared, verified, Instant.now(), current));
        return saved;
    }

    /**
     * Reads the fixed version, preserving the old projection for legacy rows.
     * @param attempt persisted attempt
     * @return fixed version, with a legacy fallback
     */
    @Transactional(readOnly = true)
    public String templateVersion(AttemptEntity attempt) {
        return bindings.findById(attempt.getId()).map(AttemptTemplateBindingEntity::getTemplateCommitSha)
                .orElseGet(() -> attempt.getPracticalChallenge().getVersionCommitSha());
    }

    /**
     * Reads the source matching the fixed version, with a legacy fallback.
     * @param attempt persisted attempt
     * @return bound template repository
     */
    @Transactional(readOnly = true)
    public String templateRepository(AttemptEntity attempt) {
        return bindings.findById(attempt.getId()).map(AttemptTemplateBindingEntity::getTemplateRepository)
                .orElseGet(() -> attempt.getPracticalChallenge().getRepositoryUrl());
    }

    /**
     * Reads the immutable bug-fixing baseline selected when this attempt became ready.
     * @param attempt existing attempt
     * @return baseline identifier, or null for legacy/ordinary attempts
     */
    @Transactional(readOnly = true)
    public UUID bugFixBaselineId(AttemptEntity attempt) {
        return bindings.findById(attempt.getId()).map(AttemptTemplateBindingEntity::getBugFixBaselineId).orElse(null);
    }

    /**
     * Reads the immutable refactoring baseline selected when this attempt became ready.
     * @param attempt existing attempt
     * @return baseline identifier, or null for legacy/ordinary attempts
     */
    @Transactional(readOnly = true)
    public UUID refactoringBaselineId(AttemptEntity attempt) {
        return bindings.findById(attempt.getId())
                .map(AttemptTemplateBindingEntity::getRefactoringBaselineId).orElse(null);
    }

    /**
     * Reads the tests commit frozen with the refactoring baseline.
     * @param attempt existing attempt
     * @return tests commit, or null for legacy/ordinary attempts
     */
    @Transactional(readOnly = true)
    public String refactoringTestsCommitSha(AttemptEntity attempt) {
        return bindings.findById(attempt.getId())
                .map(AttemptTemplateBindingEntity::getRefactoringTestsCommitSha).orElse(null);
    }

    /**
     * Reads the starter identity hash frozen with the refactoring baseline.
     * @param attempt existing attempt
     * @return source hash, or null for legacy/ordinary attempts
     */
    @Transactional(readOnly = true)
    public String refactoringSourceHash(AttemptEntity attempt) {
        return bindings.findById(attempt.getId())
                .map(AttemptTemplateBindingEntity::getRefactoringSourceHash).orElse(null);
    }

    /**
     * Reads the type-specific grading rule version fixed when this attempt became ready.
     * @param attempt existing attempt
     * @return the version, or null for legacy attempts and for challenge types without a versioned rule
     */
    @Transactional(readOnly = true)
    public Integer typeRuleVersion(AttemptEntity attempt) {
        return bindings.findById(attempt.getId())
                .map(AttemptTemplateBindingEntity::getTypeRuleVersion).orElse(null);
    }

    private ReferenceSolutionEntity latest(String challengeId) {
        return references.findFirstByChallengeIdOrderByRevisionNumberDesc(challengeId).orElse(null);
    }

    /**
     * Names the facts of the prepared attempt that no longer match the stored challenge.
     * @param prepared captured facts
     * @param attemptChallengeId challenge of the attempt, when the caller has one
     * @param current stored challenge
     * @param latest current reference solution, if any
     * @return bounded field names, empty when everything matches
     */
    private List<String> changedFields(PreparedTemplateBinding prepared, String attemptChallengeId,
            PracticalChallengeEntity current, ReferenceSolutionEntity latest) {
        List<String> changed = new ArrayList<>();
        if (attemptChallengeId != null && !Objects.equals(current.getId(), attemptChallengeId)) {
            changed.add("challenge");
        }
        if (!Objects.equals(current.getCourseId(), prepared.getCourseId())) {
            changed.add("course");
        }
        if (!Objects.equals(current.getRepositoryUrl(), prepared.getChallengeRepository())) {
            changed.add("repository");
        }
        if (!prepared.isFromRevision()) {
            if (!Objects.equals(current.getVersionCommitSha(), prepared.getChallengeCommitSha())) {
                changed.add("version");
            }
            if (!Objects.equals(current.getSanitizedTemplateCommitSha(),
                    prepared.getSanitizedTemplateCommitSha())) {
                changed.add("certificate");
            }
            if (!Objects.equals(current.getTestsVersionCommitSha(), prepared.getTestsCommitSha())) {
                changed.add("tests");
            }
        }
        if (!Objects.equals(hash(current.getStatement()), prepared.getStatementHash())) {
            changed.add("statement");
        }
        if (!Objects.equals(latest == null ? null : latest.getId(), prepared.getLatestRevisionId())) {
            changed.add("reference");
        }
        return changed;
    }

    /**
     * Locks the challenge and rechecks the facts captured by {@link #prepare},
     * refusing a challenge or reference that moved while the repository was being
     * provisioned. A non-null {@code attemptChallengeId} also pins the attempt to
     * the prepared challenge.
     * @param prepared captured server facts
     * @param attemptChallengeId challenge the attempt references, or null when it is checked by the caller
     * @return the locked challenge
     */
    private PracticalChallengeEntity lockAndCheck(PreparedTemplateBinding prepared, String attemptChallengeId) {
        PracticalChallengeEntity current = challenges.findByIdForReferenceUpdate(prepared.getChallengeId())
                .orElseThrow(() -> new PracticalChallengeNotFoundException(prepared.getChallengeId()));
        ReferenceSolutionEntity latest = latest(current.getId());
        List<String> changed = changedFields(prepared, attemptChallengeId, current, latest);
        if (!changed.isEmpty()) {
            log.warn("ATTEMPT_BINDING_CHANGED challengeId={} fields={}", current.getId(), changed);
            throw new AttemptContextChangedException("The challenge changed during attempt provisioning: "
                    + String.join(", ", changed), changed);
        }
        if (!isPresent(prepared.getChallengeCommitSha())
                || !Objects.equals(prepared.getChallengeCommitSha(), prepared.getSanitizedTemplateCommitSha())
                || !prepared.isFromRevision()
                        && !Objects.equals(current.getVersionCommitSha(), current.getSanitizedTemplateCommitSha())
                || !Objects.equals(prepared.getTemplateCommitSha(), prepared.getSanitizedTemplateCommitSha())) {
            throw new ChallengeTemplateNotReadyException("The challenge template version is not certified as sanitized");
        }
        if (prepared.getPublicationId() == null && publications != null
                && publications.findLatest(current.getId()).isPresent()) {
            // Prepared before the first publication: binding it now would leave the attempt outside every revision.
            throw new ChallengeTemplateNotReadyException(
                    "The challenge was published while the attempt was being provisioned");
        }
        if (bugFixBaselines != null) {
            bugFixBaselines.requireReadyFor(current, prepared.getChallengeCommitSha(), prepared.getTestsCommitSha());
        }
        if (refactoringBaselines != null) {
            refactoringBaselines.requireReadyFor(current, prepared.getChallengeCommitSha(),
                    prepared.getTestsCommitSha());
        }
        return current;
    }

    private void assertVerified(PreparedTemplateBinding prepared, VerifiedTemplateSnapshot verified) {
        if (verified == null || !Objects.equals(prepared.getTemplateCommitSha(), verified.templateCommitSha())
                || !isPresent(verified.workspaceCommitSha()) || !isPresent(verified.treeSha())) {
            throw new ChallengeTemplateNotReadyException("The provider did not verify the expected template snapshot");
        }
    }

    private AttemptTemplateBindingEntity newBinding(String attemptId, PreparedTemplateBinding prepared,
            VerifiedTemplateSnapshot verified, Instant now, PracticalChallengeEntity challenge) {
        var baseline = bugFixBaselines == null ? null : bugFixBaselines.requireReadyFor(challenge,
                prepared.getChallengeCommitSha(), prepared.getTestsCommitSha());
        var refactoringBaseline = refactoringBaselines == null ? null
                : refactoringBaselines.requireReadyFor(challenge, prepared.getChallengeCommitSha(),
                        prepared.getTestsCommitSha());
        return AttemptTemplateBindingEntity.builder()
                .bugFixBaselineId(baseline == null ? null : UUID.fromString(baseline.getBaselineId()))
                .refactoringBaselineId(refactoringBaseline == null ? null
                        : UUID.fromString(refactoringBaseline.getBaselineId()))
                .refactoringTestsCommitSha(refactoringBaseline == null ? null
                        : prepared.getTestsCommitSha())
                .publicationId(prepared.getPublicationId())
                .publicationRevision(prepared.getPublicationRevision())
                .refactoringSourceHash(refactoringBaseline == null ? null : refactoringBaseline.getSourceHash())
                .typeRuleVersion(BugFixGrading.ruleVersionForNewAttempt(challenge))
                .attemptId(attemptId)
                .templateRepository(prepared.getTemplateRepository()).templateCommitSha(verified.templateCommitSha())
                .sanitizedTemplateCommitSha(prepared.getSanitizedTemplateCommitSha())
                .workspaceCommitSha(verified.workspaceCommitSha()).treeSha(verified.treeSha())
                .statementHash(prepared.getStatementHash()).referenceRevisionId(prepared.getReferenceRevisionId())
                .verifiedAt(now).build();
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private String hash(String statement) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(progressText(statement).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    /**
     * A missing statement hashes as empty, so a challenge without statement is not a conflict.
     * @param statement stored statement, possibly null
     * @return the text to hash
     */
    private static String progressText(String statement) {
        return statement == null ? "" : statement;
    }
}
