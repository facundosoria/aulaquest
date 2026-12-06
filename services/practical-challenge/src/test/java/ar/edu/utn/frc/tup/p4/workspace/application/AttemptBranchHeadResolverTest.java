package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SES-015: the head of the delivery branch is read from the provider, not from the cached head. */
class AttemptBranchHeadResolverTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String REPOSITORY = "https://git.test/org/student-repository";
    private static final GitCourseConfig COURSE_CONFIG = new GitCourseConfig(GitProviderType.GITHUB, "org",
            "https://api.github.com");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final CourseGitConfigPort courseConfigs = mock(CourseGitConfigPort.class);
    private final GitProviderFactory providers = mock(GitProviderFactory.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final AttemptBranchHeadResolver resolver = new AttemptBranchHeadResolver(attempts, courseConfigs,
            providers, new WorkspaceRetryPolicy(1, millis -> { }, () -> 0L));

    @BeforeEach
    void setUp() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .courseId("course-1").build();
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).practicalChallenge(challenge)
                .courseCohortId("cohort-1").repositoryUrl(REPOSITORY).headSha("cached-sha").build();
        when(attempts.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(courseConfigs.findByCohortId("cohort-1")).thenReturn(Optional.of(COURSE_CONFIG));
        when(providers.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
    }

    @Test
    void itReturnsTheNewestCommitOfMainAndNeverTheCachedHead() {
        when(provider.getCommitHistory(COURSE_CONFIG, REPOSITORY, "main", 1)).thenReturn(List.of(
                new CommitSummary("provider-sha", "msg", "author", Instant.parse("2026-10-09T10:00:00Z"))));

        assertThat(resolver.resolveHead(ATTEMPT_ID)).contains("provider-sha");
        verify(provider).getCommitHistory(eq(COURSE_CONFIG), eq(REPOSITORY), eq("main"), eq(1));
    }

    @Test
    void anEmptyBranchHasNoHead() {
        when(provider.getCommitHistory(any(), any(), any(), eq(1))).thenReturn(List.of());

        assertThat(resolver.resolveHead(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void aProviderFailurePropagatesSoTheCallerCanFallBack() {
        when(provider.getCommitHistory(any(), any(), any(), eq(1)))
                .thenThrow(new ProviderTransientException("provider down"));

        assertThatThrownBy(() -> resolver.resolveHead(ATTEMPT_ID)).isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void anUnknownAttemptIsNotFound() {
        when(attempts.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolver.resolveHead("missing")).isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void anUnconfiguredWorkspaceIsReported() {
        when(courseConfigs.findByCohortId("cohort-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolver.resolveHead(ATTEMPT_ID)).isInstanceOf(WorkspaceNotConfiguredException.class);
    }
}
