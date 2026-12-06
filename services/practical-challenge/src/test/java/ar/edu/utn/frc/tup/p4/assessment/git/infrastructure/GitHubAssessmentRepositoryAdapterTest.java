package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Resolves the trusted upstream of an attempt: attempt row, cohort config and server-side token (GIT-002). */
class GitHubAssessmentRepositoryAdapterTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String CHALLENGE_ID = "ch-1";
    private static final String LEGAJO = "12345";
    private static final String COHORT_ID = "cohort-1";
    private static final String TEMPLATE_SLUG = "add-two-numbers-professor";
    private static final String REPOSITORY_NAME = TEMPLATE_SLUG + "-" + LEGAJO + "-1";
    private static final String REPOSITORY_URL = "https://github.com/Acme/" + REPOSITORY_NAME + ".git";
    private static final String TOKEN = "installation-token-secret";

    private AttemptJpaRepository attempts;
    private CourseGitConfigPort courseGitConfig;
    private GitHubInstallationTokenProvider tokenProvider;
    private AttemptTemplateBindingJpaRepository bindings;
    private GitHubAssessmentRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        courseGitConfig = mock(CourseGitConfigPort.class);
        tokenProvider = mock(GitHubInstallationTokenProvider.class);
        bindings = mock(AttemptTemplateBindingJpaRepository.class);
        when(bindings.existsById(ATTEMPT_ID)).thenReturn(true);
        adapter = new GitHubAssessmentRepositoryAdapter(attempts, bindings, courseGitConfig, tokenProvider,
                new AssessmentGitProperties("https://github.com/", Duration.ofSeconds(60), 1024, 4096,
                        Duration.ofSeconds(2), Duration.ofSeconds(120)));
        when(courseGitConfig.findByCohortId(COHORT_ID)).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "Acme", "https://github.com")));
        when(tokenProvider.scopedInstallationToken(any(), eq("Acme"), eq(REPOSITORY_NAME))).thenReturn(TOKEN);
    }

    @Test
    void resolvesTheUpstreamRepositoryAndItsBasicCredential() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(validAttempt()));

        GitUpstreamRepository upstream = adapter.resolve(ATTEMPT_ID).orElseThrow();

        assertThat(upstream.gitUrl()).isEqualTo("https://github.com/Acme/" + REPOSITORY_NAME + ".git");
        String expected = "Basic " + Base64.getEncoder()
                .encodeToString(("x-access-token:" + TOKEN).getBytes(StandardCharsets.UTF_8));
        assertThat(upstream.authorization()).isEqualTo(expected);
        assertThat(upstream.toString()).doesNotContain(TOKEN).doesNotContain("github.com");
    }

    @Test
    void trimsTrailingSlashesFromTheUpstreamBase() {
        adapter = new GitHubAssessmentRepositoryAdapter(attempts, bindings, courseGitConfig, tokenProvider,
                new AssessmentGitProperties("https://github.com///", Duration.ofSeconds(60), 1024, 4096,
                        Duration.ofSeconds(2), Duration.ofSeconds(120)));
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(validAttempt()));

        GitUpstreamRepository upstream = adapter.resolve(ATTEMPT_ID).orElseThrow();

        assertThat(upstream.gitUrl()).isEqualTo("https://github.com/Acme/" + REPOSITORY_NAME + ".git");
    }

    @Test
    void refusesAReadyAttemptWhoseWorkspaceHasNoVerifiedTemplateBinding() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(validAttempt()));
        when(bindings.existsById(ATTEMPT_ID)).thenReturn(false);

        assertFailure(GitProxyFailure.ATTEMPT_NOT_ACTIVE);
        org.mockito.Mockito.verifyNoInteractions(tokenProvider);
    }

    @Test
    void failsWhenTheAttemptIsUnknown() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertFailure(GitProxyFailure.ATTEMPT_NOT_ACTIVE);
    }

    @Test
    void failsWhenTheAttemptHasNoRepositoryUrl() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                attemptBuilder().repositoryUrl(null).build()));

        assertFailure(GitProxyFailure.NOT_CONFIGURED);
    }

    @Test
    void failsWhenTheAttemptMissesItsIdentity() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                attemptBuilder().studentId("  ").build()));

        assertFailure(GitProxyFailure.ATTEMPT_NOT_ACTIVE);
    }

    @Test
    void failsWhenTheAttemptIsAlreadySubmitted() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                attemptBuilder().submissionDatetime(Instant.parse("2026-10-05T12:00:00Z")).build()));

        assertFailure(GitProxyFailure.ATTEMPT_NOT_ACTIVE);
    }

    @Test
    void failsWhenTheRepositoryIsNotTheIsolatedAttemptRepository() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                attemptBuilder().repositoryUrl("https://github.com/Acme/another-repo.git").build()));

        assertFailure(GitProxyFailure.ATTEMPT_NOT_ACTIVE);
    }

    @Test
    void failsWhenThePersistedAttemptNameDivergesFromItsReservation() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                attemptBuilder().repositoryName("another-readable-name").build()));

        assertFailure(GitProxyFailure.ATTEMPT_NOT_ACTIVE);
    }

    @Test
    void failsWhenTheRepositoryUrlCannotBeParsed() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                attemptBuilder().repositoryUrl("not-a-repository").build()));

        assertFailure(GitProxyFailure.ATTEMPT_NOT_ACTIVE);
    }

    @Test
    void failsWhenTheAttemptHasNoCohort() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                attemptBuilder().courseCohortId("  ").build()));

        assertFailure(GitProxyFailure.NOT_CONFIGURED);
    }

    @Test
    void failsWhenTheCohortConfigurationIsUnknown() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(validAttempt()));
        when(courseGitConfig.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        assertFailure(GitProxyFailure.NOT_CONFIGURED);
    }

    @Test
    void mapsAnUnconfiguredCredentialToNotConfigured() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(validAttempt()));
        when(tokenProvider.scopedInstallationToken(any(), any(), any()))
                .thenThrow(new WorkspaceNotConfiguredException("missing"));

        assertFailure(GitProxyFailure.NOT_CONFIGURED);
    }

    @Test
    void mapsAnUnreachableProviderToAnUpstreamError() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(validAttempt()));
        when(tokenProvider.scopedInstallationToken(any(), any(), any()))
                .thenThrow(new IllegalStateException("provider down"));

        assertFailure(GitProxyFailure.UPSTREAM_ERROR);
    }

    private void assertFailure(GitProxyFailure expected) {
        assertThatThrownBy(() -> adapter.resolve(ATTEMPT_ID)).isInstanceOf(GitProxyException.class)
                .extracting(failure -> ((GitProxyException) failure).failure()).isEqualTo(expected);
    }

    private AttemptEntity validAttempt() {
        return attemptBuilder().build();
    }

    private AttemptEntity.AttemptEntityBuilder attemptBuilder() {
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                        .repositorySlug(TEMPLATE_SLUG).build())
                .repositoryUrl(REPOSITORY_URL)
                .repositoryName(REPOSITORY_NAME)
                .attemptOrdinal(1)
                .authorLogin("student-login")
                .authorEmail("student@example.com")
                .studentId("student-1")
                .studentLegajo(LEGAJO)
                .courseCohortId(COHORT_ID)
                .creationDatetime(Instant.parse("2026-10-05T11:00:00Z"));
    }
}
