package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class AttemptSubmissionQueryServiceTest {
    private static final String SHA = "a".repeat(40);
    private static final String BASE = "b".repeat(40);
    private final AttemptSubmissionContextQuery query = mock(AttemptSubmissionContextQuery.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final GitProviderFactory factory = mock(GitProviderFactory.class);
    private final WorkspaceGitProperties properties = new WorkspaceGitProperties();
    private final GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org", "https://git.test");

    private AttemptSubmissionQueryService service() {
        properties.setMaxRetries(0);
        return new AttemptSubmissionQueryService(query, factory, properties, new WorkspaceRetryPolicy(properties));
    }

    private void context(boolean available) {
        context(available, BASE);
    }

    private void context(boolean available, String baseSha) {
        var metadata = new AttemptSubmissionResponse("attempt", "challenge", SHA, Instant.EPOCH,
                Instant.EPOCH.plusSeconds(30), 30_000L, available, "challenge");
        when(query.read("attempt", "owner", true, false)).thenReturn(
                new AttemptSubmissionContextQuery.Context(metadata, "org/repo", available ? config : null, baseSha));
        when(factory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
    }

    @Test
    void readsOnlyFrozenCommitAndFiltersUnsafePathsAndBinaryContent() {
        properties.setEditorRoot("template");
        context(true);
        when(provider.getSubmissionFiles(config, "org/repo", SHA)).thenReturn(List.of(
                new WorkspaceFile("template/Main.java", "class Main {}"),
                new WorkspaceFile("template/../private.txt", "private"),
                new WorkspaceFile("template/tests/Test.java", "hidden"),
                new WorkspaceFile("template/grading.yml", "hidden"),
                new WorkspaceFile("template/.env", "hidden"),
                new WorkspaceFile("template/id.key", "hidden"),
                new WorkspaceFile("template/binary.dat", "a\0b"),
                new WorkspaceFile("outside/Main.java", "outside")));
        var files = service().files("attempt", "owner", true, false);
        assertEquals(SHA, files.submittedSha());
        assertEquals(List.of(new WorkspaceFile("template/Main.java", "class Main {}")), files.files());
        verify(provider).getSubmissionFiles(config, "org/repo", SHA);
        verifyNoMoreInteractions(provider);
    }

    @Test
    void readsTheReviewFilesThroughTheReviewAuthorization() {
        properties.setEditorRoot("template");
        var metadata = new AttemptSubmissionResponse("attempt", "challenge", SHA, Instant.EPOCH,
                Instant.EPOCH.plusSeconds(30), 30_000L, true, "challenge");
        when(query.readForReview("attempt", "teacher")).thenReturn(
                new AttemptSubmissionContextQuery.Context(metadata, "org/repo", config, BASE));
        when(factory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(provider.getSubmissionFiles(config, "org/repo", SHA))
                .thenReturn(List.of(new WorkspaceFile("template/Main.java", "class Main {}")));

        var files = service().filesForReview("attempt", "teacher");

        assertEquals(SHA, files.submittedSha());
        assertEquals(List.of(new WorkspaceFile("template/Main.java", "class Main {}")), files.files());
        // The public review route has no gateway organization headers: it never takes the
        // request-scoped authorization path.
        verify(query).readForReview("attempt", "teacher");
        verify(query, never()).read("attempt", "teacher", false, false);
    }

    @Test
    void metadataNeverCallsGitAndProviderFailureDoesNotHideMetadata() {
        context(true);
        assertTrue(service().metadata("attempt", "owner", true, false).filesAvailable());
        verifyNoInteractions(provider);
        when(provider.getSubmissionFiles(config, "org/repo", SHA))
                .thenThrow(new ProviderClientException("https://private/token"));
        var failure = assertThrows(ProviderClientException.class,
                () -> service().files("attempt", "owner", true, false));
        assertFalse(failure.getMessage().contains("token"));
        assertEquals(SHA, service().metadata("attempt", "owner", true, false).submittedSha());
    }

    @Test
    void unavailableLegacyContextDoesNotCallGit() {
        context(false);
        assertThrows(WorkspaceNotConfiguredException.class, () -> service().files("attempt", "owner", true, false));
        verifyNoInteractions(provider);
    }

    @Test
    void missingSubmissionDoesNotReadHead() {
        when(query.read("attempt", "owner", true, false)).thenReturn(new AttemptSubmissionContextQuery.Context(
                new AttemptSubmissionResponse("attempt", "challenge", null, Instant.EPOCH, null, null, false, "challenge"),
                "org/repo", null, null));
        assertThrows(RepositoryConflictException.class, () -> service().files("attempt", "owner", true, false));
        verifyNoInteractions(provider, factory);
    }

    @Test
    void enforcesConfiguredLimits() {
        context(true);
        properties.setSubmissionMaxFileBytes(2);
        when(provider.getSubmissionFiles(config, "org/repo", SHA))
                .thenReturn(List.of(new WorkspaceFile("template/Main.java", "oversized")));
        assertThrows(SubmissionReviewTooLargeException.class, () -> service().files("attempt", "owner", true, false));
    }

    @Test
    void cumulativeLimitUsesUtf8BytesAndAcceptsTheExactBoundary() {
        context(true);
        properties.setSubmissionMaxTotalBytes(4);
        when(provider.getSubmissionFiles(config, "org/repo", SHA)).thenReturn(List.of(
                new WorkspaceFile("template/A.java", "é"), new WorkspaceFile("template/B.java", "é")));
        assertEquals(2, service().files("attempt", "owner", true, false).files().size());
        properties.setSubmissionMaxTotalBytes(3);
        assertThrows(SubmissionReviewTooLargeException.class, () -> service().files("attempt", "owner", true, false));
    }

    @Test
    void enforcesFileCountIndependentlyOfByteLimits() {
        context(true);
        properties.setSubmissionMaxFiles(1);
        when(provider.getSubmissionFiles(config, "org/repo", SHA)).thenReturn(List.of(
                new WorkspaceFile("template/A.java", "a"), new WorkspaceFile("template/B.java", "b")));
        assertThrows(SubmissionReviewTooLargeException.class, () -> service().files("attempt", "owner", true, false));
    }

    @Test
    void transientFailuresRemainSanitizedAndMetadataRemainsAvailable() {
        context(true);
        when(provider.getSubmissionFiles(config, "org/repo", SHA))
                .thenThrow(new ProviderTransientException("https://private/token"));
        var failure = assertThrows(ProviderTransientException.class,
                () -> service().files("attempt", "owner", true, false));
        assertEquals("The frozen submission files could not be loaded", failure.getMessage());
        assertTrue(service().metadata("attempt", "owner", true, false).filesAvailable());
    }

    @Test
    void missingFrozenCommitIsAConflictInsteadOfAnOutage() {
        context(true);
        when(provider.getSubmissionFiles(config, "org/repo", SHA))
                .thenThrow(new ProviderNotFoundException("https://private/token"));
        var failure = assertThrows(RepositoryConflictException.class,
                () -> service().files("attempt", "owner", true, false));
        assertEquals("The frozen submission is no longer available", failure.getMessage());
    }

    @Test
    void invalidFrozenReferenceDoesNotContactTheProvider() {
        when(query.read("attempt", "owner", true, false)).thenReturn(new AttemptSubmissionContextQuery.Context(
                new AttemptSubmissionResponse("attempt", "challenge", "main", Instant.EPOCH,
                        Instant.EPOCH, 0L, false, "challenge"), "org/repo", config, BASE));
        assertThrows(RepositoryConflictException.class, () -> service().files("attempt", "owner", true, false));
        verifyNoInteractions(provider, factory);
    }

    @Test
    void invalidBudgetConfigurationIsNotReportedAsAProviderOutage() {
        context(true);
        properties.setSubmissionMaxTotalBytes(0);
        when(provider.getSubmissionFiles(config, "org/repo", SHA)).thenReturn(List.of());
        var failure = assertThrows(WorkspaceNotConfiguredException.class,
                () -> service().files("attempt", "owner", true, false));
        assertEquals("The frozen submission reader is not configured", failure.getMessage());
    }

    @Test
    void datesAreNullableAndNegativeDurationsAreNotInvented() {
        assertNull(AttemptSubmissionContextQuery.elapsed(null, Instant.EPOCH));
        assertNull(AttemptSubmissionContextQuery.elapsed(Instant.EPOCH, null));
        assertNull(AttemptSubmissionContextQuery.elapsed(Instant.EPOCH.plusSeconds(1), Instant.EPOCH));
        assertEquals(0L, AttemptSubmissionContextQuery.elapsed(Instant.EPOCH, Instant.EPOCH));
        assertEquals(1000L, AttemptSubmissionContextQuery.elapsed(Instant.EPOCH, Instant.EPOCH.plusSeconds(1)));
    }

    @Test
    void closedCurrentAttemptResolvesButLegacyOrMalformedShaDoesNot() {
        CourseGitConfigPort configs = mock(CourseGitConfigPort.class);
        when(factory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(provider.supportsSubmissionRead()).thenReturn(true);
        var policy = new SubmissionReadPolicy(configs, factory, properties);
        var challenge = PracticalChallengeEntity.builder().id("challenge").build();
        var current = AttemptEntity.builder().id("attempt").practicalChallenge(challenge)
                .studentId("owner").studentLegajo("123").authorLogin("login").authorEmail("email")
                .courseCohortId("cohort").repositoryUrl("org/repo").submittedSha(SHA)
                .submissionDatetime(Instant.EPOCH).headSha("b".repeat(40)).build();
        when(configs.findByCohortId("cohort")).thenReturn(Optional.of(config));
        assertTrue(policy.configuration(current).isPresent());
        when(configs.findByCohortId("cohort")).thenThrow(new IllegalStateException("Courses unavailable"));
        assertTrue(policy.configuration(current).isEmpty());
        doReturn(Optional.of(config)).when(configs).findByCohortId("cohort");
        var legacy = AttemptEntity.builder().practicalChallenge(challenge).submittedSha(SHA)
                .submissionDatetime(Instant.EPOCH).build();
        assertTrue(policy.configuration(legacy).isEmpty());
        var invalid = AttemptEntity.builder().practicalChallenge(challenge).submittedSha("main")
                .submissionDatetime(Instant.EPOCH).build();
        assertTrue(policy.configuration(invalid).isEmpty());
        CorrectionQueryService access = mock(CorrectionQueryService.class);
        when(access.authorizedAttempt("attempt", "owner", true, false)).thenReturn(current);
        var snapshot = new AttemptSubmissionContextQuery(access, policy, mock(AttemptTemplateBindingJpaRepository.class),
                mock(ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository.class))
                .read("attempt", "owner", true, false);
        assertEquals(SHA, snapshot.metadata().submittedSha());
        assertTrue(snapshot.metadata().filesAvailable());
    }
}
