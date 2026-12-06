package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.RepositoryFolderName;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccessPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitCredentialPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitExpirationSelection;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitPrincipal;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenGenerator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenHasher;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitExpirationRequest;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Teacher Git device credentials: issues a short-lived one-use bootstrap,
 * exchanges it for a long-lived revocable credential, lists metadata, revokes
 * immediately and authenticates the bearer on every Git operation.
 *
 * <p>Only SHA-256 hashes are persisted. The exchange is atomic: the conditional
 * consumption of the bootstrap is the single gate, so two concurrent exchanges
 * can never both win. Authentication revalidates the expiry, the revocation and
 * the current edit access of its owner to the challenge, and refuses a credential
 * whose challenge repository is no longer the one it was issued for.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class TeacherGitCredentialService implements TeacherGitCredentialPort, TeacherGitChallengeAccessPort {

    /** Minimum interval between two last-used writes of the same credential. */
    static final Duration LAST_USED_TOUCH_INTERVAL = Duration.ofMinutes(1);

    /** Maximum accepted length of a device label. */
    private static final int MAX_DEVICE_LABEL_LENGTH = 255;

    /** Length of the stored secret prefix. */
    private static final int TOKEN_PREFIX_LENGTH = 6;

    /** Challenges, source of the owner and canonical repository binding. */
    private final PracticalChallengeJpaRepository challenges;

    /** Device authorizations, hash-only. */
    private final TeacherGitAuthorizationJpaRepository authorizations;

    /** One-use bootstraps, hash-only. */
    private final TeacherGitBootstrapJpaRepository bootstraps;

    /** Private credential groups. */
    private final TeacherGitCredentialGroupJpaRepository groups;

    /** Immutable lifecycle and operation history. */
    private final TeacherGitCredentialActivityRecorder activity;

    /** Source of the opaque tokens. */
    private final TeacherGitTokenGenerator generator;

    /** Source of the stored hashes. */
    private final TeacherGitTokenHasher hasher;

    /** Module configuration. */
    private final TeacherGitCredentialProperties properties;

    /** Bounded serializable mutations shared with the profile lifecycle. */
    private final TeacherGitSerializableTransactions transactions;

    /** Refuses a challenge whose template repository is not ready. */
    private final ChallengeProvisioningGuard guard;

    /** Time source. */
    private final Clock clock;
    /** Tenant guard for gateway-person credential management. */
    private final OrganizationAccess organizationAccess;

    /** The single access rule of a practical challenge: view and edit by cohort or creator. */
    private final ChallengeAccessPolicy accessPolicy;

    /**
     * Issues a one-use bootstrap for the owner of a challenge.
     * @param challengeId the challenge id
     * @param callerId the authenticated professor, from the gateway identity
     * @param request the label, optional group, access mode and expiration selection
     * @return the clear bootstrap and the binding it was issued for
     * @throws PracticalChallengeNotFoundException when the caller may not see the challenge
     * @throws ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException when the caller may only view it
     * @throws ChallengeProvisioningException when the template repository is not ready
     * @throws TeacherGitDeviceLabelInvalidException when the label is missing or too long
     * @throws TeacherGitProfileValidationException when the group, access mode or expiration is not usable
     */
    public IssuedTeacherGitBootstrap createBootstrap(String challengeId, String callerId,
            TeacherGitBootstrapRequest request) {
        requireKnownMembers(request);
        PracticalChallengeEntity challenge = loadEditableChallenge(challengeId, callerId);
        guard.requireReady(challenge);
        String label = requireDeviceLabel(request.getDeviceLabel());
        String repositoryUrl = requireRepositoryUrl(challenge);
        String repositorySlug = repositorySlug(challenge);
        TeacherGitAccessMode accessMode = resolveAccessMode(request);
        Instant now = clock.instant();
        TeacherGitExpirationSelection expiration = resolveExpiration(request, now, properties.credentialTtl());
        return transactions.execute(() -> {
            UUID liveGroup = requireLiveGroup(request.getGroupId(), challenge.getOrganizationId(), callerId);
            String code = generator.generate();
            Instant expiresAt = now.plus(properties.bootstrapTtl());
            TeacherGitBootstrapEntity bootstrap = TeacherGitBootstrapEntity.builder()
                    .id(UUID.randomUUID())
                    .ownerUserId(callerId)
                    .challengeId(challengeId)
                    .deviceLabel(label)
                    .repositoryUrl(repositoryUrl)
                    .bootstrapHash(hasher.hash(code))
                    .createdAt(now)
                    .expiresAt(expiresAt)
                    .groupId(liveGroup)
                    .accessMode(accessMode)
                    .expirationMode(expiration.mode())
                    .credentialTtlSeconds(expiration.ttlSeconds())
                    .credentialExpiresAt(expiration.absoluteDeadline())
                    .build();
            bootstraps.save(bootstrap);
            return new IssuedTeacherGitBootstrap(bootstrap.getId(), code, challengeId, repositoryUrl,
                    repositorySlug, expiresAt);
        });
    }

    /**
     * Rejects any top-level member outside the additive creation contract.
     * @param request the creation request
     */
    private static void requireKnownMembers(TeacherGitBootstrapRequest request) {
        if (!request.unknownMembers().isEmpty()) {
            throw new TeacherGitProfileValidationException(request.unknownMembers().keySet().iterator().next(),
                    "this member is not allowed at creation");
        }
    }

    /**
     * Parses the requested access mode. An omitted member keeps the legacy
     * {@code READ_WRITE}; an explicit null or unknown value is refused.
     * @param request the creation request
     * @return the access mode
     */
    private static TeacherGitAccessMode resolveAccessMode(TeacherGitBootstrapRequest request) {
        if (!request.hasAccessMode()) {
            return TeacherGitAccessMode.READ_WRITE;
        }
        String raw = request.getAccessMode();
        if (raw == null || raw.isBlank()) {
            throw new TeacherGitProfileValidationException("access_mode", "access_mode is required");
        }
        try {
            return TeacherGitAccessMode.valueOf(raw.trim());
        } catch (IllegalArgumentException unknown) {
            throw new TeacherGitProfileValidationException("access_mode", "unknown access mode", unknown);
        }
    }

    /**
     * Resolves the strict expiration union with the server clock. An omitted
     * member keeps the configurable legacy duration.
     * @param request the creation request
     * @param now the server instant of the bootstrap creation
     * @param defaultTtl the configured legacy duration used when no expiration member is supplied
     * @return the captured expiration selection
     */
    private static TeacherGitExpirationSelection resolveExpiration(TeacherGitBootstrapRequest request, Instant now,
            Duration defaultTtl) {
        if (!request.hasExpiration()) {
            return TeacherGitExpirationSelection.ofDuration(defaultTtl);
        }
        TeacherGitExpirationRequest expiration = request.getExpiration();
        if (expiration == null) {
            throw new TeacherGitProfileValidationException("expiration", "expiration must not be null");
        }
        if (!expiration.unknownMembers().isEmpty()) {
            throw new TeacherGitProfileValidationException("expiration.mode",
                    "unknown member in the expiration selection");
        }
        rejectExplicitNullSibling(expiration.hasDays() && expiration.getDays() == null, "expiration.days");
        rejectExplicitNullSibling(expiration.hasExpiresOn() && expiration.getExpiresOn() == null,
                "expiration.expires_on");
        rejectExplicitNullSibling(expiration.hasTimeZone() && expiration.getTimeZone() == null,
                "expiration.time_zone");
        return TeacherGitExpirationResolver.resolve(expiration.getMode(), expiration.getDays(),
                expiration.getExpiresOn(), expiration.getTimeZone(), now);
    }

    private static void rejectExplicitNullSibling(boolean presentNull, String field) {
        if (presentNull) {
            throw new TeacherGitProfileValidationException(field, "this member must not be null");
        }
    }

    /**
     * Exchanges a one-use bootstrap for a long-lived device credential. The
     * bootstrap is consumed atomically, and the challenge binding is checked
     * again so a credential never lands on a rebound repository.
     * @param bootstrapCode the clear one-use bootstrap
     * @return the created authorization and the clear bearer, shown only once
     * @throws TeacherGitBootstrapInvalidException when the bootstrap is unknown, expired, consumed or rebound
     */
    public TeacherGitBootstrapExchange exchange(String bootstrapCode) {
        return exchange(bootstrapCode, null);
    }

    /**
     * Exchanges a one-use bootstrap for a long-lived device credential, binding
     * it to the challenge the caller claims. A mismatch is refused with the same
     * generic answer as any other unusable proof, before the bootstrap is
     * consumed or a credential is created, inside the same serialized mutation.
     * @param bootstrapCode the clear one-use bootstrap
     * @param challengeId the optional challenge binding claimed by the caller
     * @return the created authorization and the clear bearer, shown only once
     * @throws TeacherGitBootstrapInvalidException when the bootstrap is unknown, expired, consumed,
     *         rebound or bound to a different challenge
     */
    public TeacherGitBootstrapExchange exchange(String bootstrapCode, String challengeId) {
        return transactions.execute(() -> exchangeInTransaction(bootstrapCode, challengeId));
    }

    private TeacherGitBootstrapExchange exchangeInTransaction(String bootstrapCode, String challengeId) {
        if (bootstrapCode == null || bootstrapCode.isBlank()) {
            throw new TeacherGitBootstrapInvalidException();
        }
        Instant now = clock.instant();
        TeacherGitBootstrapEntity bootstrap = bootstraps.findByBootstrapHash(hasher.hash(bootstrapCode))
                .filter(candidate -> candidate.getCancelledAt() == null)
                .orElseThrow(TeacherGitBootstrapInvalidException::new);
        if (challengeId != null && !challengeId.equals(bootstrap.getChallengeId())) {
            throw new TeacherGitBootstrapInvalidException();
        }
        TeacherGitChallengeAccess access = resolve(bootstrap.getChallengeId(), bootstrap.getOwnerUserId())
                .filter(current -> current.canonicalRepositoryUrl().equals(bootstrap.getRepositoryUrl()))
                .orElseThrow(TeacherGitBootstrapInvalidException::new);
        Instant credentialExpiry = resolveCredentialExpiry(bootstrap, now);
        UUID liveGroup = bootstrap.getGroupId() == null ? null
                : requireLiveGroupForExchange(bootstrap.getGroupId(), accessOrganization(bootstrap),
                        access.ownerUserId());
        if (bootstraps.consume(bootstrap.getId(), now) == 0) {
            throw new TeacherGitBootstrapInvalidException();
        }
        String bearer = generator.generate();
        TeacherGitAuthorizationEntity authorization = TeacherGitAuthorizationEntity.builder()
                .id(UUID.randomUUID())
                .ownerUserId(access.ownerUserId())
                .challengeId(access.challengeId())
                .deviceLabel(bootstrap.getDeviceLabel())
                .repositoryUrl(access.canonicalRepositoryUrl())
                .tokenHash(hasher.hash(bearer))
                .tokenPrefix(bearer.substring(0, TOKEN_PREFIX_LENGTH))
                .groupId(liveGroup)
                .accessMode(bootstrap.getAccessMode())
                .historyComplete(true)
                .createdAt(now)
                .expiresAt(credentialExpiry)
                .build();
        authorizations.save(authorization);
        activity.recordCredential(authorization, TeacherGitActivityAction.CREATED,
                TeacherGitActivityOutcome.SUCCEEDED, null, List.of(), now);
        return new TeacherGitBootstrapExchange(authorization.getId(), authorization.getChallengeId(), bearer,
                authorization.getExpiresAt());
    }

    /**
     * Resolves the credential deadline captured by the bootstrap, never the
     * exchange request or a browser clock. A date that already passed is a
     * generic invalid bootstrap and does not consume it.
     * @param bootstrap the live bootstrap
     * @param now exchange instant
     * @return the deadline, or {@code null} for a never-expiring credential
     */
    private Instant resolveCredentialExpiry(TeacherGitBootstrapEntity bootstrap, Instant now) {
        TeacherGitExpirationSelection selection = new TeacherGitExpirationSelection(bootstrap.getExpirationMode(),
                bootstrap.getCredentialTtlSeconds(), bootstrap.getCredentialExpiresAt());
        Instant deadline = selection.resolveDeadline(now, properties.credentialTtl());
        if (deadline != null && !deadline.isAfter(now)) {
            throw new TeacherGitBootstrapInvalidException();
        }
        return deadline;
    }

    /**
     * Resolves the authoritative organization of a bootstrap from its persisted challenge.
     * @param bootstrap the bootstrap
     * @return the organization id
     * @throws TeacherGitBootstrapInvalidException when the challenge is gone
     */
    private UUID accessOrganization(TeacherGitBootstrapEntity bootstrap) {
        return challenges.findById(bootstrap.getChallengeId())
                .map(PracticalChallengeEntity::getOrganizationId)
                .orElseThrow(TeacherGitBootstrapInvalidException::new);
    }

    /**
     * Validates that an optional group is live and belongs to the same owner and organization.
     * @param groupId the requested group, or {@code null}
     * @param organizationId the authoritative challenge organization
     * @param ownerUserId the caller
     * @return the group id when supplied, otherwise {@code null}
     * @throws TeacherGitProfileValidationException when the group is not usable
     */
    private UUID requireLiveGroup(UUID groupId, UUID organizationId, String ownerUserId) {
        if (groupId == null) {
            return null;
        }
        if (organizationId == null) {
            throw new TeacherGitProfileValidationException("group_id", "the group is not available");
        }
        groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(groupId, organizationId, ownerUserId)
                .orElseThrow(() -> new TeacherGitProfileValidationException("group_id",
                        "the group is not available"));
        return groupId;
    }

    /**
     * Refuses the exchange of a bootstrap whose group disappeared, using the
     * same generic invalid-bootstrap answer as every other unusable proof.
     * @param groupId the bound group
     * @param organizationId the authoritative organization
     * @param ownerUserId the bootstrap owner
     * @return the group id
     */
    private UUID requireLiveGroupForExchange(UUID groupId, UUID organizationId, String ownerUserId) {
        if (organizationId == null) {
            throw new TeacherGitBootstrapInvalidException();
        }
        return groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(groupId, organizationId, ownerUserId)
                .map(group -> groupId)
                .orElseThrow(TeacherGitBootstrapInvalidException::new);
    }

    /**
     * Resolves a live bootstrap for the public download route without consuming it.
     *
     * <p>The lookup revalidates the persisted owner, the current edit access and the canonical
     * repository binding, so a script is only served while the bootstrap could still be exchanged.
     * It never consumes the bootstrap, never saves and never touches {@code last_used}; the atomic
     * consumption of the exchange remains the only gate.
     *
     * @param bootstrapCode the clear one-use bootstrap
     * @return the binding behind the still-live bootstrap
     * @throws TeacherGitBootstrapInvalidException when it is blank, unknown, expired, consumed or rebound
     */
    public IssuedTeacherGitBootstrap resolveLiveBootstrap(String bootstrapCode) {
        if (bootstrapCode == null || bootstrapCode.isBlank()) {
            throw new TeacherGitBootstrapInvalidException();
        }
        Instant now = clock.instant();
        TeacherGitBootstrapEntity bootstrap = bootstraps.findByBootstrapHash(hasher.hash(bootstrapCode))
                .filter(candidate -> candidate.getConsumedAt() == null)
                .filter(candidate -> candidate.getCancelledAt() == null)
                .filter(candidate -> candidate.getExpiresAt().isAfter(now))
                .orElseThrow(TeacherGitBootstrapInvalidException::new);
        TeacherGitChallengeAccess access = resolveWithoutClientIdentity(bootstrap);
        return new IssuedTeacherGitBootstrap(bootstrap.getId(), bootstrapCode, access.challengeId(),
                access.canonicalRepositoryUrl(), access.repositorySlug(), bootstrap.getExpiresAt());
    }

    /**
     * Resolves the current binding without any request identity, so the cohort organization comes
     * from the persisted challenge row and never from client headers on the public route.
     * @param bootstrap the live bootstrap
     * @return the current binding
     * @throws TeacherGitBootstrapInvalidException when it is no longer owned, editable or bound
     */
    private TeacherGitChallengeAccess resolveWithoutClientIdentity(TeacherGitBootstrapEntity bootstrap) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        try {
            RequestContextHolder.resetRequestAttributes();
            return resolve(bootstrap.getChallengeId(), bootstrap.getOwnerUserId())
                    .filter(current -> current.canonicalRepositoryUrl().equals(bootstrap.getRepositoryUrl()))
                    .orElseThrow(TeacherGitBootstrapInvalidException::new);
        } finally {
            if (attributes != null) {
                RequestContextHolder.setRequestAttributes(attributes);
            }
        }
    }

    /**
     * Authenticates a bearer credential on every teacher Git operation.
     * @param bearerToken the opaque credential
     * @return the principal, or empty when the credential is blank, unknown, expired,
     *         revoked, no longer owned or bound to a different repository
     */
    @Transactional
    @Override
    public Optional<TeacherGitPrincipal> authenticate(String bearerToken) {
        if (bearerToken == null || bearerToken.isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<TeacherGitAuthorizationEntity> found = authorizations.findByTokenHash(hasher.hash(bearerToken));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        TeacherGitAuthorizationEntity authorization = found.get();
        if (authorization.getRevokedAt() != null) {
            reject(authorization, TeacherGitActivityReason.REVOKED);
            return Optional.empty();
        }
        if (authorization.getExpiresAt() != null && !authorization.getExpiresAt().isAfter(now)) {
            reject(authorization, TeacherGitActivityReason.EXPIRED);
            return Optional.empty();
        }
        Optional<TeacherGitChallengeAccess> current = resolve(authorization.getChallengeId(),
                authorization.getOwnerUserId());
        if (current.isEmpty()) {
            reject(authorization, TeacherGitActivityReason.CHALLENGE_ACCESS_DENIED);
            return Optional.empty();
        }
        if (!current.get().canonicalRepositoryUrl().equals(authorization.getRepositoryUrl())) {
            reject(authorization, TeacherGitActivityReason.REPOSITORY_MISMATCH);
            return Optional.empty();
        }
        authorizations.touchLastUsed(authorization.getId(), now, now.minus(LAST_USED_TOUCH_INTERVAL));
        return Optional.of(new TeacherGitPrincipal(authorization.getId(), authorization.getOwnerUserId(),
                authorization.getChallengeId(), authorization.getDeviceLabel(), authorization.getRepositoryUrl(),
                authorization.getExpiresAt(), authorization.getAccessMode()));
    }

    /**
     * Records the authentication refusal of a known credential with its safe reason.
     * @param authorization the known credential
     * @param reason the closed refusal reason
     */
    private void reject(TeacherGitAuthorizationEntity authorization, TeacherGitActivityReason reason) {
        activity.recordGitOperation(authorization.getId(), TeacherGitActivityAction.GIT_AUTHENTICATION,
                TeacherGitActivityOutcome.REJECTED, reason);
    }

    /**
     * Lists the device authorizations of a challenge for its owner.
     * @param challengeId the challenge id
     * @param callerId the authenticated professor
     * @return the metadata, never a bearer or a hash
     * @throws PracticalChallengeNotFoundException when the caller may not see the challenge
     */
    public List<TeacherGitAuthorizationMetadata> listAuthorizations(String challengeId, String callerId) {
        loadVisibleChallenge(challengeId, callerId);
        return authorizations.findByChallengeIdAndOwnerUserIdOrderByCreatedAtDesc(challengeId, callerId).stream()
                .map(authorization -> new TeacherGitAuthorizationMetadata(authorization.getId(),
                        authorization.getDeviceLabel(), authorization.getCreatedAt(), authorization.getLastUsedAt(),
                        authorization.getExpiresAt(), authorization.getRevokedAt()))
                .toList();
    }

    /**
     * Revokes a device authorization immediately and idempotently.
     * @param challengeId the challenge id
     * @param callerId the authenticated professor
     * @param authorizationId the authorization id
     * @throws PracticalChallengeNotFoundException when the caller may not see the challenge
     * @throws ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException when the caller may only view it
     * @throws TeacherGitAuthorizationNotFoundException when the authorization does not belong to that pair
     */
    public void revoke(String challengeId, String callerId, UUID authorizationId) {
        transactions.execute(() -> {
            revokeInTransaction(challengeId, callerId, authorizationId);
            return null;
        });
    }

    private void revokeInTransaction(String challengeId, String callerId, UUID authorizationId) {
        loadEditableChallenge(challengeId, callerId);
        TeacherGitAuthorizationEntity authorization = authorizations
                .findByIdAndChallengeIdAndOwnerUserId(authorizationId, challengeId, callerId)
                .orElseThrow(TeacherGitAuthorizationNotFoundException::new);
        if (authorization.getRevokedAt() == null) {
            Instant now = clock.instant();
            authorization.revoke(now);
            authorizations.save(authorization);
            activity.recordCredential(authorization, TeacherGitActivityAction.REVOKED,
                    TeacherGitActivityOutcome.SUCCEEDED, null, List.of(), now);
        }
        bootstraps.cancelPending(callerId, challengeId, authorization.getGroupId(), clock.instant());
    }

    /**
     * Resolves the current owner and canonical repository of a challenge for
     * the teacher Git path.
     * @param challengeId the challenge id
     * @param ownerUserId the professor id carried by the credential
     * @return the binding, or empty when the challenge is missing or no longer owned
     */
    @Override
    public Optional<TeacherGitChallengeAccess> resolve(String challengeId, String ownerUserId) {
        if (challengeId == null || ownerUserId == null) {
            return Optional.empty();
        }
        return challenges.findById(challengeId)
                .filter(challenge -> accessPolicy.canEdit(challenge, ownerUserId))
                .filter(challenge -> challenge.getRepositoryUrl() != null
                        && !challenge.getRepositoryUrl().isBlank())
                .map(challenge -> new TeacherGitChallengeAccess(challenge.getId(),
                        ownerUserId, challenge.getRepositoryUrl(), repositorySlug(challenge)));
    }

    /**
     * Loads a challenge the caller may see.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @return the challenge
     */
    private PracticalChallengeEntity loadVisibleChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        try {
            accessPolicy.requireView(challenge, callerId);
        } catch (PracticalChallengeNotFoundException notVisible) {
            throw organizationAccess.missingResource(notVisible);
        }
        return challenge;
    }

    /**
     * Loads a challenge the caller may edit; credentials are issued and revoked only by editors.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @return the challenge
     */
    private PracticalChallengeEntity loadEditableChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        try {
            accessPolicy.requireEdit(challenge, callerId);
        } catch (PracticalChallengeNotFoundException notVisible) {
            throw organizationAccess.missingResource(notVisible);
        }
        return challenge;
    }

    private PracticalChallengeEntity loadChallenge(String challengeId) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> organizationAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
        organizationAccess.requireChallenge(challenge);
        return challenge;
    }

    private static String requireDeviceLabel(String deviceLabel) {
        if (deviceLabel == null || deviceLabel.isBlank()) {
            throw new TeacherGitDeviceLabelInvalidException();
        }
        String label = deviceLabel.trim();
        if (label.codePointCount(0, label.length()) > MAX_DEVICE_LABEL_LENGTH
                || label.codePoints().anyMatch(Character::isISOControl)) {
            throw new TeacherGitDeviceLabelInvalidException();
        }
        return label;
    }

    private static String repositorySlug(PracticalChallengeEntity challenge) {
        String slug = challenge.getRepositorySlug();
        return slug == null || slug.isBlank()
                ? RepositoryFolderName.fromRepositoryUrl(challenge.getRepositoryUrl())
                : slug;
    }

    private static String requireRepositoryUrl(PracticalChallengeEntity challenge) {
        if (challenge.getRepositoryUrl() == null || challenge.getRepositoryUrl().isBlank()) {
            throw new ChallengeProvisioningException(challenge.getId(), ProvisioningStatus.FAILED, 0);
        }
        return challenge.getRepositoryUrl();
    }
}
