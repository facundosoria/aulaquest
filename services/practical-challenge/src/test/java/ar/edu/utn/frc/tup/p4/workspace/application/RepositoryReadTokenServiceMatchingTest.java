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
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.PreviewSnapshotAuthorizationQuery;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.net.URI;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** URL canonicalisation, provisioning and bounds rules that gate the repository read token. */
class RepositoryReadTokenServiceMatchingTest {

    private static final String DENIED = "not a registered resource";
    private static final String AMBIGUOUS = "more than one registered resource";
    private static final String COHORT = "cohort-1";
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String SHA = "a".repeat(40);
    private static final Instant EXPIRY = Instant.parse("2026-10-24T12:00:00Z");
    private static final String API = "https://api.github.com";

    private AttemptJpaRepository attempts;
    private PracticalChallengeJpaRepository challenges;
    private CourseGitConfigPort courseGitConfig;
    private OrganizationGitRepositoryConfigPort organizationConfig;
    private RepositoryReadTokenService service;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        challenges = mock(PracticalChallengeJpaRepository.class);
        AttemptRegradeRepository regrades = mock(AttemptRegradeRepository.class);
        courseGitConfig = mock(CourseGitConfigPort.class);
        organizationConfig = mock(OrganizationGitRepositoryConfigPort.class);
        PreviewSnapshotAuthorizationQuery previews = mock(PreviewSnapshotAuthorizationQuery.class);
        GitHubInstallationTokenProvider tokens = mock(GitHubInstallationTokenProvider.class);
        service = new RepositoryReadTokenService(attempts, challenges, Optional.of(regrades), courseGitConfig,
                Optional.of(organizationConfig), previews, tokens);
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class))).thenReturn(List.of());
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class))).thenReturn(List.of());
        when(regrades.findCohortIdsBySnapshotRepository(anyString())).thenReturn(List.of());
        when(previews.findCohortIdsBySnapshotRepository(anyString())).thenReturn(List.of());
        when(tokens.readOnlyScopedInstallationToken(any(GitCourseConfig.class), anyString(), anyString()))
                .thenReturn(new GitHubInstallationTokenProvider.ScopedToken("token", EXPIRY));
        when(tokens.readOnlyScopedInstallationToken(any(OrganizationGitRepositoryConfig.class), anyString(),
                anyString())).thenReturn(new GitHubInstallationTokenProvider.ScopedToken("token", EXPIRY));
    }

    // ---- repository name parsing -------------------------------------------------------------

    @Test
    void acceptsTheLongestOwnerAndRepositoryNamesAndTrimsTheInput() {
        String owner = "o".repeat(39);
        String name = "r".repeat(100);

        assertThatThrownBy(() -> service.mint("  " + owner + "/" + name + "  "))
                .isInstanceOf(GitHubTokenScopeException.class).hasMessageContaining(DENIED);
    }

    @Test
    void rejectsOwnerAndRepositoryNamesOneCharacterOverTheirLimits() {
        assertThatThrownBy(() -> service.mint("o".repeat(40) + "/repo"))
                .isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("owner/" + "r".repeat(101)))
                .isInstanceOf(InvalidWorkspacePathException.class);
    }

    @Test
    void rejectsNamesWithAnEmptyOwnerOrRepositoryOrInvalidCharacters() {
        assertThatThrownBy(() -> service.mint("/repo")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("owner/")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("ow ner/repo")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("owner/re$po")).isInstanceOf(InvalidWorkspacePathException.class);
        assertThatThrownBy(() -> service.mint("a/b/c")).isInstanceOf(InvalidWorkspacePathException.class);
    }

    // ---- candidate bound ----------------------------------------------------------------------

    @Test
    void acceptsExactlyTheMaximumNumberOfCandidatesAndRefusesOneMore() {
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(unrelatedAttempts(50));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);

        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(unrelatedAttempts(51));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(AMBIGUOUS);
    }

    @Test
    void appliesTheCandidateBoundToChallengesToo() {
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(unrelatedChallenges(50));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);

        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(unrelatedChallenges(51));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(AMBIGUOUS);
    }

    // ---- stored URL canonicalisation ---------------------------------------------------------

    @Test
    void mintsWhenTheStoredUrlDiffersOnlyByCaseAndByTheDefaultPort() {
        givenCohort(API);

        for (String stored : List.of("https://GitHub.com/ORG/Repo", "https://github.com:443/org/repo",
                "https://github.com/Org/REPO")) {
            when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                    .thenReturn(List.of(readyAttempt(stored, COHORT)));
            assertThat(service.mint("org/repo").token()).as(stored).isEqualTo("token");
        }
    }

    @Test
    void mintsForAnHttpOnlyEnterpriseHostWithItsDefaultPort() {
        givenCohort("http://git.example.test");
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("http://git.example.test:80/org/repo", COHORT)));

        assertThat(service.mint("org/repo").token()).isEqualTo("token");
    }

    @Test
    void mintsForAnExplicitNonDefaultPortOnlyWhenBothSidesAgree() {
        givenCohort("https://git.example.test:8443");
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("https://git.example.test:8443/org/repo", COHORT)));
        assertThat(service.mint("org/repo").token()).isEqualTo("token");

        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("https://git.example.test/org/repo", COHORT)));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
    }

    @Test
    void refusesAStoredUrlWhoseShapeIsNotAPlainOwnerSlashNameOverHttp() {
        givenCohort(API);

        for (String stored : List.of(
                "ftp://github.com/org/repo",
                "https://user@github.com/org/repo",
                "https://github.com/org/repo?ref=x",
                "https://github.com/org/repo#frag",
                "https://github.com/org/repo/",
                "https://github.com/org",
                "https://github.com/org/repo/extra",
                "https://github.com/or g/repo",
                "https://github.com/org/re$po",
                "http://github.com/org/repo",
                "https://github.com:8443/org/repo",
                "https:///org/repo",
                "not a url",
                "",
                "   ")) {
            when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                    .thenReturn(List.of(readyAttempt(stored, COHORT)));
            assertThatThrownBy(() -> service.mint("org/repo")).as(stored)
                    .isInstanceOf(GitHubTokenScopeException.class).hasMessageContaining(DENIED);
        }
    }

    @Test
    void refusesAStoredUrlThatIsNull() {
        givenCohort(API);
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt(null, COHORT)));

        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
    }

    @Test
    void ignoresACandidateOfAnotherRepositoryEvenWhenItsUrlIsValid() {
        givenCohort(API);
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("https://github.com/org/other", COHORT)));

        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
    }

    // ---- cohort configuration -----------------------------------------------------------------

    @Test
    void refusesAConfigurationThatIsNotGithubOrHasNoOrganizationOrAnUnusableBaseUrl() {
        GitProviderType other = Arrays.stream(GitProviderType.values())
                .filter(type -> type != GitProviderType.GITHUB).findFirst().orElse(null);
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("https://github.com/org/repo", COHORT)));

        List<GitCourseConfig> unusable = new java.util.ArrayList<>(List.of(
                new GitCourseConfig(GitProviderType.GITHUB, null, API, 1L),
                new GitCourseConfig(GitProviderType.GITHUB, "other-org", API, 1L),
                new GitCourseConfig(GitProviderType.GITHUB, "org", null, 1L),
                new GitCourseConfig(GitProviderType.GITHUB, "org", "  ", 1L),
                new GitCourseConfig(GitProviderType.GITHUB, "org", "ftp://api.github.com", 1L),
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https:///x", 1L)));
        if (other != null) {
            unusable.add(new GitCourseConfig(other, "org", API, 1L));
        }
        for (GitCourseConfig config : unusable) {
            when(courseGitConfig.findByCohortId(COHORT)).thenReturn(Optional.of(config));
            assertThatThrownBy(() -> service.mint("org/repo")).as(config.toString())
                    .isInstanceOf(GitHubTokenScopeException.class).hasMessageContaining(DENIED);
        }
    }

    @Test
    void matchesTheOrganisationIgnoringCase() {
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("https://github.com/org/repo", COHORT)));
        when(courseGitConfig.findByCohortId(COHORT))
                .thenReturn(Optional.of(new GitCourseConfig(GitProviderType.GITHUB, "ORG", API, 1L)));

        assertThat(service.mint("org/repo").token()).isEqualTo("token");
    }

    // ---- provisioning --------------------------------------------------------------------------

    @Test
    void refusesAnAttemptThatIsNotReadyOrLacksItsRepositoryOrCohort() {
        givenCohort(API);
        AttemptEntity pending = AttemptEntity.builder().id("a").repositoryUrl("https://github.com/org/repo")
                .courseCohortId(COHORT).provisioningStatus(ProvisioningStatus.FAILED).build();
        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(pending));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);

        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("https://github.com/org/repo", " ")));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);

        when(attempts.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(readyAttempt("https://github.com/org/repo", null)));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
    }

    @Test
    void refusesAChallengeThatLacksAnyOfItsProvisioningFacts() {
        when(organizationConfig.resolve(ORGANIZATION)).thenReturn(globalConfig("org"));
        String url = "https://github.com/org/repo";
        List<PracticalChallengeEntity> incomplete = List.of(
                challenge(url, ORGANIZATION, null, SHA, ProvisioningStatus.READY),
                challenge(url, ORGANIZATION, " ", SHA, ProvisioningStatus.READY),
                challenge(url, ORGANIZATION, SHA, null, ProvisioningStatus.READY),
                challenge(url, ORGANIZATION, SHA, " ", ProvisioningStatus.READY),
                challenge(url, ORGANIZATION, SHA, SHA, ProvisioningStatus.FAILED));

        for (PracticalChallengeEntity challenge : incomplete) {
            when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                    .thenReturn(List.of(challenge));
            assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
        }
    }

    @Test
    void refusesAChallengeWithoutAnOrganisation() {
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(challenge("https://github.com/org/repo", null, SHA, SHA,
                        ProvisioningStatus.READY)));

        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
    }

    @Test
    void refusesAChallengeWhoseStoredUrlIsInvalidEvenIfAnotherOneMatches() {
        when(organizationConfig.resolve(ORGANIZATION)).thenReturn(globalConfig("org"));
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(
                        challenge("https://github.com/org/repo", ORGANIZATION, SHA, SHA, ProvisioningStatus.READY),
                        challenge("ftp://github.com/org/repo", ORGANIZATION, SHA, SHA, ProvisioningStatus.READY)));

        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
    }

    @Test
    void mintsForAProvisionedChallengeOfAnOrganisationWithAMatchingConfiguration() {
        when(organizationConfig.resolve(ORGANIZATION)).thenReturn(globalConfig("ORG"));
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(challenge("https://github.com/org/repo", ORGANIZATION, SHA, SHA,
                        ProvisioningStatus.READY)));

        assertThatCode(() -> service.mint("org/repo")).doesNotThrowAnyException();
    }

    @Test
    void refusesAnOrganisationConfigurationThatIsForAnotherOrganisationOrAnotherHost() {
        when(challenges.findCandidatesByRepositoryFullName(anyString(), any(Pageable.class)))
                .thenReturn(List.of(challenge("https://github.com/org/repo", ORGANIZATION, SHA, SHA,
                        ProvisioningStatus.READY)));

        when(organizationConfig.resolve(ORGANIZATION)).thenReturn(globalConfig("other"));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);

        when(organizationConfig.resolve(ORGANIZATION)).thenReturn(new OrganizationGitRepositoryConfig(
                GitProviderType.GITHUB, "org", URI.create("https://git.other.test"), 1L));
        assertThatThrownBy(() -> service.mint("org/repo")).hasMessageContaining(DENIED);
    }

    // ---- helpers -------------------------------------------------------------------------------

    private void givenCohort(String baseUrl) {
        when(courseGitConfig.findByCohortId(COHORT))
                .thenReturn(Optional.of(new GitCourseConfig(GitProviderType.GITHUB, "org", baseUrl, 77L)));
    }

    private static OrganizationGitRepositoryConfig globalConfig(String organization) {
        return new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, organization, URI.create(API), 123L);
    }

    private static AttemptEntity readyAttempt(String repositoryUrl, String cohortId) {
        return AttemptEntity.builder().id("attempt-1").repositoryUrl(repositoryUrl).courseCohortId(cohortId)
                .provisioningStatus(ProvisioningStatus.READY).build();
    }

    private static PracticalChallengeEntity challenge(String url, UUID organization, String version,
            String sanitized, ProvisioningStatus status) {
        return PracticalChallengeEntity.builder().id("challenge-1").repositoryUrl(url).organizationId(organization)
                .versionCommitSha(version).sanitizedTemplateCommitSha(sanitized).provisioningStatus(status).build();
    }

    private static List<AttemptEntity> unrelatedAttempts(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> readyAttempt("https://github.com/org/unrelated-" + index, COHORT)).toList();
    }

    private static List<PracticalChallengeEntity> unrelatedChallenges(int count) {
        return IntStream.range(0, count).mapToObj(index -> challenge("https://github.com/org/unrelated-" + index,
                ORGANIZATION, SHA, SHA, ProvisioningStatus.READY)).toList();
    }
}
