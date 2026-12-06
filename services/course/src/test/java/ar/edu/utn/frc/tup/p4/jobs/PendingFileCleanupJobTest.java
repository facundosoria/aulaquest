package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentStatus;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Covers the sweep of uploads that were never confirmed. */
class PendingFileCleanupJobTest {

    /** Content persistence. */
    private CourseContentRepository files;

    /** Object storage. */
    private ObjectStorageService storage;

    /** Job under test. */
    private PendingFileCleanupJob job;

    @BeforeEach
    void setUp() {
        files = mock(CourseContentRepository.class);
        storage = mock(ObjectStorageService.class);
        job = new PendingFileCleanupJob(files, storage);
    }

    @Test
    void removesTheObjectAndThenTheRowOfEveryAbandonedUpload() {
        CourseContent first = pending("sections/a/1.pdf");
        CourseContent second = pending("sections/a/2.pdf");
        when(files.findByStatusAndCreatedDatetimeBefore(eq(CourseContentStatus.PENDING), any()))
                .thenReturn(List.of(first, second));

        assertThat(job.sweep()).isEqualTo(2);

        verify(storage).delete("sections/a/1.pdf");
        verify(files).delete(first);
        verify(storage).delete("sections/a/2.pdf");
        verify(files).delete(second);
    }

    @Test
    void onlyLooksAtUploadsOlderThanTheRetention() {
        job.sweep();

        ArgumentCaptor<LocalDateTime> before = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(files).findByStatusAndCreatedDatetimeBefore(eq(CourseContentStatus.PENDING), before.capture());
        assertThat(before.getValue()).isBefore(LocalDateTime.now().minus(PendingFileCleanupJob.RETENTION)
                .plus(Duration.ofMinutes(1)));
    }

    @Test
    void keepsTheRowWhenTheStorageIsDownSoTheObjectIsNotLost() {
        CourseContent stuck = pending("sections/a/1.pdf");
        CourseContent fine = pending("sections/a/2.pdf");
        when(files.findByStatusAndCreatedDatetimeBefore(eq(CourseContentStatus.PENDING), any()))
                .thenReturn(List.of(stuck, fine));
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "down"))
                .when(storage).delete("sections/a/1.pdf");

        assertThat(job.sweep()).isEqualTo(1);

        verify(files, never()).delete(stuck);
        verify(files).delete(fine);
    }

    @Test
    void doesNothingWhenThereIsNothingAbandoned() {
        assertThat(job.sweep()).isZero();

        verify(storage, never()).delete(any());
    }

    @Test
    void removesPendingObjectAndClearsPendingFieldsForAbandonedReplacementUploads() {
        CourseContent file = CourseContent.readyFile(mock(CourseCohort.class), null, "File",
                new StoredFileInfo("sections/a/active.pdf", "active.pdf", "application/pdf", 1000L),
                "a".repeat(64), UUID.randomUUID());
        file.prepareFileReplacement(
                new StoredFileInfo("sections/a/pending.pdf", "new.pdf", "application/pdf", 2000L),
                "New Title", UUID.randomUUID());

        when(files.findByPendingObjectKeyIsNotNullAndPendingUploadDatetimeBefore(any()))
                .thenReturn(List.of(file));

        assertThat(job.sweep()).isEqualTo(1);

        verify(storage).delete("sections/a/pending.pdf");
        verify(files, never()).delete(file);
        verify(files).save(file);
        assertThat(file.isReady()).isTrue();
        assertThat(file.getObjectKey()).isEqualTo("sections/a/active.pdf");
        assertThat(file.hasPendingReplacement()).isFalse();
    }

    @Test
    void handlesOptimisticLockFailureGracefullyDuringReplacementCleanup() {
        CourseContent file = CourseContent.readyFile(mock(CourseCohort.class), null, "File",
                new StoredFileInfo("sections/a/active.pdf", "active.pdf", "application/pdf", 1000L),
                "a".repeat(64), UUID.randomUUID());
        file.prepareFileReplacement(
                new StoredFileInfo("sections/a/pending.pdf", "new.pdf", "application/pdf", 2000L),
                "New Title", UUID.randomUUID());

        when(files.findByPendingObjectKeyIsNotNullAndPendingUploadDatetimeBefore(any()))
                .thenReturn(List.of(file));
        doThrow(new org.springframework.dao.OptimisticLockingFailureException("concurrent update"))
                .when(files).save(file);

        assertThat(job.sweep()).isZero();
    }

    private static CourseContent pending(String key) {
        return CourseContent.pendingFile(mock(CourseCohort.class), null, "Informe",
                new StoredFileInfo(key, "a.pdf", "application/pdf", 10), UUID.randomUUID());
    }
}
