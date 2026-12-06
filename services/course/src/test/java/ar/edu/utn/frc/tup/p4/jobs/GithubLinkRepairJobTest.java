package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.services.content.GithubLinkRepairService;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySelection;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySnapshot;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySnapshotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Covers the bounded, dry-run-safe repair of historical GitHub content. */
class GithubLinkRepairJobTest {

    private static final String CUTOFF = "2026-10-01T00:00:00";

    private CourseContentRepository contents;

    private RepositorySnapshotService repositories;

    private GithubLinkRepairService repairService;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        contents = mock(CourseContentRepository.class);
        repositories = mock(RepositorySnapshotService.class);
        repairService = mock(GithubLinkRepairService.class);
        cohort = new CourseCohort();
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        when(contents.findRepositoriesForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of());
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of());
    }

    @Test
    void aMissingCutoffProcessesNothing() {
        new GithubLinkRepairJob(contents, repositories, repairService, false, "").repair();

        verifyNoInteractions(repositories, repairService);
        verify(contents, never()).findRepositoriesForRepair(any(), anyInt(), any());
    }

    @Test
    void anInvalidCutoffProcessesNothing() {
        new GithubLinkRepairJob(contents, repositories, repairService, false, "not-a-date").repair();

        verifyNoInteractions(repositories, repairService);
        verify(contents, never()).findGithubLinksForRepair(any(), anyInt(), any());
    }

    @Test
    void aDryRunListsCandidatesWithoutCallingGithubOrWriting() {
        CourseContent link = link("https://github.com/utn/tp");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(link));

        new GithubLinkRepairJob(contents, repositories, repairService, true, CUTOFF).repair();

        verifyNoInteractions(repositories);
        verify(repairService, never()).convert(any(), any());
        verify(repairService, never()).markHandled(any());
        verify(repairService, never()).recordFailure(any(), any());
    }

    @Test
    void aDryRunReadsEveryPageOfTheBacklog() {
        List<CourseContent> firstPage = new java.util.ArrayList<>();
        for (int index = 0; index < 100; index++) {
            firstPage.add(link("https://github.com/utn/tp-" + index));
        }
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(firstPage, List.of());

        new GithubLinkRepairJob(contents, repositories, repairService, true, CUTOFF).repair();

        verify(contents, org.mockito.Mockito.times(2))
                .findGithubLinksForRepair(any(), anyInt(), any(Pageable.class));
        verifyNoInteractions(repairService);
    }

    @Test
    void convertsLinksAndRepublishesStrandedRepositories() {
        CourseContent link = link("https://github.com/utn/tp");
        CourseContent repository = repository();
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(link));
        when(contents.findRepositoriesForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(repository));
        when(repositories.resolve(eq(link.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenReturn(snapshot());

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).republishPending(repository.getId());
        verify(repairService).convert(eq(link.getId()), any(RepositorySnapshot.class));
    }

    @Test
    void aFailureIsRecordedAndTheRestOfTheBatchContinues() {
        CourseContent broken = link("https://github.com/utn/broken");
        CourseContent working = link("https://github.com/utn/working");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(broken, working));
        when(repositories.resolve(eq(broken.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenThrow(new IllegalStateException("GitHub down"));
        when(repositories.resolve(eq(working.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenReturn(snapshot());

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).recordFailure(eq(broken.getId()), any(IllegalStateException.class));
        verify(repairService).convert(eq(working.getId()), any(RepositorySnapshot.class));
    }

    @Test
    void aFailureWhileRecordingDoesNotAbortTheBatch() {
        CourseContent broken = link("https://github.com/utn/broken");
        CourseContent working = link("https://github.com/utn/working");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(broken, working));
        when(repositories.resolve(eq(broken.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenThrow(new IllegalStateException("GitHub down"));
        when(repositories.resolve(eq(working.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenReturn(snapshot());
        org.mockito.Mockito.doThrow(new IllegalStateException("database down"))
                .when(repairService).recordFailure(eq(broken.getId()), any());

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).convert(eq(working.getId()), any(RepositorySnapshot.class));
    }

    @Test
    void aDryRunFailureIsNotRecorded() {
        CourseContent broken = link("https://github.com/utn/broken");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(broken));

        new GithubLinkRepairJob(contents, repositories, repairService, true, CUTOFF).repair();

        verify(repairService, never()).recordFailure(any(), any());
        verify(repositories, never()).resolve(anyString(), any(), any());
    }

    @Test
    void aStrandedRepositoryFailureIsRecorded() {
        CourseContent repository = repository();
        when(contents.findRepositoriesForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(repository));
        org.mockito.Mockito.doThrow(new IllegalStateException("database down"))
                .when(repairService).republishPending(repository.getId());

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).recordFailure(eq(repository.getId()), any(IllegalStateException.class));
    }

    @Test
    void aGithubLinkToAFileIsMarkedHandledInsteadOfRetried() {
        CourseContent blob = link("https://github.com/utn/tp/blob/main/docs/guia.md");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(blob));

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repositories, never()).resolve(anyString(), any(), any());
        verify(repairService).markHandled(blob.getId());
        verify(repairService, never()).convert(any(), any());
        verify(repairService, never()).recordFailure(any(), any());
    }

    @Test
    void aDryRunReportsAPrivateRepositoryAsRetired() {
        CourseContent repository = repository(true);
        when(contents.findRepositoriesForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(repository));

        new GithubLinkRepairJob(contents, repositories, repairService, true, CUTOFF).repair();

        verifyNoInteractions(repairService);
    }

    @Test
    void aFailureWhileMarkingHandledDoesNotAbortTheBatch() {
        CourseContent blob = link("https://github.com/utn/tp/blob/main/docs/guia.md");
        CourseContent working = link("https://github.com/utn/tp");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(blob, working));
        when(repositories.resolve(eq(working.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenReturn(snapshot());
        org.mockito.Mockito.doThrow(new IllegalStateException("database down"))
                .when(repairService).markHandled(blob.getId());

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).convert(eq(working.getId()), any(RepositorySnapshot.class));
    }

    @Test
    void aFailureWhileMarkingForReviewDoesNotAbortTheBatch() {
        CourseContent folder = link("https://github.com/utn/tp/tree/main/docs");
        CourseContent working = link("https://github.com/utn/tp");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(folder, working));
        when(repositories.resolve(eq(folder.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenThrow(new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                        CourseErrorCodeDto.COURSE_REPOSITORY_REF_NOT_FOUND, "The ref does not exist."));
        when(repositories.resolve(eq(working.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenReturn(snapshot());
        org.mockito.Mockito.doThrow(new IllegalStateException("database down"))
                .when(repairService).markNeedsReview(folder.getId());

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).convert(eq(working.getId()), any(RepositorySnapshot.class));
    }

    @Test
    void aGithubLinkToAFileInADryRunIsNotMarked() {
        CourseContent blob = link("https://github.com/utn/tp/blob/main/docs/guia.md");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(blob));

        new GithubLinkRepairJob(contents, repositories, repairService, true, CUTOFF).repair();

        verify(repairService, never()).markHandled(any());
    }

    @Test
    void aNonRepositoryLinkIsMarkedHandledInsteadOfRetried() {
        CourseContent link = link("https://example.com/not-github");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(link));

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repositories, never()).resolve(anyString(), any(), any());
        verify(repairService).markHandled(link.getId());
        verify(repairService, never()).convert(any(), any());
    }

    @Test
    void aDeletedRepositoryIsMarkedHandledInsteadOfConsumingThreeAttempts() {
        CourseContent gone = link("https://github.com/utn/gone");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(gone));
        when(repositories.resolve(eq(gone.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenThrow(new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                        CourseErrorCodeDto.COURSE_REPOSITORY_NOT_FOUND,
                        "The GitHub repository does not exist or is not public."));

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).markHandled(gone.getId());
        verify(repairService, never()).recordFailure(any(), any());
        verify(repairService, never()).convert(any(), any());
    }

    @Test
    void aFolderLinkIsLeftForReviewInsteadOfRetired() {
        CourseContent folder = link("https://github.com/utn/tp/tree/main/docs");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class)))
                .thenReturn(List.of(folder));
        when(repositories.resolve(eq(folder.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenThrow(new CourseException(HttpStatus.UNPROCESSABLE_ENTITY,
                        CourseErrorCodeDto.COURSE_REPOSITORY_REF_NOT_FOUND,
                        "The branch, tag or commit does not exist in the repository."));

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).markNeedsReview(folder.getId());
        verify(repairService, never()).markHandled(any());
        verify(repairService, never()).recordFailure(any(), any());
    }

    @Test
    void aTransientGithubFailureStillConsumesAnAttempt() {
        CourseContent broken = link("https://github.com/utn/broken");
        when(contents.findGithubLinksForRepair(any(), anyInt(), any(Pageable.class))).thenReturn(List.of(broken));
        when(repositories.resolve(eq(broken.getExternalUrl()), eq(null), any(RepositorySelection.class)))
                .thenThrow(new CourseException(HttpStatus.SERVICE_UNAVAILABLE,
                        CourseErrorCodeDto.COURSE_GITHUB_UNAVAILABLE, "GitHub is not available; retry later."));

        new GithubLinkRepairJob(contents, repositories, repairService, false, CUTOFF).repair();

        verify(repairService).recordFailure(eq(broken.getId()), any(CourseException.class));
        verify(repairService, never()).markHandled(any());
    }

    private CourseContent link(String url) {
        CourseContent content = CourseContent.external(cohort, null, "Repo",
                new ExternalLink(CourseContentType.LINK, url), UUID.randomUUID());
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        return content;
    }

    private CourseContent repository() {
        return repository(false);
    }

    private CourseContent repository(boolean privateRepository) {
        CourseContent content = CourseContent.githubRepository(cohort, null, "Repo",
                new RepositoryVersion("utn", "tp", "main", "a".repeat(40), null, false, privateRepository),
                UUID.randomUUID());
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        return content;
    }

    private static RepositorySnapshot snapshot() {
        return new RepositorySnapshot(new RepositoryVersion("utn", "tp", "main", "a".repeat(40), null, false),
                List.<GitHubTree.Entry>of());
    }
}
