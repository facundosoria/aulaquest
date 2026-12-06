package ar.edu.utn.frc.tup.p4.dashboards.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.FlagEvaluator;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceSessionReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.IntegrityBoardRepository;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.IntegrityBoardRepository.BoardAttempt;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegrityResponse;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The board reuses the course access checks and counts the signals of one page of attempts. */
class CourseIntegrityServiceTest {

    private static final String COURSE = "course-1";
    private static final String CHALLENGE = "challenge-1";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final CourseAttemptSummaryService access = mock(CourseAttemptSummaryService.class);
    private final IntegrityBoardRepository repository = mock(IntegrityBoardRepository.class);
    private final FlagEvaluator flags = mock(FlagEvaluator.class);
    private final EvidenceSessionReadRepository sessions = mock(EvidenceSessionReadRepository.class);
    private final AttemptEnvironmentModePort mode = mock(AttemptEnvironmentModePort.class);
    private final CourseIntegrityService service = new CourseIntegrityService(access, repository, flags, sessions,
            mode, Clock.fixed(NOW, ZoneOffset.UTC), ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings.readPolicy());

    private static TimelineFlag flag(FlagCode code) {
        return TimelineFlag.of(code, List.of(), JsonNodeFactory.instance.objectNode());
    }

    @Test
    void countsReviewIntegrityAndPrioritySignalsOfEachAttemptOfThePage() {
        when(access.authorizeProfessor(COURSE, "prof-1")).thenReturn(ORGANIZATION);
        when(repository.findAttempts(eq(COURSE), eq(CHALLENGE), eq(ORGANIZATION), eq(""), anyString(), eq(3)))
                .thenReturn(List.of(new BoardAttempt("a-1", "student-1", true, 0.7, "DONE"),
                        new BoardAttempt("a-2", "student-2", false, null, null)));
        when(sessions.hasSessions("a-1")).thenReturn(true);
        when(sessions.hasSessions("a-2")).thenReturn(false);
        when(flags.evaluate("a-1")).thenReturn(List.of(flag(FlagCode.EXTERNAL_PASTE), flag(FlagCode.DEVICE_CHANGED),
                flag(FlagCode.CHAIN_BREAK), flag(FlagCode.UNEXPLAINED_GAP)));
        when(mode.modeOf(anyString())).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.ENVIRONMENT);

        CourseIntegrityResponse board = service.board(COURSE, CHALLENGE, null, 2, "prof-1");

        assertThat(board.generatedAt()).isEqualTo(NOW);
        assertThat(board.nextCursor()).isNull();
        assertThat(board.attempts()).hasSize(2);
        CourseIntegrityResponse.Row first = board.attempts().get(0);
        assertThat(first.reviewSignalCount()).isEqualTo(2);
        assertThat(first.integritySignalCount()).isEqualTo(1);
        assertThat(first.priorityCount()).isEqualTo(3);
        assertThat(first.maxSimilarity()).isEqualTo(0.7);
        assertThat(first.similarityLevel()).isEqualTo("MEDIUM");
        assertThat(first.similarityStatus()).isEqualTo("DONE");
        assertThat(first.origin()).isEqualTo("ENVIRONMENT");
        CourseIntegrityResponse.Row second = board.attempts().get(1);
        assertThat(second.reviewSignalCount()).isZero();
        assertThat(second.maxSimilarity()).isNull();
        assertThat(second.similarityLevel()).isEqualTo("NONE");
        assertThat(second.similarityStatus()).isEqualTo("NOT_REGISTERED");
        verify(flags, never()).evaluate("a-2");
    }

    @Test
    void integrityRowsCarryOrdinalCorrectionAndMostSimilar() {
        when(access.authorizeProfessor(COURSE, "prof-1")).thenReturn(ORGANIZATION);
        Instant submitted = Instant.parse("2026-10-30T10:00:00Z");
        when(repository.findAttempts(eq(COURSE), eq(CHALLENGE), eq(ORGANIZATION), eq(""), anyString(), eq(2)))
                .thenReturn(List.of(new BoardAttempt("a-1", "student-1", true, 1.0, "DONE", 2, submitted, "ERROR",
                        null, "a-9", "student-9")));
        when(sessions.hasSessions("a-1")).thenReturn(false);
        when(mode.modeOf(anyString())).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.ENVIRONMENT);

        CourseIntegrityResponse.Row row = service.board(COURSE, CHALLENGE, null, 1, "prof-1").attempts().get(0);

        assertThat(row.attemptOrdinal()).isEqualTo(2);
        assertThat(row.submittedAt()).isEqualTo(submitted);
        assertThat(row.correctionStatus()).isEqualTo("ERROR");
        assertThat(row.quality()).isNull();
        assertThat(row.mostSimilarAttemptId()).isEqualTo("a-9");
        assertThat(row.mostSimilarStudentId()).isEqualTo("student-9");
    }

    @Test
    void anExtraRowMeansThereIsAnotherPageAndTheCursorIsTheLastRowReturned() {
        when(access.authorizeProfessor(COURSE, "prof-1")).thenReturn(null);
        when(repository.findAttempts(eq(COURSE), eq(CHALLENGE), any(), eq("a-0"), anyString(), eq(3)))
                .thenReturn(List.of(new BoardAttempt("a-1", "s", true, null, null),
                        new BoardAttempt("a-2", "s", true, null, null), new BoardAttempt("a-3", "s", true, null, null)));
        when(mode.modeOf(anyString())).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.LEGACY);

        CourseIntegrityResponse board = service.board(COURSE, CHALLENGE, "a-0", 2, "prof-1");

        assertThat(board.attempts()).extracting(CourseIntegrityResponse.Row::attemptId).containsExactly("a-1", "a-2");
        assertThat(board.nextCursor()).isEqualTo("a-2");
        assertThat(board.attempts().get(0).origin()).isEqualTo("LEGACY");
    }

    @Test
    void aCourseOfAnotherOrganizationOrOfAnotherTeacherNeverReachesTheRepository() {
        when(access.authorizeProfessor("foreign", "prof-1")).thenThrow(new ResourceNotFoundException());
        when(access.authorizeProfessor("other", "prof-1")).thenThrow(new AssessmentAccessDeniedException());

        assertThatThrownBy(() -> service.board("foreign", CHALLENGE, null, null, "prof-1"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.board("other", CHALLENGE, null, null, "prof-1"))
                .isInstanceOf(AssessmentAccessDeniedException.class);

        verify(repository, never()).findAttempts(anyString(), anyString(), any(), anyString(), anyString(), anyInt());
    }

    @Test
    void rejectsAMissingChallengeAnInvalidLimitAndAnOversizedCursorBeforeAnyRead() {
        assertThatThrownBy(() -> service.board(COURSE, " ", null, null, "prof-1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.board(COURSE, null, null, null, "prof-1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.board(COURSE, CHALLENGE, null, 0, "prof-1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.board(COURSE, CHALLENGE, null, CourseIntegrityService.MAX_LIMIT + 1, "p"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.board(COURSE, CHALLENGE, "x".repeat(37), null, "prof-1"))
                .isInstanceOf(IllegalArgumentException.class);

        verify(access, never()).authorizeProfessor(anyString(), anyString());
    }

    @Test
    void aSearchReachesTheRepositoryTrimmedAndAnAbsentOrBlankOneUsesTheUnfilteredRead() {
        when(access.authorizeProfessor(COURSE, "prof-1")).thenReturn(ORGANIZATION);
        when(repository.findAttempts(eq(COURSE), eq(CHALLENGE), eq(ORGANIZATION), eq("a-0"), anyString(), eq(3),
                eq("alpha"))).thenReturn(List.of(new BoardAttempt("a-1", "student-alpha", true, 0.7, "DONE")));
        when(mode.modeOf(anyString())).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.ENVIRONMENT);

        CourseIntegrityResponse board = service.board(COURSE, CHALLENGE, "a-0", 2, "  alpha ", "prof-1");

        assertThat(board.attempts()).extracting(CourseIntegrityResponse.Row::attemptId).containsExactly("a-1");
        service.board(COURSE, CHALLENGE, null, 2, "   ", "prof-1");
        verify(repository).findAttempts(eq(COURSE), eq(CHALLENGE), eq(ORGANIZATION), eq(""), anyString(), eq(3));
    }

    @Test
    void aSearchLongerThanTheLimitIsRejectedBeforeAnyRead() {
        assertThatThrownBy(() -> service.board(COURSE, CHALLENGE, null, null,
                "x".repeat(CourseIntegrityService.MAX_SEARCH + 1), "prof-1"))
                .isInstanceOf(IllegalArgumentException.class);

        verify(access, never()).authorizeProfessor(anyString(), anyString());
    }
}
