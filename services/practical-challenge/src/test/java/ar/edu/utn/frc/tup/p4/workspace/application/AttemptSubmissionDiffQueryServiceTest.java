package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionDiff;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChangeStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AttemptSubmissionDiffQueryServiceTest {
    private static final String SHA = "a".repeat(40);
    private static final String BASE = "b".repeat(40);
    private final AttemptSubmissionContextQuery query = mock(AttemptSubmissionContextQuery.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final GitProviderFactory factory = mock(GitProviderFactory.class);
    private final WorkspaceGitProperties properties = new WorkspaceGitProperties();
    private final GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org", "https://git.test");

    private AttemptSubmissionDiffQueryService service() {
        properties.setMaxRetries(0);
        return new AttemptSubmissionDiffQueryService(query, factory, properties, new WorkspaceRetryPolicy(properties));
    }

    private void diffContext(boolean submitted, String submittedSha, String baseSha) {
        var metadata = new AttemptSubmissionResponse("attempt", "challenge", submittedSha, Instant.EPOCH,
                submitted ? Instant.EPOCH.plusSeconds(30) : null, 30_000L, true, "challenge");
        when(query.read("attempt", "owner", true, false)).thenReturn(
                new AttemptSubmissionContextQuery.Context(metadata, "org/repo", config, baseSha));
        when(factory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
    }

    @Test
    void diffForReviewReadsThroughTheReviewAuthorization() {
        var metadata = new AttemptSubmissionResponse("attempt", "challenge", SHA, Instant.EPOCH,
                Instant.EPOCH.plusSeconds(30), 30_000L, true, "challenge");
        when(query.readForReview("attempt", "teacher")).thenReturn(
                new AttemptSubmissionContextQuery.Context(metadata, "org/repo", config, SHA));

        var diff = service().diffForReview("attempt", "teacher");

        assertEquals(SHA, diff.baseSha());
        assertEquals(SHA, diff.submittedSha());
        verify(query).readForReview("attempt", "teacher");
        verify(query, never()).read("attempt", "teacher", false, false);
        verifyNoInteractions(provider);
    }

    @Test
    void diffWithoutFrozenSubmissionIsAConflictAndDoesNotReadGit() {
        diffContext(false, SHA, BASE);
        assertThrows(RepositoryConflictException.class, () -> service().diff("attempt", "owner", true, false));
        verifyNoInteractions(provider, factory);
    }

    @Test
    void diffWithoutBindingIsAConflictAndDoesNotReadGit() {
        diffContext(true, SHA, null);
        var failure = assertThrows(RepositoryConflictException.class,
                () -> service().diff("attempt", "owner", true, false));
        assertEquals("The attempt has no verified starting commit", failure.getMessage());
        verifyNoInteractions(provider, factory);
    }

    @Test
    void diffWithSameBaseAndHeadReturnsEmptyWithoutCallingTheProvider() {
        diffContext(true, SHA, SHA);
        var diff = service().diff("attempt", "owner", true, false);
        assertEquals(List.of(), diff.files());
        assertEquals(SHA, diff.baseSha());
        assertEquals(SHA, diff.submittedSha());
        assertFalse(diff.truncated());
        verifyNoInteractions(provider);
    }

    @Test
    void diffFiltersHiddenPathsAndKeepsTruncationAndNullPatches() {
        properties.setEditorRoot("template");
        diffContext(true, SHA, BASE);
        var changes = List.of(
                new SubmissionFileChange("template/Main.java", null, SubmissionFileChangeStatus.MODIFIED, 1, 1, "@@"),
                new SubmissionFileChange("template/Binary.png", null, SubmissionFileChangeStatus.ADDED, 0, 0, null),
                new SubmissionFileChange("template/tests/Test.java", null, SubmissionFileChangeStatus.ADDED, 1, 0, "+x"),
                new SubmissionFileChange("template/grading.yml", null, SubmissionFileChangeStatus.MODIFIED, 1, 0, "+x"));
        when(provider.compareSubmission(config, "org/repo", BASE, SHA))
                .thenReturn(new SubmissionDiff(changes, true));
        var diff = service().diff("attempt", "owner", true, false);
        assertEquals(List.of(changes.get(0), changes.get(1)), diff.files());
        assertTrue(diff.truncated());
        assertEquals("attempt", diff.attemptId());
        verify(provider).compareSubmission(config, "org/repo", BASE, SHA);
    }

    @Test
    void diffBudgetCountsOnlyNonNullPatches() {
        properties.setEditorRoot("template");
        properties.setSubmissionMaxTotalBytes(3);
        diffContext(true, SHA, BASE);
        when(provider.compareSubmission(config, "org/repo", BASE, SHA)).thenReturn(new SubmissionDiff(List.of(
                new SubmissionFileChange("template/A.java", null, SubmissionFileChangeStatus.ADDED, 1, 0, "abc"),
                new SubmissionFileChange("template/B.png", null, SubmissionFileChangeStatus.ADDED, 0, 0, null)), false));
        assertEquals(2, service().diff("attempt", "owner", true, false).files().size());
        properties.setSubmissionMaxTotalBytes(2);
        assertThrows(SubmissionReviewTooLargeException.class, () -> service().diff("attempt", "owner", true, false));
    }

    @Test
    void diffProviderNotFoundIsAConflictLikeFiles() {
        diffContext(true, SHA, BASE);
        when(provider.compareSubmission(config, "org/repo", BASE, SHA))
                .thenThrow(new ProviderNotFoundException("https://private/token"));
        var failure = assertThrows(RepositoryConflictException.class,
                () -> service().diff("attempt", "owner", true, false));
        assertEquals("The frozen submission is no longer available", failure.getMessage());
    }
    @Test
    void comparesBackendAndFrontendUnderOneUtf8Budget() {
        diffContext(true, SHA, BASE);
        var changes = List.of(
                new SubmissionFileChange("src/main/java/Main.java", null,
                        SubmissionFileChangeStatus.MODIFIED, 1, 0, "+a"),
                new SubmissionFileChange("frontend/src/app.ts", "frontend/src/old.ts",
                        SubmissionFileChangeStatus.RENAMED, 1, 0, "+é"),
                new SubmissionFileChange("frontend/.env", null,
                        SubmissionFileChangeStatus.ADDED, 1, 0, "secret"),
                new SubmissionFileChange("frontend/tests/app.ts", null,
                        SubmissionFileChangeStatus.ADDED, 1, 0, "+t"));
        when(provider.compareSubmission(config, "org/repo", BASE, SHA))
                .thenReturn(new SubmissionDiff(changes, false));
        properties.setSubmissionMaxFiles(2);
        properties.setSubmissionMaxFileBytes(3);
        properties.setSubmissionMaxTotalBytes(5);
        assertEquals(changes.subList(0, 2), service().diff("attempt", "owner", true, false).files());
        properties.setSubmissionMaxTotalBytes(4);
        assertThrows(SubmissionReviewTooLargeException.class, () -> service().diff("attempt", "owner", true, false));
        properties.setSubmissionMaxTotalBytes(5);
        properties.setSubmissionMaxFileBytes(2);
        assertThrows(SubmissionReviewTooLargeException.class, () -> service().diff("attempt", "owner", true, false));
    }

    @Test
    void nullPatchesStillConsumeTheDiffFileLimit() {
        diffContext(true, SHA, BASE);
        var changes = List.of(
                new SubmissionFileChange("src/main/java/Main.java", null,
                        SubmissionFileChangeStatus.MODIFIED, 1, 0, "+a"),
                new SubmissionFileChange("frontend/image.png", null,
                        SubmissionFileChangeStatus.ADDED, 0, 0, null));
        when(provider.compareSubmission(config, "org/repo", BASE, SHA))
                .thenReturn(new SubmissionDiff(changes, false));
        properties.setSubmissionMaxFiles(2);
        assertEquals(changes, service().diff("attempt", "owner", true, false).files());
        properties.setSubmissionMaxFiles(1);
        assertThrows(SubmissionReviewTooLargeException.class, () -> service().diff("attempt", "owner", true, false));
    }
}
