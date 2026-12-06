package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Isolated unit test suite for {@link OpenAttemptCountService}.
 * Verifies accurate query delegation for course-wide and challenge-scoped active attempt counting.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class OpenAttemptCountServiceTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private AttemptRepository attemptRepository;
    private OpenAttemptCountService service;

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptRepository.class);
        service = new OpenAttemptCountService(attemptRepository);
    }

    @Test
    @DisplayName("countOpen delegates to course-level count query when challengeId is null")
    void countOpenDelegatesToCourseLevelWhenChallengeIdNull() {
        UUID courseId = UUID.randomUUID();
        when(attemptRepository.countByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNull(
                ORGANIZATION, courseId, OpenAttemptCountService.OPEN_STATUSES))
                .thenReturn(5L);

        long count = service.countOpen(ORGANIZATION, courseId, null);

        assertThat(count).isEqualTo(5L);
        verify(attemptRepository).countByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNull(
                ORGANIZATION, courseId, OpenAttemptCountService.OPEN_STATUSES);
    }

    @Test
    @DisplayName("countOpen delegates to challenge-level count query when challengeId is provided")
    void countOpenDelegatesToChallengeLevelWhenChallengeIdProvided() {
        UUID courseId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        when(attemptRepository.countByOrganizationIdAndCourseIdAndChallengeIdAndStatusInAndDeletedAtIsNull(
                ORGANIZATION, courseId, challengeId, OpenAttemptCountService.OPEN_STATUSES))
                .thenReturn(2L);

        long count = service.countOpen(ORGANIZATION, courseId, challengeId);

        assertThat(count).isEqualTo(2L);
        verify(attemptRepository).countByOrganizationIdAndCourseIdAndChallengeIdAndStatusInAndDeletedAtIsNull(
                ORGANIZATION, courseId, challengeId, OpenAttemptCountService.OPEN_STATUSES);
    }

    @Test
    @DisplayName("countOpen asks only for the attempts of the caller's organization")
    void countOpenNarrowsTheCourseCountToTheOrganization() {
        UUID courseId = UUID.randomUUID();
        when(attemptRepository.countByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNull(
                OTHER_ORGANIZATION, courseId, OpenAttemptCountService.OPEN_STATUSES))
                .thenReturn(7L);

        long ownCount = service.countOpen(ORGANIZATION, courseId, null);
        long otherCount = service.countOpen(OTHER_ORGANIZATION, courseId, null);

        assertThat(ownCount).isZero();
        assertThat(otherCount).isEqualTo(7L);
    }

    @Test
    @DisplayName("countOpen keeps the organization when the count is restricted to one challenge")
    void countOpenNarrowsTheChallengeCountToTheOrganization() {
        UUID courseId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        service.countOpen(OTHER_ORGANIZATION, courseId, challengeId);

        verify(attemptRepository).countByOrganizationIdAndCourseIdAndChallengeIdAndStatusInAndDeletedAtIsNull(
                OTHER_ORGANIZATION, courseId, challengeId, OpenAttemptCountService.OPEN_STATUSES);
        verify(attemptRepository, never()).countByOrganizationIdAndCourseIdAndStatusInAndDeletedAtIsNull(
                any(), any(), any());
    }

    @Test
    @DisplayName("OPEN_STATUSES constant includes expected open attempt statuses")
    void openStatusesConstantIncludesExpectedLifecycleStates() {
        Set<AttemptStatus> statuses = OpenAttemptCountService.OPEN_STATUSES;

        assertThat(statuses).containsExactlyInAnyOrder(
                AttemptStatus.PROVISIONING,
                AttemptStatus.STARTED,
                AttemptStatus.SUBMITTED,
                AttemptStatus.EVALUATING,
                AttemptStatus.PENDING_MANUAL);
    }
}
