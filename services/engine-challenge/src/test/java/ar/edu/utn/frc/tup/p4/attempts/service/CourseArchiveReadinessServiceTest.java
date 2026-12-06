package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseArchiveReadinessResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ArchiveReadinessUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.CourseArchiveCounts;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.CannotCreateTransactionException;

/** Unit tests for cohort archive readiness determination and failure handling. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class CourseArchiveReadinessServiceTest {

    @Mock
    private AttemptRepository attemptRepository;

    @Mock
    private CourseArchiveCounts counts;

    private CourseArchiveReadinessService service;

    private final UUID courseId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new CourseArchiveReadinessService(attemptRepository);
    }

    @Test
    @DisplayName("Returns ready true when cohort has zero open attempts and zero missing scores")
    void readyIsTrueWhenNoPendingWork() {
        when(counts.getOpenCount()).thenReturn(0L);
        when(counts.getMissingScoreCount()).thenReturn(0L);
        when(counts.getCompletedResultCount()).thenReturn(14L);
        when(attemptRepository.summarizeArchiveReadiness(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any(), eq(AttemptStatus.COMPLETED), any()))
                .thenReturn(counts);

        CourseArchiveReadinessResponse response = service.summarize(TestOrganizations.TEST_ORGANIZATION, courseId);

        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.ready()).isTrue();
        assertThat(response.openCount()).isZero();
        assertThat(response.missingScoreCount()).isZero();
        assertThat(response.completedResultCount()).isEqualTo(14L);

        verify(attemptRepository).summarizeArchiveReadiness(
                TestOrganizations.TEST_ORGANIZATION,
                courseId,
                OpenAttemptCountService.OPEN_STATUSES,
                AttemptStatus.COMPLETED,
                Set.of(AcademicResultStatus.PASSED, AcademicResultStatus.FAILED));
    }

    @ParameterizedTest(name = "open={0}, missing={1} yields ready={2}")
    @CsvSource({
        "1, 0, false",
        "0, 1, false",
        "5, 3, false"
    })
    @DisplayName("Returns ready false when open attempts or missing scores remain")
    void readyIsFalseWhenPendingWorkRemains(long openCount, long missingScoreCount, boolean expectedReady) {
        when(counts.getOpenCount()).thenReturn(openCount);
        when(counts.getMissingScoreCount()).thenReturn(missingScoreCount);
        when(counts.getCompletedResultCount()).thenReturn(20L);
        when(attemptRepository.summarizeArchiveReadiness(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any(), eq(AttemptStatus.COMPLETED), any()))
                .thenReturn(counts);

        CourseArchiveReadinessResponse response = service.summarize(TestOrganizations.TEST_ORGANIZATION, courseId);

        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.ready()).isEqualTo(expectedReady);
        assertThat(response.openCount()).isEqualTo(openCount);
        assertThat(response.missingScoreCount()).isEqualTo(missingScoreCount);
        assertThat(response.completedResultCount()).isEqualTo(20L);
    }

    @Test
    @DisplayName("Wraps DataAccessException into ArchiveReadinessUnavailableException with 503 status")
    void wrapsDataAccessException() {
        DataAccessResourceFailureException dbException =
                new DataAccessResourceFailureException("Database connection pool exhausted");
        when(attemptRepository.summarizeArchiveReadiness(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any(), any(), any()))
                .thenThrow(dbException);

        assertThatThrownBy(() -> service.summarize(TestOrganizations.TEST_ORGANIZATION, courseId))
                .isInstanceOf(ArchiveReadinessUnavailableException.class)
                .satisfies(error -> {
                    ArchiveReadinessUnavailableException typed = (ArchiveReadinessUnavailableException) error;
                    assertThat(typed.getCode()).isEqualTo("ARCHIVE_READINESS_UNAVAILABLE");
                    assertThat(typed.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(typed.getCause()).isSameAs(dbException);
                });
    }

    @Test
    @DisplayName("Wraps TransactionException into ArchiveReadinessUnavailableException with 503 status")
    void wrapsTransactionException() {
        CannotCreateTransactionException txException =
                new CannotCreateTransactionException("Transaction manager connection refused");
        when(attemptRepository.summarizeArchiveReadiness(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any(), any(), any()))
                .thenThrow(txException);

        assertThatThrownBy(() -> service.summarize(TestOrganizations.TEST_ORGANIZATION, courseId))
                .isInstanceOf(ArchiveReadinessUnavailableException.class)
                .satisfies(error -> {
                    ArchiveReadinessUnavailableException typed = (ArchiveReadinessUnavailableException) error;
                    assertThat(typed.getCode()).isEqualTo("ARCHIVE_READINESS_UNAVAILABLE");
                    assertThat(typed.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(typed.getCause()).isSameAs(txException);
                });
    }
}
