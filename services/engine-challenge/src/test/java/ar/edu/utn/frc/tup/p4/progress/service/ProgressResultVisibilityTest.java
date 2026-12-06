package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.time.LocalDateTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Covers role-sensitive visibility of preliminary manual-grading results. */
class ProgressResultVisibilityTest {
    private final ChallengeVersionRepository versions = mock(ChallengeVersionRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-04T12:00:00Z"), ZoneOffset.UTC);
    private final ProgressResultVisibility visibility = new ProgressResultVisibility(versions, clock);

    @Test
    void afterCloseUsesThePinnedVersionAndRevealsAtTheDeadline() {
        AttemptEntity completed = attempt(AttemptStatus.COMPLETED);
        UUID versionId = UUID.randomUUID();
        completed.setChallengeVersionId(versionId);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.of(2026, 11, 4, 10, 0)).build();
        when(versions.findAllById(any())).thenReturn(List.of(version));
        assertThat(visibility.hiddenAttempts(List.of(completed), true)).containsExactly(completed.getId());
        ProgressResultVisibility later = new ProgressResultVisibility(versions,
                Clock.fixed(Instant.parse("2026-11-04T13:00:00Z"), ZoneOffset.UTC));
        assertThat(later.hiddenAttempts(List.of(completed), true)).isEmpty();
        assertThat(visibility.hiddenAttempts(List.of(completed), false)).isEmpty();
    }

    @Test
    void hidesCanonicalExamUntilItsDeadline() {
        AttemptEntity exam = attempt(AttemptStatus.COMPLETED);
        exam.setExam(true);
        exam.setExpiresAt(LocalDateTime.now(clock).plusDays(1));
        assertThat(visibility.hiddenAttempts(List.of(exam), true)).containsExactly(exam.getId());
    }

    @Test
    void hidesOnlyPendingManualResultsFromStudents() {
        AttemptEntity pending = attempt(AttemptStatus.PENDING_MANUAL);
        AttemptEntity submitted = attempt(AttemptStatus.SUBMITTED);
        AttemptEntity completed = attempt(AttemptStatus.COMPLETED);

        Set<UUID> hidden = visibility.hiddenAttempts(List.of(pending, submitted, completed), true);

        assertThat(hidden).containsExactly(pending.getId());
    }

    @Test
    void exposesPendingManualResultsToStaff() {
        AttemptEntity pending = attempt(AttemptStatus.PENDING_MANUAL);

        assertThat(visibility.hiddenAttempts(List.of(pending), false)).isEmpty();
    }

    @Test
    void acceptsAnEmptyAttemptHistory() {
        assertThat(visibility.hiddenAttempts(List.of(), true)).isEmpty();
    }

    private AttemptEntity attempt(AttemptStatus status) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).status(status).build();
    }
}
