package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.Toolchain;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.ChallengeStackLayerEntity;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.ChallengeStackLayerJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.ChallengeStackLayerState;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.StackLayerProperties;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.io.IOException;
import java.io.InputStream;

/**
 * Hands the toolchain layer builds of the challenges to the build workers. A challenge needs a build when
 * its template commit has no published layers, so every new commit (provisioning or a template sync) is
 * picked up without a trigger. The worker builds the layers into the stack-layer volume, under
 * {@code challenges/<challengeId>/manifests/<alias>/<arch>.json}, and reports back.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeStackLayerBuildService {

    /** How long a worker holds a build: two architectures of two toolchains fit comfortably. */
    static final Duration LEASE = Duration.ofMinutes(45);

    /** Failed builds of one commit after which it waits for a new commit. */
    static final int MAX_ATTEMPTS = 3;

    /** Candidates read per claim, so challenges without a VM toolchain do not starve the rest. */
    private static final int CANDIDATES = 20;

    /** Architectures a worker may report: the Mac's, Apple silicon and Intel. */
    private static final Pattern ARCH_PATTERN = Pattern.compile("^(aarch64|x86_64)$");

    /** Build state rows. */
    private final ChallengeStackLayerJpaRepository layers;

    /** Challenges, source of the template commit and language. */
    private final PracticalChallengeJpaRepository challenges;

    /** The same challenge environment port used by the session exchange. */
    private final ChallengeEnvironmentPort environments;

    /** The stack-layer volume settings. */
    private final StackLayerProperties properties;

    /** Time source of leases. */
    private final Clock clock;

    /** Isolates conflicting candidate claims. */
    private final PlatformTransactionManager transactionManager;

    /**
     * Checks whether a build claim is held.
     * @param challengeId the challenge
     * @param claimToken the claim token
     * @return whether the claim is valid
     */
    public boolean hasValidClaim(String challengeId, String claimToken) {
        return layers.findById(challengeId).filter(row -> row.getState() == ChallengeStackLayerState.BUILDING)
                .filter(row -> row.getClaimToken() != null && row.getClaimToken().equals(claimToken)).isPresent();
    }

    /**
     * Stores a layer blob.
     * @param sha the expected digest
     * @param length the content length
     * @param body the blob stream
     * @throws IOException if the upload fails
     */
    public void putBlob(String sha, long length, InputStream body) throws IOException {
        new StackLayerVolume(properties.root(), null).putBlob(sha, length, properties.maxBlobBytes(), body);
    }

    /**
     * Stores a layer manifest.
     * @param challengeId the challenge
     * @param claimToken the current claim token
     * @param alias the toolchain alias
     * @param arch the architecture
     * @param bytes the manifest data
     * @throws IOException if the upload fails
     */
    public void putManifest(String challengeId, String claimToken, String alias, String arch, byte[] bytes) throws IOException {
        new StackLayerVolume(properties.root(), null).putManifest(challengeId, claimToken, alias, arch, bytes);
    }

    private List<Toolchain> toolchainsOf(PracticalChallengeEntity challenge) {
        return environments.toolchainsOf(challenge);
    }

    /**
     * Claims the next buildable challenge, if any.
     * @return the build the worker now holds, or empty when nothing needs a build
     */
    public Optional<StackLayerBuildJob> claim() {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        List<String> candidates = layers.findBuildableChallengeIds(ProvisioningStatus.READY,
                ChallengeStackLayerState.BUILDING, ChallengeStackLayerState.FAILED, now, MAX_ATTEMPTS,
                PageRequest.of(0, CANDIDATES));
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        for (String candidate : candidates) {
            try {
                Optional<StackLayerBuildJob> job = transaction.execute(status -> claimCandidate(candidate, now));
                if (job != null && job.isPresent()) {
                    return job;
                }
            } catch (OptimisticLockingFailureException | DataIntegrityViolationException conflict) {
                log.debug("Another worker claimed stack layers for challenge {}", candidate, conflict);
            }
        }
        return Optional.empty();
    }

    private Optional<StackLayerBuildJob> claimCandidate(String candidate, Instant now) {
        Optional<PracticalChallengeEntity> challenge = challenges.findByIdWithCatalog(candidate);
        if (challenge.isEmpty()) {
            return Optional.empty();
        }
        PracticalChallengeEntity current = challenge.get();
        Optional<ChallengeStackLayerEntity> existing = layers.findById(candidate);
        if (existing.isPresent()) {
            ChallengeStackLayerEntity row = existing.get();
            boolean sameCommit = current.getVersionCommitSha().equals(row.getCommitSha());
            if (current.getVersionCommitSha().equals(row.getBuiltCommitSha())
                    || (row.getState() == ChallengeStackLayerState.BUILDING
                    && row.getLeaseUntil() != null && row.getLeaseUntil().isAfter(now))
                    || (sameCommit && row.getState() == ChallengeStackLayerState.FAILED
                    && row.getAttempts() >= MAX_ATTEMPTS)) {
                return Optional.empty();
            }
        }
        try {
            List<Toolchain> toolchains = toolchainsOf(current);
            if (toolchains.isEmpty()) {
                settleWithoutLayers(current, now);
                layers.flush();
                return Optional.empty();
            }
            return Optional.of(hold(current, toolchains, now));
        } catch (AssessmentMisconfiguredException failure) {
            failConfiguration(current, failure.getMessage(), now);
            layers.flush();
            return Optional.empty();
        }
    }

    private void failConfiguration(PracticalChallengeEntity challenge, String error, Instant now) {
        ChallengeStackLayerEntity row = layers.findById(challenge.getId()).orElseGet(ChallengeStackLayerEntity::new);
        boolean sameCommit = challenge.getVersionCommitSha().equals(row.getCommitSha());
        row.setChallengeId(challenge.getId());
        row.setCommitSha(challenge.getVersionCommitSha());
        row.setAttempts(sameCommit ? row.getAttempts() + 1 : 1);
        row.setState(ChallengeStackLayerState.FAILED);
        row.setClaimToken(null);
        row.setLeaseUntil(null);
        row.setError(error.length() > ChallengeStackLayerEntity.ERROR_LENGTH
                ? error.substring(0, ChallengeStackLayerEntity.ERROR_LENGTH) : error);
        row.setUpdatedAt(now);
        layers.save(row);
    }

    /**
     * Records a challenge that needs no layer (SQL) as built, so it leaves the queue.
     * @param challenge the challenge
     * @param now the current instant
     */
    private void settleWithoutLayers(PracticalChallengeEntity challenge, Instant now) {
        ChallengeStackLayerEntity row = layers.findById(challenge.getId()).orElseGet(ChallengeStackLayerEntity::new);
        row.setChallengeId(challenge.getId());
        row.setCommitSha(challenge.getVersionCommitSha());
        row.setBuiltCommitSha(challenge.getVersionCommitSha());
        row.setState(ChallengeStackLayerState.READY);
        row.setAttempts(0);
        row.setClaimToken(null);
        row.setLeaseUntil(null);
        row.setError(null);
        row.setUpdatedAt(now);
        layers.save(row);
    }

    private StackLayerBuildJob hold(PracticalChallengeEntity challenge, List<Toolchain> toolchains, Instant now) {
        String commit = challenge.getVersionCommitSha();
        ChallengeStackLayerEntity row = layers.findById(challenge.getId()).orElseGet(ChallengeStackLayerEntity::new);
        boolean sameCommit = commit.equals(row.getCommitSha());
        row.setChallengeId(challenge.getId());
        row.setCommitSha(commit);
        row.setAttempts(sameCommit ? row.getAttempts() : 0);
        row.setState(ChallengeStackLayerState.BUILDING);
        row.setClaimToken(UUID.randomUUID().toString());
        row.setLeaseUntil(now.plus(LEASE));
        row.setError(null);
        row.setUpdatedAt(now);
        layers.saveAndFlush(row);
        log.info("Stack layer build of challenge {} at {} claimed", challenge.getId(), commit);
        return new StackLayerBuildJob(challenge.getId(), challenge.getRepositoryUrl(), commit,
                toolchains.stream().map(Toolchain::alias).toList(), toolchains,
                row.getClaimToken(), row.getLeaseUntil());
    }

    /**
     * Records a finished build. The layers must already be in the volume for every reported architecture.
     * @param challengeId the challenge
     * @param claimToken the token of the claim
     * @param commitSha the commit that was built
     * @param arches the architectures built
     * @return whether the build was still held by that claim and its layers are in place
     */
    @Transactional
    public boolean complete(String challengeId, String claimToken, String commitSha, List<String> arches) {
        Optional<ChallengeStackLayerEntity> held = heldBuild(challengeId, claimToken, commitSha);
        if (held.isEmpty() || arches == null || arches.isEmpty()
                || !arches.stream().allMatch(arch -> arch != null && ARCH_PATTERN.matcher(arch).matches())) {
            return false;
        }
        StackLayerVolume volume = new StackLayerVolume(properties.root(), null);
        List<String> aliases;
        try {
            aliases = challenges.findByIdWithCatalog(challengeId).map(this::toolchainsOf)
                    .orElse(List.of()).stream().map(Toolchain::alias).toList();
        } catch (AssessmentMisconfiguredException failure) {
            return false;
        }
        boolean published = !aliases.isEmpty() && aliases.stream()
                .allMatch(alias -> arches.stream()
                        .allMatch(arch -> volume.stagedManifest(challengeId, claimToken, alias, arch).isPresent()));
        if (!published) {
            log.warn("Stack layer build of challenge {} reported done without its layers in the volume", challengeId);
            return false;
        }
        try {
            volume.publishClaim(challengeId, claimToken, aliases, arches);
        } catch (IOException failure) {
            log.error("Cannot publish stack layers for challenge {}", challengeId, failure);
            return false;
        }
        ChallengeStackLayerEntity row = held.get();
        row.setState(ChallengeStackLayerState.READY);
        row.setBuiltCommitSha(commitSha);
        release(row);
        return true;
    }

    /**
     * Records a failed build.
     * @param challengeId the challenge
     * @param claimToken the token of the claim
     * @param error what went wrong, shortened to fit
     * @return whether the build was still held by that claim
     */
    @Transactional
    public boolean fail(String challengeId, String claimToken, String error) {
        Optional<ChallengeStackLayerEntity> held = layers.findById(challengeId)
                .filter(row -> row.getState() == ChallengeStackLayerState.BUILDING)
                .filter(row -> row.getClaimToken() != null && row.getClaimToken().equals(claimToken));
        if (held.isEmpty()) {
            return false;
        }
        ChallengeStackLayerEntity row = held.get();
        row.setState(ChallengeStackLayerState.FAILED);
        row.setAttempts(row.getAttempts() + 1);
        String text = error == null || error.isBlank() ? "build failed" : error;
        row.setError(text.length() > ChallengeStackLayerEntity.ERROR_LENGTH
                ? text.substring(0, ChallengeStackLayerEntity.ERROR_LENGTH) : text);
        release(row);
        log.warn("Stack layer build of challenge {} failed ({} attempt(s)): {}", challengeId, row.getAttempts(), row.getError());
        return true;
    }

    /**
     * The build state of a challenge.
     * @param challengeId the challenge
     * @return the row, or empty when no build was ever claimed
     */
    @Transactional(readOnly = true)
    public Optional<ChallengeStackLayerEntity> status(String challengeId) {
        return layers.findById(challengeId);
    }

    private Optional<ChallengeStackLayerEntity> heldBuild(String challengeId, String claimToken, String commitSha) {
        return layers.findById(challengeId)
                .filter(row -> row.getState() == ChallengeStackLayerState.BUILDING)
                .filter(row -> row.getClaimToken() != null && row.getClaimToken().equals(claimToken))
                .filter(row -> row.getCommitSha().equals(commitSha));
    }

    private void release(ChallengeStackLayerEntity row) {
        row.setClaimToken(null);
        row.setLeaseUntil(null);
        row.setUpdatedAt(clock.instant());
        layers.save(row);
    }
}
