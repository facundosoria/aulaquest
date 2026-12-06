package ar.edu.utn.frc.tup.p4.dashboards.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityReadPolicy;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.IntegrityBoardRepository;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.IntegrityBoardRepository.ChallengeAlerts;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse.ChallengeCounts;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The integrity summary counts per challenge with the MEDIUM threshold, pages by challenge id and keeps totals. */
class CourseIntegritySummaryServiceTest {

    private static final UUID ORG = UUID.fromString("00000000-0000-4000-8000-0000000000c1");
    private static final SimilarityReadPolicy LEVELS = SimilaritySettings.readPolicy();

    private final CourseAttemptSummaryService access = mock(CourseAttemptSummaryService.class);
    private final IntegrityBoardRepository board = mock(IntegrityBoardRepository.class);
    private final CourseIntegritySummaryService service = new CourseIntegritySummaryService(access, board,
            LEVELS, Clock.fixed(Instant.parse("2026-11-22T12:00:00Z"), ZoneOffset.UTC));

    private void alerts(ChallengeAlerts... rows) {
        when(access.authorizeProfessor("course-1", "prof")).thenReturn(ORG);
        // The MEDIUM threshold of the default policy (0.50): the same level the board calls MEDIUM.
        when(board.countAlertsByChallenge("course-1", ORG, LEVELS.algorithmVersion(), 0.50))
                .thenReturn(List.of(rows));
    }

    @Test
    void listsTheChallengesWithAlertsInIdOrderWithTheCourseTotal() {
        alerts(new ChallengeAlerts("c", 4), new ChallengeAlerts("a", 1));

        CourseIntegritySummaryResponse summary = service.summarize("course-1", "prof", null, null);

        assertThat(summary.totals().attemptsWithSimilarityAlert()).isEqualTo(5);
        assertThat(summary.challenges()).containsExactly(new ChallengeCounts("a", 1), new ChallengeCounts("c", 4));
        assertThat(summary.nextCursor()).isNull();
    }

    @Test
    void pagesByChallengeIdAfterTheCursorAndKeepsTheTotalOfEveryPage() {
        alerts(new ChallengeAlerts("a", 1), new ChallengeAlerts("b", 1), new ChallengeAlerts("c", 1));

        CourseIntegritySummaryResponse first = service.summarize("course-1", "prof", null, 2);
        CourseIntegritySummaryResponse second = service.summarize("course-1", "prof", "b", 2);

        assertThat(first.challenges()).extracting(ChallengeCounts::challengeId).containsExactly("a", "b");
        assertThat(first.nextCursor()).isEqualTo("b");
        assertThat(second.challenges()).extracting(ChallengeCounts::challengeId).containsExactly("c");
        assertThat(second.nextCursor()).isNull();
        assertThat(second.totals().attemptsWithSimilarityAlert()).isEqualTo(3);
    }

    @Test
    void anInvalidLimitOrCursorIsRejectedBeforeReadingAnything() {
        assertThatThrownBy(() -> service.summarize("course-1", "prof", null, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.summarize("course-1", "prof", null, 101))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.summarize("course-1", "prof", "x".repeat(256), null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(access, board);
    }

    @Test
    void aTeacherOfAnotherCourseIsRefusedBeforeReadingTheAlerts() {
        when(access.authorizeProfessor("course-1", "other")).thenThrow(new AssessmentAccessDeniedException());

        assertThatThrownBy(() -> service.summarize("course-1", "other", null, null))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        verifyNoInteractions(board);
    }
}
