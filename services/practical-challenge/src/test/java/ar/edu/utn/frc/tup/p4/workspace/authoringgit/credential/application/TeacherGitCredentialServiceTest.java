package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitExpirationMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitPrincipal;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitExpirationRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenGenerator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenHasher;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Behaviour of the teacher device credential: hash-only storage, one-use
 * bootstrap exchange, immediate revocation and per-request ownership binding.
 */
class TeacherGitCredentialServiceTest {

    private static final String CHALLENGE_ID = "challenge-1";

    private static final String OTHER_CHALLENGE_ID = "challenge-2";

    private static final String PROFESSOR_ID = "professor-1";

    private static final String OTHER_PROFESSOR_ID = "professor-2";

    private static final String REPOSITORY_URL = "https://github.com/org/template";

    private static final String OTHER_REPOSITORY_URL = "https://github.com/org/other";

    private static final String COHORT = "cohort-1";

    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    private static final Duration BOOTSTRAP_TTL = Duration.ofMinutes(5);

    private static final Duration CREDENTIAL_TTL = Duration.ofDays(180);

    private PracticalChallengeJpaRepository challenges;

    private TeacherGitAuthorizationJpaRepository authorizations;

    private TeacherGitBootstrapJpaRepository bootstraps;

    private TeacherGitCredentialGroupJpaRepository groups;

    private TeacherGitCredentialService service;
    private OrganizationAccess organizationAccess;

    private TeachingMembershipPort membershipPort;

    private ChallengeAccessPolicy accessPolicy;

    private final TeacherGitTokenHasher hasher = new TeacherGitTokenHasher();

    @BeforeEach
    void setUp() {
        challenges = mock(PracticalChallengeJpaRepository.class);
        membershipPort = mock(TeachingMembershipPort.class);
        accessPolicy = new ChallengeAccessPolicy(new RequestTeachingMemberships(membershipPort));
        authorizations = mock(TeacherGitAuthorizationJpaRepository.class);
        bootstraps = mock(TeacherGitBootstrapJpaRepository.class);
        groups = mock(TeacherGitCredentialGroupJpaRepository.class);
        TeacherGitCredentialActivityRecorder activity = mock(TeacherGitCredentialActivityRecorder.class);
        TeacherGitCredentialProperties properties = new TeacherGitCredentialProperties(
                BOOTSTRAP_TTL, CREDENTIAL_TTL, "",
                new TeacherGitCredentialProperties.Exchange(10, 100, Duration.ofMinutes(1), "X-Forwarded-For"));
        organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.missingResource(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TeacherGitSerializableTransactions transactions = mock(TeacherGitSerializableTransactions.class);
        when(transactions.execute(any())).thenAnswer(invocation -> {
            Supplier<?> work = invocation.getArgument(0);
            return work.get();
        });
        service = new TeacherGitCredentialService(challenges, authorizations, bootstraps, groups, activity,
                new TeacherGitTokenGenerator(), hasher, properties, transactions,
                ChallengeProvisioningGuard.withDefaultHint(), Clock.fixed(NOW, ZoneOffset.UTC), organizationAccess, accessPolicy);
        when(bootstraps.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(authorizations.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createBootstrapStoresOnlyTheHashAndTheIssuanceBinding() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        IssuedTeacherGitBootstrap issued = service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("  Laptop  "));

        ArgumentCaptor<TeacherGitBootstrapEntity> saved = ArgumentCaptor.forClass(TeacherGitBootstrapEntity.class);
        verify(bootstraps).save(saved.capture());
        TeacherGitBootstrapEntity entity = saved.getValue();
        assertThat(entity.getBootstrapHash()).isEqualTo(hasher.hash(issued.bootstrapCode()));
        assertThat(entity.getBootstrapHash()).isNotEqualTo(issued.bootstrapCode());
        assertThat(entity.getBootstrapHash()).hasSize(64);
        assertThat(entity.getOwnerUserId()).isEqualTo(PROFESSOR_ID);
        assertThat(entity.getChallengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(entity.getDeviceLabel()).isEqualTo("Laptop");
        assertThat(entity.getRepositoryUrl()).isEqualTo(REPOSITORY_URL);
        assertThat(entity.getCreatedAt()).isEqualTo(NOW);
        assertThat(entity.getExpiresAt()).isEqualTo(NOW.plus(BOOTSTRAP_TTL));
        assertThat(entity.getConsumedAt()).isNull();
        assertThat(issued.repositoryUrl()).isEqualTo(REPOSITORY_URL);
        assertThat(issued.repositorySlug()).isEqualTo("template");
        assertThat(issued.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(issued.bootstrapCode()).hasSizeGreaterThanOrEqualTo(40);
    }

    @Test
    void createBootstrapUsesThePersistedStandardRepositorySlugAsTheFolder() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .userCreatorId(PROFESSOR_ID)
                .repositoryUrl(REPOSITORY_URL)
                .repositorySlug("add-two-numbers-professor")
                .provisioningStatus(ProvisioningStatus.READY)
                .build()));

        IssuedTeacherGitBootstrap issued = service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("Laptop"));

        assertThat(issued.repositorySlug()).isEqualTo("add-two-numbers-professor");
    }

    @Test
    void createBootstrapRejectsAnUnknownChallenge() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("Laptop")))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(bootstraps, never()).save(any());
    }

    @Test
    void createBootstrapHidesAChallengeOwnedByAnotherProfessor() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(OTHER_PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("Laptop")))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(bootstraps, never()).save(any());
    }

    @Test
    void createBootstrapRefusesAChallengeWithoutItsRepository() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.PROVISIONING)));

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("Laptop")))
                .isInstanceOf(ChallengeProvisioningException.class);
        verify(bootstraps, never()).save(any());
    }

    @Test
    void anOmittedExpirationCapturesTheConfiguredDefaultAtCreation() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("Laptop"));

        ArgumentCaptor<TeacherGitBootstrapEntity> saved = ArgumentCaptor.forClass(TeacherGitBootstrapEntity.class);
        verify(bootstraps).save(saved.capture());
        assertThat(saved.getValue().getExpirationMode()).isEqualTo(TeacherGitExpirationMode.DURATION);
        assertThat(saved.getValue().getCredentialTtlSeconds()).isEqualTo(CREDENTIAL_TTL.toSeconds());
        assertThat(saved.getValue().getCredentialExpiresAt()).isNull();
    }

    @Test
    void anUnknownCreationMemberIsRejectedWithoutIssuing() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        TeacherGitBootstrapRequest request = request("Laptop");
        request.setUnknown("expiraton", "180");

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request))
                .isInstanceOf(TeacherGitProfileValidationException.class)
                .hasMessageContaining("not allowed");
        verify(bootstraps, never()).save(any());
    }

    @Test
    void anExplicitNullExpirationSiblingIsRejected() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        TeacherGitBootstrapRequest request = request("Laptop");
        TeacherGitExpirationRequest expiration = new TeacherGitExpirationRequest();
        expiration.setMode("DAYS");
        expiration.setDays(7);
        expiration.setTimeZone(null);
        request.setExpiration(expiration);

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        verify(bootstraps, never()).save(any());
    }

    @Test
    void aControlCharacterOrMoreThan255CodePointsIsRefused() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("Lap\ntop")))
                .isInstanceOf(TeacherGitDeviceLabelInvalidException.class);
        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID,
                request("\uD83D\uDE00".repeat(256))))
                .isInstanceOf(TeacherGitDeviceLabelInvalidException.class);
        service.createBootstrap(CHALLENGE_ID, PROFESSOR_ID, request("\uD83D\uDE00".repeat(255)));
        verify(bootstraps).save(any());
    }

    @Test
    void exchangeOfABootstrapWhoseGroupDisappearedIsTheGenericInvalidBootstrap() {
        TeacherGitBootstrapEntity bootstrap = TeacherGitBootstrapEntity.builder()
                .id(UUID.randomUUID())
                .ownerUserId(PROFESSOR_ID)
                .challengeId(CHALLENGE_ID)
                .deviceLabel("Laptop")
                .repositoryUrl(REPOSITORY_URL)
                .bootstrapHash("hash")
                .createdAt(NOW.minusSeconds(30))
                .expiresAt(NOW.plus(BOOTSTRAP_TTL))
                .groupId(UUID.randomUUID())
                .build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        when(bootstraps.findByBootstrapHash(hasher.hash("one-use-code"))).thenReturn(Optional.of(bootstrap));
        when(bootstraps.consume(eq(bootstrap.getId()), eq(NOW))).thenReturn(1);
        when(groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(any(), any(), any()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.exchange("one-use-code"))
                .isInstanceOf(TeacherGitBootstrapInvalidException.class);
        verify(authorizations, never()).save(any());
    }

    @Test
    void exchangeConsumesTheBootstrapOnceAndPersistsOnlyTheBearerHash() {
        TeacherGitBootstrapEntity bootstrap = bootstrap(UUID.randomUUID());
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        when(bootstraps.findByBootstrapHash(hasher.hash("one-use-code"))).thenReturn(Optional.of(bootstrap));
        when(bootstraps.consume(eq(bootstrap.getId()), eq(NOW))).thenReturn(1);

        TeacherGitBootstrapExchange exchange = service.exchange("one-use-code", CHALLENGE_ID);

        ArgumentCaptor<TeacherGitAuthorizationEntity> saved =
                ArgumentCaptor.forClass(TeacherGitAuthorizationEntity.class);
        verify(authorizations).save(saved.capture());
        TeacherGitAuthorizationEntity authorization = saved.getValue();
        assertThat(exchange.bearerToken()).isNotBlank();
        assertThat(authorization.getTokenHash()).isEqualTo(hasher.hash(exchange.bearerToken()));
        assertThat(authorization.getTokenHash()).isNotEqualTo(exchange.bearerToken());
        assertThat(authorization.getOwnerUserId()).isEqualTo(PROFESSOR_ID);
        assertThat(authorization.getChallengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(authorization.getDeviceLabel()).isEqualTo("Laptop");
        assertThat(authorization.getRepositoryUrl()).isEqualTo(REPOSITORY_URL);
        assertThat(authorization.getCreatedAt()).isEqualTo(NOW);
        assertThat(authorization.getExpiresAt()).isEqualTo(NOW.plus(CREDENTIAL_TTL));
        assertThat(authorization.getRevokedAt()).isNull();
        assertThat(exchange.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(exchange.expiresAt()).isEqualTo(NOW.plus(CREDENTIAL_TTL));
        assertThat(exchange.authorizationId()).isEqualTo(authorization.getId());
        verifyNoInteractions(organizationAccess);
    }

    @Test
    void exchangeRejectsAChallengeMismatchBeforeConsumingOrIssuing() {
        TeacherGitBootstrapEntity bootstrap = bootstrap(UUID.randomUUID());
        when(bootstraps.findByBootstrapHash(hasher.hash("one-use-code"))).thenReturn(Optional.of(bootstrap));

        assertThatThrownBy(() -> service.exchange("one-use-code", OTHER_CHALLENGE_ID))
                .isInstanceOf(TeacherGitBootstrapInvalidException.class);

        verify(bootstraps, never()).consume(any(), any());
        verify(authorizations, never()).save(any());
        verifyNoInteractions(challenges, groups);
    }

    @Test
    void exchangeAnswersTheSameGenericFailureForUnknownExpiredOrConsumedBootstraps() {
        when(bootstraps.findByBootstrapHash(any())).thenReturn(Optional.empty());
        TeacherGitBootstrapInvalidException unknown = catchBootstrapInvalid("guess");

        TeacherGitBootstrapEntity expired = bootstrap(UUID.randomUUID());
        when(bootstraps.findByBootstrapHash(hasher.hash("expired"))).thenReturn(Optional.of(expired));
        when(bootstraps.consume(eq(expired.getId()), eq(NOW))).thenReturn(0);
        TeacherGitBootstrapInvalidException stale = catchBootstrapInvalid("expired");

        assertThat(unknown.getMessage()).isEqualTo(stale.getMessage());
        assertThat(unknown.getMessage()).doesNotContainIgnoringCase("consumed", "expired", "unknown");
        verify(authorizations, never()).save(any());
    }

    @Test
    void authenticateReturnsThePrincipalOnlyWhileTheCredentialIsActiveAndBound() {
        TeacherGitAuthorizationEntity authorization = authorization(UUID.randomUUID(), PROFESSOR_ID,
                REPOSITORY_URL, NOW.plus(Duration.ofDays(1)), null);
        when(authorizations.findByTokenHash(hasher.hash("bearer"))).thenReturn(Optional.of(authorization));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        Optional<TeacherGitPrincipal> principal = service.authenticate("bearer");

        assertThat(principal).contains(new TeacherGitPrincipal(authorization.getId(), PROFESSOR_ID, CHALLENGE_ID,
                "Laptop", REPOSITORY_URL, authorization.getExpiresAt(), TeacherGitAccessMode.READ_WRITE));
        verify(authorizations).touchLastUsed(eq(authorization.getId()), eq(NOW),
                eq(NOW.minus(TeacherGitCredentialService.LAST_USED_TOUCH_INTERVAL)));
        verifyNoInteractions(organizationAccess);
    }

    @Test
    void authenticateRejectsBlankUnknownExpiredAndRevokedCredentials() {
        when(authorizations.findByTokenHash(any())).thenReturn(Optional.empty());
        assertThat(service.authenticate(null)).isEmpty();
        assertThat(service.authenticate(" ")).isEmpty();
        assertThat(service.authenticate("unknown")).isEmpty();

        TeacherGitAuthorizationEntity expired = authorization(UUID.randomUUID(), PROFESSOR_ID, REPOSITORY_URL, NOW,
                null);
        when(authorizations.findByTokenHash(hasher.hash("expired"))).thenReturn(Optional.of(expired));
        assertThat(service.authenticate("expired")).isEmpty();

        TeacherGitAuthorizationEntity revoked = authorization(UUID.randomUUID(), PROFESSOR_ID, REPOSITORY_URL,
                NOW.plus(Duration.ofDays(1)), NOW.minusSeconds(1));
        when(authorizations.findByTokenHash(hasher.hash("revoked"))).thenReturn(Optional.of(revoked));
        assertThat(service.authenticate("revoked")).isEmpty();
    }

    @Test
    void authenticateRejectsACredentialWhoseChallengeWasReboundOrIsNoLongerOwned() {
        TeacherGitAuthorizationEntity authorization = authorization(UUID.randomUUID(), PROFESSOR_ID,
                REPOSITORY_URL, NOW.plus(Duration.ofDays(1)), null);
        when(authorizations.findByTokenHash(hasher.hash("bearer"))).thenReturn(Optional.of(authorization));

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(OTHER_PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        assertThat(service.authenticate("bearer")).isEmpty();

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, OTHER_REPOSITORY_URL,
                ProvisioningStatus.READY)));
        assertThat(service.authenticate("bearer")).isEmpty();

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());
        assertThat(service.authenticate("bearer")).isEmpty();
    }

    @Test
    void resolveReturnsTheCurrentBindingOnlyForTheCreator() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        assertThat(service.resolve(CHALLENGE_ID, PROFESSOR_ID))
                .contains(new TeacherGitChallengeAccess(CHALLENGE_ID, PROFESSOR_ID, REPOSITORY_URL, "template"));
        assertThat(service.resolve(CHALLENGE_ID, OTHER_PROFESSOR_ID)).isEmpty();
    }

    @Test
    void listReturnsMetadataOnlyForTheChallengeOwner() {
        TeacherGitAuthorizationEntity authorization = authorization(UUID.randomUUID(), PROFESSOR_ID, REPOSITORY_URL,
                NOW.plus(Duration.ofDays(1)), null);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        when(authorizations.findByChallengeIdAndOwnerUserIdOrderByCreatedAtDesc(CHALLENGE_ID, PROFESSOR_ID))
                .thenReturn(List.of(authorization));

        List<TeacherGitAuthorizationMetadata> metadata = service.listAuthorizations(CHALLENGE_ID, PROFESSOR_ID);

        assertThat(metadata).hasSize(1);
        assertThat(metadata.get(0).authorizationId()).isEqualTo(authorization.getId());
        assertThat(metadata.get(0).deviceLabel()).isEqualTo("Laptop");
        assertThat(metadata.get(0).createdAt()).isEqualTo(NOW.minusSeconds(60));
        assertThat(metadata.get(0).expiresAt()).isEqualTo(authorization.getExpiresAt());
    }

    @Test
    void listHidesAnotherProfessorsAuthorizations() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(OTHER_PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        assertThatThrownBy(() -> service.listAuthorizations(CHALLENGE_ID, PROFESSOR_ID))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(authorizations, never()).findByChallengeIdAndOwnerUserIdOrderByCreatedAtDesc(any(), any());
    }

    @Test
    void revokeIsImmediateAndIdempotentAndHiddenFromAnotherProfessor() {
        UUID id = UUID.randomUUID();
        TeacherGitAuthorizationEntity authorization = authorization(id, PROFESSOR_ID, REPOSITORY_URL,
                NOW.plus(Duration.ofDays(1)), null);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        when(authorizations.findByIdAndChallengeIdAndOwnerUserId(id, CHALLENGE_ID, PROFESSOR_ID))
                .thenReturn(Optional.of(authorization));

        service.revoke(CHALLENGE_ID, PROFESSOR_ID, id);
        assertThat(authorization.getRevokedAt()).isEqualTo(NOW);

        service.revoke(CHALLENGE_ID, PROFESSOR_ID, id);
        assertThat(authorization.getRevokedAt()).isEqualTo(NOW);
        verify(authorizations, org.mockito.Mockito.times(1)).save(authorization);
    }

    @Test
    void revokeRejectsAnAuthorizationOfAnotherProfessor() {
        UUID id = UUID.randomUUID();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(OTHER_PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        assertThatThrownBy(() -> service.revoke(CHALLENGE_ID, PROFESSOR_ID, id))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(authorizations, never()).save(any());
    }

    @Test
    void revokeRejectsAnUnknownAuthorizationOfTheOwner() {
        UUID id = UUID.randomUUID();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));
        when(authorizations.findByIdAndChallengeIdAndOwnerUserId(id, CHALLENGE_ID, PROFESSOR_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.revoke(CHALLENGE_ID, PROFESSOR_ID, id))
                .isInstanceOf(TeacherGitAuthorizationNotFoundException.class);
    }

    @Test
    void resolveLiveBootstrapReturnsTheBindingWithoutConsumingOrTouchingLastUsed() {
        TeacherGitBootstrapEntity bootstrap = bootstrap(UUID.randomUUID());
        when(bootstraps.findByBootstrapHash(hasher.hash("one-use-code"))).thenReturn(Optional.of(bootstrap));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID, REPOSITORY_URL,
                ProvisioningStatus.READY)));

        IssuedTeacherGitBootstrap live = service.resolveLiveBootstrap("one-use-code");

        assertThat(live.bootstrapId()).isEqualTo(bootstrap.getId());
        assertThat(live.bootstrapCode()).isEqualTo("one-use-code");
        assertThat(live.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(live.repositoryUrl()).isEqualTo(REPOSITORY_URL);
        assertThat(live.expiresAt()).isEqualTo(bootstrap.getExpiresAt());
        verify(bootstraps, never()).consume(any(), any());
        verify(bootstraps, never()).save(any());
        verifyNoInteractions(authorizations);
        verifyNoInteractions(organizationAccess);
    }

    @Test
    void resolveLiveBootstrapRejectsBlankUnknownConsumedAndExpiredWithTheGenericFailure() {
        when(bootstraps.findByBootstrapHash(any())).thenReturn(Optional.empty());
        TeacherGitBootstrapInvalidException blank = catchLiveInvalid(" ");
        TeacherGitBootstrapInvalidException unknown = catchLiveInvalid("unknown");

        TeacherGitBootstrapEntity consumed = bootstrap(UUID.randomUUID(), NOW.minusSeconds(5),
                NOW.plus(BOOTSTRAP_TTL));
        when(bootstraps.findByBootstrapHash(hasher.hash("consumed"))).thenReturn(Optional.of(consumed));
        TeacherGitBootstrapInvalidException used = catchLiveInvalid("consumed");

        TeacherGitBootstrapEntity expired = bootstrap(UUID.randomUUID(), null, NOW);
        when(bootstraps.findByBootstrapHash(hasher.hash("expired"))).thenReturn(Optional.of(expired));
        TeacherGitBootstrapInvalidException stale = catchLiveInvalid("expired");

        assertThat(blank.getMessage()).isEqualTo(unknown.getMessage());
        assertThat(used.getMessage()).isEqualTo(unknown.getMessage());
        assertThat(stale.getMessage()).isEqualTo(unknown.getMessage());
        assertThat(unknown.getMessage()).doesNotContainIgnoringCase("consumed", "expired", "unknown");
        verify(bootstraps, never()).consume(any(), any());
        verifyNoInteractions(authorizations);
    }

    @Test
    void resolveLiveBootstrapRejectsAReboundOrNoLongerOwnedChallenge() {
        TeacherGitBootstrapEntity bootstrap = bootstrap(UUID.randomUUID());
        when(bootstraps.findByBootstrapHash(hasher.hash("one-use-code"))).thenReturn(Optional.of(bootstrap));

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(OTHER_PROFESSOR_ID,
                REPOSITORY_URL, ProvisioningStatus.READY)));
        assertThat(catchLiveInvalid("one-use-code").getMessage()).isEqualTo("The bootstrap is not usable");

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(PROFESSOR_ID,
                OTHER_REPOSITORY_URL, ProvisioningStatus.READY)));
        assertThat(catchLiveInvalid("one-use-code").getMessage()).isEqualTo("The bootstrap is not usable");

        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());
        assertThat(catchLiveInvalid("one-use-code").getMessage()).isEqualTo("The bootstrap is not usable");

        verify(bootstraps, never()).consume(any(), any());
        verifyNoInteractions(authorizations);
    }

    @Test
    void resolveLiveBootstrapIgnoresClientIdentityHeadersAndUsesNoRequestContext() {
        TeacherGitBootstrapEntity bootstrap = bootstrap(UUID.randomUUID());
        when(bootstraps.findByBootstrapHash(hasher.hash("one-use-code"))).thenReturn(Optional.of(bootstrap));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge(PROFESSOR_ID)));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", "intruder");
        request.addHeader("X-Organization-Id", UUID.randomUUID().toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(membershipPort.teachingMembershipOf(COHORT, PROFESSOR_ID)).thenAnswer(invocation -> {
            assertThat(RequestContextHolder.getRequestAttributes()).isNull();
            return Optional.of(new TeachingMembershipPort.TeachingMembership(COHORT, PROFESSOR_ID,
                    TeachingMembershipPort.TeachingRole.PROFESSOR));
        });

        try {
            assertThat(service.resolveLiveBootstrap("one-use-code").repositoryUrl()).isEqualTo(REPOSITORY_URL);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void resolveLiveBootstrapUsesTheCurrentCohortEditPolicy() {
        TeacherGitBootstrapEntity bootstrap = bootstrap(UUID.randomUUID());
        when(bootstraps.findByBootstrapHash(hasher.hash("one-use-code"))).thenReturn(Optional.of(bootstrap));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge(PROFESSOR_ID)));

        givenMembership(PROFESSOR_ID, TeachingMembershipPort.TeachingRole.PROFESSOR);
        assertThat(service.resolveLiveBootstrap("one-use-code").repositoryUrl()).isEqualTo(REPOSITORY_URL);

        givenMembership(PROFESSOR_ID, TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);
        assertThat(catchLiveInvalid("one-use-code").getMessage()).isEqualTo("The bootstrap is not usable");

        verify(membershipPort, org.mockito.Mockito.times(2)).teachingMembershipOf(COHORT, PROFESSOR_ID);
        verifyNoInteractions(organizationAccess);
        verify(bootstraps, never()).consume(any(), any());
        verifyNoInteractions(authorizations);
    }

    private TeacherGitBootstrapInvalidException catchLiveInvalid(String code) {
        return org.assertj.core.api.Assertions.catchThrowableOfType(
                () -> service.resolveLiveBootstrap(code), TeacherGitBootstrapInvalidException.class);
    }

    private TeacherGitBootstrapInvalidException catchBootstrapInvalid(String code) {
        return org.assertj.core.api.Assertions.catchThrowableOfType(() -> service.exchange(code),
                TeacherGitBootstrapInvalidException.class);
    }

    @Test
    void aCoTeacherOfTheCohortIssuesACredentialForHerself() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge(PROFESSOR_ID)));
        givenMembership(OTHER_PROFESSOR_ID, TeachingMembershipPort.TeachingRole.PROFESSOR);

        service.createBootstrap(CHALLENGE_ID, OTHER_PROFESSOR_ID, request("Laptop"));

        ArgumentCaptor<TeacherGitBootstrapEntity> saved = ArgumentCaptor.forClass(TeacherGitBootstrapEntity.class);
        verify(bootstraps).save(saved.capture());
        assertThat(saved.getValue().getOwnerUserId()).isEqualTo(OTHER_PROFESSOR_ID);
    }

    @Test
    void aReadOnlyTeacherCannotIssueOrRevokeACredential() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge(PROFESSOR_ID)));
        givenMembership(OTHER_PROFESSOR_ID, TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, OTHER_PROFESSOR_ID, request("Laptop")))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.revoke(CHALLENGE_ID, OTHER_PROFESSOR_ID, UUID.randomUUID()))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(bootstraps, never()).save(any());
        verify(authorizations, never()).save(any());
    }

    @Test
    void aCallerOutsideTheCohortGetsNotFoundForTheCredentialEndpoints() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge(PROFESSOR_ID)));

        assertThatThrownBy(() -> service.createBootstrap(CHALLENGE_ID, "stranger", request("Laptop")))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.listAuthorizations(CHALLENGE_ID, "stranger"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(bootstraps, never()).save(any());
    }

    @Test
    void resolveBindsTheCredentialToItsOwnerOnlyWhileTheOwnerCanEdit() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge(PROFESSOR_ID)));
        givenMembership(OTHER_PROFESSOR_ID, TeachingMembershipPort.TeachingRole.PROFESSOR);
        givenMembership("reader-1", TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);

        assertThat(service.resolve(CHALLENGE_ID, OTHER_PROFESSOR_ID)).hasValueSatisfying(access -> {
            assertThat(access.ownerUserId()).isEqualTo(OTHER_PROFESSOR_ID);
            assertThat(access.canonicalRepositoryUrl()).isEqualTo(REPOSITORY_URL);
        });
        assertThat(service.resolve(CHALLENGE_ID, "reader-1")).isEmpty();
    }

    private void givenMembership(String userId, TeachingMembershipPort.TeachingRole role) {
        when(membershipPort.teachingMembershipOf(COHORT, userId)).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, userId, role)));
    }

    private static PracticalChallengeEntity cohortChallenge(String creator) {
        return PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .userCreatorId(creator)
                .courseCohortId(COHORT)
                .repositoryUrl(REPOSITORY_URL)
                .provisioningStatus(ProvisioningStatus.READY)
                .build();
    }

    private static PracticalChallengeEntity challenge(String creator, String repositoryUrl,
            ProvisioningStatus status) {
        return PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .userCreatorId(creator)
                .repositoryUrl(repositoryUrl)
                .provisioningStatus(status)
                .build();
    }

    private static TeacherGitBootstrapEntity bootstrap(UUID id) {
        return bootstrap(id, null, NOW.plus(BOOTSTRAP_TTL));
    }

    private static TeacherGitBootstrapEntity bootstrap(UUID id, Instant consumedAt, Instant expiresAt) {
        return TeacherGitBootstrapEntity.builder()
                .id(id)
                .ownerUserId(PROFESSOR_ID)
                .challengeId(CHALLENGE_ID)
                .deviceLabel("Laptop")
                .repositoryUrl(REPOSITORY_URL)
                .bootstrapHash("hash")
                .createdAt(NOW.minusSeconds(30))
                .expiresAt(expiresAt)
                .consumedAt(consumedAt)
                .build();
    }

    private static TeacherGitAuthorizationEntity authorization(UUID id, String owner, String repositoryUrl,
            Instant expiresAt, Instant revokedAt) {
        return TeacherGitAuthorizationEntity.builder()
                .id(id)
                .ownerUserId(owner)
                .challengeId(CHALLENGE_ID)
                .deviceLabel("Laptop")
                .repositoryUrl(repositoryUrl)
                .tokenHash("hash")
                .createdAt(NOW.minusSeconds(60))
                .expiresAt(expiresAt)
                .revokedAt(revokedAt)
                .build();
    }

    private static TeacherGitBootstrapRequest request(String label) {
        TeacherGitBootstrapRequest request = new TeacherGitBootstrapRequest();
        request.setDeviceLabel(label);
        return request;
    }
}
