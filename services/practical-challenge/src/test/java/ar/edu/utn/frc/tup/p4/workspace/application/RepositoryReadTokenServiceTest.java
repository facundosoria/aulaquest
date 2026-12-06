package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubTokenScopeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.PreviewSnapshotAuthorizationQuery;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Authorization and minting policy of the persisted-resource read token. */
class RepositoryReadTokenServiceTest {

    private static final String OWNER = "Cohort-Org";
    private static final String REPOSITORY = "attempt-repo";
    private static final String FULL_NAME = OWNER + "/" + REPOSITORY;
    private static final String API_BASE = "https://api.github.com";
    private static final String GLOBAL_OWNER = "Global-Org";
    private static final String GLOBAL_REPOSITORY = "template-repo";
    private static final String GLOBAL_FULL_NAME = GLOBAL_OWNER + "/" + GLOBAL_REPOSITORY;
    private static final String ATTEMPT_URL = "https://github.com/" + FULL_NAME;
    private static final String GLOBAL_URL = "https://github.com/" + GLOBAL_FULL_NAME;
    private static final String COHORT = "cohort-1";
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String SHA = "a".repeat(40);
    private static final Instant EXPIRY = Instant.parse("2026-10-24T12:00:00Z");

    private AttemptJpaRepository attempts;
    private PracticalChallengeJpaRepository challenges;
    private AttemptRegradeRepository regrades;
    private CourseGitConfigPort courseGitConfig;
    private OrganizationGitRepositoryConfigPort organizationGitRepositoryConfig;
    private PreviewSnapshotAuthorizationQuery previewSnapshots;
    private GitHubInstallationTokenProvider tokenProvider;
    private RepositoryReadTokenService service;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        challenges = mock(PracticalChallengeJpaRepository.class);
        regrades = mock(AttemptRegradeRepository.class);
        courseGitConfig = mock(CourseGitConfigPort.class);
        organizationGitRepositoryConfig = mock(OrganizationGitRepositoryConfigPort.class);
        previewSnapshots = mock(PreviewSnapshotAuthorizationQuery.class);
        tokenProvider = mock(GitHubInstallationTokenProvider.class);
        service = new RepositoryReadTokenService(attempts, challenges, Optional.of(regrades),
                courseGitConfig, Optional.of(organizationGitRepositoryConfig), previewSnapshots, tokenProvider);
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class))).thenReturn(List.of());
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class))).thenReturn(List.of());
        when(regrades.findCohortIdsBySnapshotRepository(anyString())).thenReturn(List.of());
        when(previewSnapshots.findCohortIdsBySnapshotRepository(anyString())).thenReturn(List.of());
        when(tokenProvider.readOnlyScopedInstallationToken(any(GitCourseConfig.class), anyString(), anyString()))
                .thenReturn(new GitHubInstallationTokenProvider.ScopedToken("token", EXPIRY));
        when(tokenProvider.readOnlyScopedInstallationToken(any(OrganizationGitRepositoryConfig.class), anyString(),
                anyString())).thenReturn(new GitHubInstallationTokenProvider.ScopedToken("token", EXPIRY));
    }

    @Test
    void mintsForAProvisionedAttemptWithItsOwnCohortConfiguration() {
        GitCourseConfig config = cohortConfig(OWNER);
        givenAttempt(readyAttempt(ATTEMPT_URL, COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(config));

        GitHubInstallationTokenProvider.ScopedToken token = service.mint(FULL_NAME);

        assertThat(token.token()).isEqualTo("token");
        verify(tokenProvider).readOnlyScopedInstallationToken(config, OWNER, REPOSITORY);
    }

    @Test
    void mintsForAProvisionedGlobalTemplate() {
        OrganizationGitRepositoryConfig config = globalConfig(GLOBAL_OWNER);
        givenChallenge(readyChallenge(GLOBAL_URL));
        when(organizationGitRepositoryConfig.resolve(ORGANIZATION)).thenReturn(config);

        GitHubInstallationTokenProvider.ScopedToken token = service.mint(GLOBAL_FULL_NAME);

        assertThat(token.expiresAt()).isEqualTo(EXPIRY);
        verify(tokenProvider).readOnlyScopedInstallationToken(config, GLOBAL_OWNER, GLOBAL_REPOSITORY);
    }

    @Test
    void mintsWhenAllPersistedRegradeCohortsAgreeOnTheSameConfiguration() {
        GitCourseConfig config = cohortConfig(OWNER);
        when(regrades.findCohortIdsBySnapshotRepository(FULL_NAME)).thenReturn(List.of(COHORT, "cohort-2"));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(config));
        when(courseGitConfig.findByCohortId("cohort-2")).thenReturn(Optional.of(config));

        service.mint(FULL_NAME);

        verify(tokenProvider).readOnlyScopedInstallationToken(config, OWNER, REPOSITORY);
    }

    @Test
    void rejectsAnUnknownRepository() {
        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAnAttemptThatIsNotReady() {
        givenAttempt(AttemptEntity.builder().id("attempt-1").repositoryUrl(ATTEMPT_URL)
                .courseCohortId(COHORT).provisioningStatus(ProvisioningStatus.FAILED).build());

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAnAttemptWithoutACohort() {
        givenAttempt(AttemptEntity.builder().id("attempt-1").repositoryUrl(ATTEMPT_URL)
                .provisioningStatus(ProvisioningStatus.READY).build());

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(courseGitConfig);
    }

    @Test
    void rejectsAnOwnerSpoofAgainstTheStoredRepository() {
        givenAttempt(readyAttempt("https://github.com/Other-Org/" + REPOSITORY, COHORT));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAStoredHostThatDoesNotMatchTheTrustedConfiguration() {
        givenAttempt(readyAttempt("https://evil.example/" + FULL_NAME, COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(cohortConfig(OWNER)));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verify(tokenProvider, never()).readOnlyScopedInstallationToken(any(GitCourseConfig.class), anyString(),
                anyString());
    }

    @Test
    void rejectsACohortConfigurationForAnotherOrganization() {
        givenAttempt(readyAttempt("https://github.com/" + FULL_NAME, COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(cohortConfig("Other-Org")));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAnUnknownOrDisabledCohort() {
        givenAttempt(readyAttempt(ATTEMPT_URL, COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
    }

    @Test
    void rejectsACohortConfigurationFailureWithoutLeakingIt() {
        givenAttempt(readyAttempt(ATTEMPT_URL, COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenThrow(new IllegalStateException("peer unavailable"));

        assertThatThrownBy(() -> service.mint(FULL_NAME))
                .isInstanceOf(GitHubTokenScopeException.class)
                .hasMessageNotContaining("peer unavailable");
    }

    @Test
    void rejectsAChallengeWhenTheGlobalIntegrationIsAbsent() {
        service = new RepositoryReadTokenService(attempts, challenges, Optional.of(regrades),
                courseGitConfig, Optional.empty(), previewSnapshots, tokenProvider);
        givenChallenge(readyChallenge(GLOBAL_URL));

        assertThatThrownBy(() -> service.mint(GLOBAL_FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
    }

    @Test
    void rejectsAChallengeWhenTheGlobalIntegrationIsNotOperable() {
        givenChallenge(readyChallenge(GLOBAL_URL));
        when(organizationGitRepositoryConfig.resolve(ORGANIZATION))
                .thenThrow(new OrganizationGitRepositoryNotConfiguredException("not configured"));

        assertThatThrownBy(() -> service.mint(GLOBAL_FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
    }

    @Test
    void reportsAnUnavailableGlobalIntegrationAsTransient() {
        givenChallenge(readyChallenge(GLOBAL_URL));
        when(organizationGitRepositoryConfig.resolve(ORGANIZATION))
                .thenThrow(new OrganizationGitRepositoryUnavailableException("unavailable"));

        assertThatThrownBy(() -> service.mint(GLOBAL_FULL_NAME)).isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void rejectsAChallengeWithoutAProviderCertifiedTemplate() {
        givenChallenge(PracticalChallengeEntity.builder().id("challenge-1")
                .repositoryUrl("https://github.com/" + GLOBAL_FULL_NAME)
                .versionCommitSha(SHA).provisioningStatus(ProvisioningStatus.READY).build());

        assertThatThrownBy(() -> service.mint(GLOBAL_FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(organizationGitRepositoryConfig);
    }

    @Test
    void rejectsAGlobalTemplateFromAnotherOrganization() {
        givenChallenge(readyChallenge(GLOBAL_URL));
        when(organizationGitRepositoryConfig.resolve(ORGANIZATION)).thenReturn(globalConfig("Other-Org"));

        assertThatThrownBy(() -> service.mint(GLOBAL_FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAnAttemptAndATemplateThatBothClaimTheSameRepository() {
        givenAttempt(readyAttempt(ATTEMPT_URL, COHORT));
        givenChallenge(readyChallenge(ATTEMPT_URL));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(cohortConfig(OWNER)));
        when(organizationGitRepositoryConfig.resolve(ORGANIZATION)).thenReturn(globalConfig(OWNER));

        assertThatThrownBy(() -> service.mint(FULL_NAME))
                .isInstanceOf(GitHubTokenScopeException.class)
                .hasMessageContaining("more than one");
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsTwoAttemptsThatClaimTheSameRepository() {
        givenAttempt(readyAttempt(ATTEMPT_URL, COHORT), readyAttempt(ATTEMPT_URL, "cohort-2"));
        when(courseGitConfig.findByCohortId(anyString())).thenReturn(Optional.of(cohortConfig(OWNER)));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsTemplatesOfDifferentOrganizationsThatClaimTheSameRepository() {
        PracticalChallengeEntity otherOrganization = PracticalChallengeEntity.builder().id("challenge-2")
                .organizationId(UUID.fromString("22222222-2222-2222-2222-222222222222"))
                .repositoryUrl(GLOBAL_URL).versionCommitSha(SHA).sanitizedTemplateCommitSha(SHA)
                .provisioningStatus(ProvisioningStatus.READY).build();
        givenChallenge(readyChallenge(GLOBAL_URL), otherOrganization);

        assertThatThrownBy(() -> service.mint(GLOBAL_FULL_NAME))
                .isInstanceOf(GitHubTokenScopeException.class)
                .hasMessageContaining("more than one");
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsMoreCandidatesThanTheBound() {
        List<AttemptEntity> candidates = java.util.stream.IntStream.range(0, 51)
                .mapToObj(index -> readyAttempt(ATTEMPT_URL, "cohort-" + index)).toList();
        givenAttempt(candidates.toArray(AttemptEntity[]::new));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsRegradeCohortsThatDisagreeOnTheTrustedConfiguration() {
        when(regrades.findCohortIdsBySnapshotRepository(FULL_NAME)).thenReturn(List.of(COHORT, "cohort-2"));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(cohortConfig(OWNER)));
        when(courseGitConfig.findByCohortId("cohort-2"))
                .thenReturn(Optional.of(cohortConfig("Other-Org")));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsALegacyRegradeCohortWithoutACohortIdentifier() {
        when(regrades.findCohortIdsBySnapshotRepository(FULL_NAME))
                .thenReturn(java.util.Collections.<String>singletonList(null));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsARegradeSnapshotThatAlsoMatchesAnAttemptRepository() {
        givenAttempt(readyAttempt(ATTEMPT_URL, COHORT));
        when(regrades.findCohortIdsBySnapshotRepository(FULL_NAME)).thenReturn(List.of(COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(cohortConfig(OWNER)));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void mintsForAProvisionedPreviewSnapshotWhenItsCohortsAgree() {
        GitCourseConfig config = cohortConfig(OWNER);
        when(previewSnapshots.findCohortIdsBySnapshotRepository(FULL_NAME)).thenReturn(List.of(COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(config));

        service.mint(FULL_NAME);

        verify(tokenProvider).readOnlyScopedInstallationToken(config, OWNER, REPOSITORY);
    }

    @Test
    void mergesPreviewAndRegradeCohortsForTheSameSnapshotRepository() {
        GitCourseConfig config = cohortConfig(OWNER);
        when(previewSnapshots.findCohortIdsBySnapshotRepository(FULL_NAME)).thenReturn(List.of(COHORT));
        when(regrades.findCohortIdsBySnapshotRepository(FULL_NAME)).thenReturn(List.of("cohort-2"));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(config));
        when(courseGitConfig.findByCohortId("cohort-2")).thenReturn(Optional.of(config));

        service.mint(FULL_NAME);

        verify(tokenProvider).readOnlyScopedInstallationToken(config, OWNER, REPOSITORY);
    }

    @Test
    void rejectsPreviewSnapshotCohortsThatDisagree() {
        when(previewSnapshots.findCohortIdsBySnapshotRepository(FULL_NAME))
                .thenReturn(List.of(COHORT, "cohort-2"));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(cohortConfig(OWNER)));
        when(courseGitConfig.findByCohortId("cohort-2"))
                .thenReturn(Optional.of(cohortConfig("Other-Org")));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAPreviewSnapshotThatAlsoMatchesAnAttemptRepository() {
        givenAttempt(readyAttempt(ATTEMPT_URL, COHORT));
        when(previewSnapshots.findCohortIdsBySnapshotRepository(FULL_NAME)).thenReturn(List.of(COHORT));
        when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(cohortConfig(OWNER)));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAPreviewSnapshotWithALegacyNullCohort() {
        when(previewSnapshots.findCohortIdsBySnapshotRepository(FULL_NAME))
                .thenReturn(java.util.Collections.<String>singletonList(null));

        assertThatThrownBy(() -> service.mint(FULL_NAME)).isInstanceOf(GitHubTokenScopeException.class);
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void escapesTheUnderscoreWildcardInTheCandidatePattern() {
        assertThatThrownBy(() -> service.mint("Cohort_Org/repo_name"))
                .isInstanceOf(GitHubTokenScopeException.class);

        verify(attempts).findCandidatesByRepositoryFullName(
                eq("%/cohort!_org/repo!_name"), any(Pageable.class));
    }

    @Test
    void rejectsMalformedRepositoryNames() {
        assertThatThrownBy(() -> service.mint(null)).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("no-separator")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("org/")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("org/repo/extra")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("org/repo name")).isInstanceOf(InvalidWorkspacePathException.class);
        verifyNoInteractions(attempts, challenges, regrades, previewSnapshots, tokenProvider);
    }

    private void givenAttempt(AttemptEntity... candidates) {
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(candidates));
    }

    private void givenChallenge(PracticalChallengeEntity... candidates) {
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(candidates));
    }

    private static AttemptEntity readyAttempt(String repositoryUrl, String cohortId) {
        return AttemptEntity.builder().id("attempt-1").repositoryUrl(repositoryUrl)
                .courseCohortId(cohortId).provisioningStatus(ProvisioningStatus.READY).build();
    }

    private static PracticalChallengeEntity readyChallenge(String repositoryUrl) {
        return PracticalChallengeEntity.builder().id("challenge-1").repositoryUrl(repositoryUrl)
                .organizationId(ORGANIZATION)
                .versionCommitSha(SHA).sanitizedTemplateCommitSha(SHA)
                .provisioningStatus(ProvisioningStatus.READY).build();
    }

    private static GitCourseConfig cohortConfig(String organization) {
        return new GitCourseConfig(GitProviderType.GITHUB, organization, API_BASE, 77L);
    }

    private static OrganizationGitRepositoryConfig globalConfig(String organization) {
        return new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, organization, URI.create(API_BASE), 123L);
    }
}
