package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.progress.controller.CourseGradeController;
import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryQuery;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistoryFocusResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistoryPaginationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistorySummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixCellResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixRowResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeScoreDistributionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryFinalScoreResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryStudentsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentAttemptHistoryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeSummaryStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Route, role and request-bound coverage of the course grade endpoints. */
@SpringBootTest(classes = {ProgressWebFixture.class, CourseGradeController.class})
@AutoConfigureMockMvc
class CourseGradeWebTest {
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final String STUDENT_GRADES = "/api/engine-challenge/courses/" + COURSE_ID + "/students/";
    private static final String GRADES = "/api/engine-challenge/courses/" + COURSE_ID + "/grades";
    private static final String GRADES_SUMMARY = "/api/engine-challenge/courses/" + COURSE_ID + "/grades/summary";
    private static final String ATTEMPT_HISTORY = STUDENT_GRADES + "me/grade/attempt-history";
    private static final String VALIDATION_FAILED = "https://tpi.utn.frc/errors/validation-failed";
    private static final BigDecimal WEIGHT = new BigDecimal("1.00");

    @Autowired private MockMvc mvc;
    @MockitoBean private CourseGradeQueries courseGradeQueries;

    @Test
    @DisplayName("A professor reads the commission grades with the requested scope")
    void professorReadsTheCommissionGrades() throws Exception {
        when(courseGradeQueries.getCourseGrades(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(grades());

        mvc.perform(professorRequest(GRADES)
                        .param("student_ids", STUDENT_ID.toString())
                        .param("challenge_ids", CHALLENGE_ID.toString())
                        .param("mandatory_challenge_ids", CHALLENGE_ID.toString())
                        .param("rule", "AVERAGE_ALL")
                        .param("approval_threshold", "70"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.calculated_at").exists())
                .andExpect(jsonPath("$.rule").value("AVERAGE_MANDATORY"))
                .andExpect(jsonPath("$.approval_threshold").value(60))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].student_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.content[0].final_score").value(80.5))
                .andExpect(jsonPath("$.content[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.content[0].rule").value("AVERAGE_MANDATORY"))
                .andExpect(jsonPath("$.content[0].approval_threshold").value(60))
                .andExpect(jsonPath("$.content[0].challenges_total").value(3))
                .andExpect(jsonPath("$.content[0].pending_correction").value(1))
                .andExpect(jsonPath("$.content[0].last_activity_at").exists())
                .andExpect(jsonPath("$.content[0].studentId").doesNotExist());

        CourseGradeFilters filters = requestedFilters();
        assertThat(filters.studentIds()).containsExactly(STUDENT_ID);
        assertThat(filters.challengeIds()).containsExactly(CHALLENGE_ID);
        assertThat(filters.mandatoryChallengeIds()).containsExactly(CHALLENGE_ID);
        assertThat(filters.rule()).isEqualTo(CourseGradeRule.AVERAGE_ALL);
        assertThat(filters.approvalThreshold()).isEqualTo(70);
    }

    @Test
    @DisplayName("A professor reads the commission grade summary with valid snake_case payload")
    void professorReadsTheCommissionGradeSummary() throws Exception {
        CourseGradeSummaryStudentsResponse students = new CourseGradeSummaryStudentsResponse(40, 22, 6, 8, 4, 7);
        CourseGradeScoreDistributionResponse dist = new CourseGradeScoreDistributionResponse(1, 3, 6, 18, 12);
        CourseGradeSummaryFinalScoreResponse finalScore = new CourseGradeSummaryFinalScoreResponse(
                new BigDecimal("68.40"), new BigDecimal("70.00"), dist);
        CourseGradeSummaryChallengeResponse ch = new CourseGradeSummaryChallengeResponse(
                CHALLENGE_ID, "Binary Trees", true, new BigDecimal("71.00"), new BigDecimal("1.80"),
                540L, 4, 2, 1, 12, 5, 19);
        CourseGradeSummaryResponse summary = new CourseGradeSummaryResponse(
                COURSE_ID, Instant.parse("2026-10-21T20:00:00Z"), CourseGradeSummaryStatus.AVAILABLE,
                CourseGradeRule.AVERAGE_MANDATORY, 60, students, finalScore, List.of(ch));

        when(courseGradeQueries.getCourseGradeSummary(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(summary);

        mvc.perform(professorRequest(GRADES_SUMMARY)
                        .param("student_ids", STUDENT_ID.toString())
                        .param("challenge_ids", CHALLENGE_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.generated_at").value("2026-10-21T20:00:00Z"))
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.rule").value("AVERAGE_MANDATORY"))
                .andExpect(jsonPath("$.approval_threshold").value(60))
                .andExpect(jsonPath("$.students.total").value(40))
                .andExpect(jsonPath("$.students.approved").value(22))
                .andExpect(jsonPath("$.students.failed").value(6))
                .andExpect(jsonPath("$.students.in_progress").value(8))
                .andExpect(jsonPath("$.students.not_started").value(4))
                .andExpect(jsonPath("$.students.pending_correction_attempts").value(7))
                .andExpect(jsonPath("$.final_score.average").value(68.40))
                .andExpect(jsonPath("$.final_score.median").value(70.00))
                .andExpect(jsonPath("$.final_score.distribution.0-19").value(1))
                .andExpect(jsonPath("$.final_score.distribution.20-39").value(3))
                .andExpect(jsonPath("$.final_score.distribution.40-59").value(6))
                .andExpect(jsonPath("$.final_score.distribution.60-79").value(18))
                .andExpect(jsonPath("$.final_score.distribution.80-100").value(12))
                .andExpect(jsonPath("$.challenges[0].challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.challenges[0].title").value("Binary Trees"))
                .andExpect(jsonPath("$.challenges[0].mandatory").value(true))
                .andExpect(jsonPath("$.challenges[0].approval_rate_pct").value(71.00))
                .andExpect(jsonPath("$.challenges[0].average_attempts").value(1.80))
                .andExpect(jsonPath("$.challenges[0].avg_resolution_seconds").value(540))
                .andExpect(jsonPath("$.challenges[0].late_submissions").value(4))
                .andExpect(jsonPath("$.challenges[0].pending_correction").value(2))
                .andExpect(jsonPath("$.challenges[0].annulled_attempts").value(1))
                .andExpect(jsonPath("$.challenges[0].challengeId").doesNotExist());
    }

    @Test
    @DisplayName("The summary exposes the per-challenge counts and forwards the enrolled count")
    void summaryExposesPerChallengeCounts() throws Exception {
        CourseGradeSummaryChallengeResponse ch = new CourseGradeSummaryChallengeResponse(
                CHALLENGE_ID, "Binary Trees", true, new BigDecimal("71.00"), new BigDecimal("1.80"),
                540L, 4, 2, 1, 12, 5, 19);
        CourseGradeSummaryResponse summary = new CourseGradeSummaryResponse(
                COURSE_ID, Instant.parse("2026-10-21T20:00:00Z"), CourseGradeSummaryStatus.AVAILABLE,
                CourseGradeRule.AVERAGE_MANDATORY, 60,
                new CourseGradeSummaryStudentsResponse(40, 22, 6, 8, 4, 7),
                new CourseGradeSummaryFinalScoreResponse(null, null, new CourseGradeScoreDistributionResponse(0, 0, 0, 0, 0)),
                List.of(ch));
        when(courseGradeQueries.getCourseGradeSummary(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(summary);

        mvc.perform(professorRequest(GRADES_SUMMARY).param("enrolled_count", "40"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[0].passed").value(12))
                .andExpect(jsonPath("$.challenges[0].failed").value(5))
                .andExpect(jsonPath("$.challenges[0].submitted").value(19));

        ArgumentCaptor<CourseGradeFilters> filters = ArgumentCaptor.forClass(CourseGradeFilters.class);
        verify(courseGradeQueries).getCourseGradeSummary(any(), any(), any(), eq(COURSE_ID), filters.capture());
        assertThat(filters.getValue().enrolledCount()).isEqualTo(40);
    }

    @Test
    @DisplayName("The summary accepts 2000 student ids and rejects a negative enrolled count")
    void summaryAcceptsLongStudentListsAndRejectsNegativeEnrolledCount() throws Exception {
        String twoThousand = String.join(",", IntStream.range(0, 2000)
                .mapToObj(index -> UUID.randomUUID().toString()).toList());
        when(courseGradeQueries.getCourseGradeSummary(any(), any(), any(), eq(COURSE_ID), any()))
                .thenReturn(new CourseGradeSummaryResponse(COURSE_ID, Instant.now(), CourseGradeSummaryStatus.NO_DATA,
                        CourseGradeRule.AVERAGE_MANDATORY, 60, new CourseGradeSummaryStudentsResponse(0, 0, 0, 0, 0, 0),
                        null, List.of()));

        mvc.perform(professorRequest(GRADES_SUMMARY).param("student_ids", twoThousand)).andExpect(status().isOk());
        mvc.perform(professorRequest(GRADES_SUMMARY).param("enrolled_count", "-1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A student cannot read the grade summary")
    void studentCannotReadTheCommissionGradeSummary() throws Exception {
        mvc.perform(userRequest(GRADES_SUMMARY, "STUDENT")).andExpect(status().isForbidden());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("A course manager reads the commission like a professor")
    void courseManagerReadsTheCommissionGrades() throws Exception {
        when(courseGradeQueries.getCourseGrades(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(grades());

        mvc.perform(userRequest(GRADES, "GESTOR")).andExpect(status().isOk());

        verify(courseGradeQueries).getCourseGrades(
                eq(STUDENT_ID), eq(List.of("ROLE_GESTOR")), any(), eq(COURSE_ID), any());
    }

    @Test
    @DisplayName("A student cannot read the commission grades")
    void studentCannotReadTheCommissionGrades() throws Exception {
        mvc.perform(userRequest(GRADES, "STUDENT")).andExpect(status().isForbidden());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("The literal me route wins over the student path variable and resolves from the token")
    void studentReadsTheirOwnGradeThroughTheMeRoute() throws Exception {
        when(courseGradeQueries.getStudentGrade(any(), any(), any(), eq(COURSE_ID), eq(null), any())).thenReturn(grade());

        mvc.perform(userRequest(STUDENT_GRADES + "me/grade", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.rule").value("AVERAGE_MANDATORY"));

        verify(courseGradeQueries).getStudentGrade(
                eq(STUDENT_ID), eq(List.of("ROLE_STUDENT")), any(), eq(COURSE_ID), eq(null), any());
    }

    @Test
    @DisplayName("The literal me breakdown route also resolves from the token")
    void studentReadsTheirOwnBreakdownThroughTheMeRoute() throws Exception {
        when(courseGradeQueries.getStudentGradeBreakdown(any(), any(), any(), eq(COURSE_ID), eq(null), any()))
                .thenReturn(breakdown(UUID.randomUUID()));

        mvc.perform(userRequest(STUDENT_GRADES + "me/grade/breakdown", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(STUDENT_ID.toString()));

        verify(courseGradeQueries).getStudentGradeBreakdown(
                eq(STUDENT_ID), eq(List.of("ROLE_STUDENT")), any(), eq(COURSE_ID), eq(null), any());
    }

    @Test
    @DisplayName("A professor reads one student's breakdown with its attempts")
    void professorReadsAStudentBreakdown() throws Exception {
        UUID attemptId = UUID.randomUUID();
        when(courseGradeQueries.getStudentGradeBreakdown(any(), any(), any(), eq(COURSE_ID), eq(STUDENT_ID), any()))
                .thenReturn(breakdown(attemptId));

        mvc.perform(professorRequest(STUDENT_GRADES + STUDENT_ID + "/grade/breakdown"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.challenges[0].challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.challenges[0].counted_score").value(85.0))
                .andExpect(jsonPath("$.challenges[0].counted_attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.challenges[0].xp").value(228))
                .andExpect(jsonPath("$.challenges[0].coins").value(50.0))
                .andExpect(jsonPath("$.challenges[0].attempts_used").value(2))
                .andExpect(jsonPath("$.challenges[0].attempts_left").value(1))
                .andExpect(jsonPath("$.challenges[0].content_type").value("THEORETICAL"))
                .andExpect(jsonPath("$.challenges[0].weight").value(1.0))
                .andExpect(jsonPath("$.challenges[0].attempts[0].attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.challenges[0].attempts[0].resolution_duration_seconds").value(1800))
                .andExpect(jsonPath("$.challenges[0].attempts[0].evaluated_at").exists())
                .andExpect(jsonPath("$.challenges[0].attempts[0].category").value("NORMAL"));
    }

    @Test
    @DisplayName("The matrix answers the columns and the rows in one call")
    void readsTheGradeMatrix() throws Exception {
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(professorRequest(GRADES + "/matrix"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.rule").value("AVERAGE_MANDATORY"))
                .andExpect(jsonPath("$.challenges[0].challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.challenges[0].mandatory").value(true))
                .andExpect(jsonPath("$.rows[0].student_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.rows[0].cells[0].counted_score").value(85.0))
                .andExpect(jsonPath("$.rows[0].cells[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.rows[0].cells[0].pending_correction").value(false));
    }

    @Test
    @DisplayName("An out of range threshold, an unknown rule and a malformed identifier are rejected")
    void rejectsInvalidRequestValues() throws Exception {
        mvc.perform(professorRequest(GRADES).param("approval_threshold", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        mvc.perform(professorRequest(GRADES).param("approval_threshold", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        mvc.perform(professorRequest(GRADES).param("rule", "WEIGHTED"))
                .andExpect(status().isBadRequest());
        mvc.perform(professorRequest(GRADES).param("student_ids", "not-a-uuid"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("A scope with more identifiers than the engine accepts is rejected")
    void rejectsAScopeWiderThanAllowed() throws Exception {
        String identifiers = String.join(",", IntStream.range(0, 201)
                .mapToObj(index -> UUID.randomUUID().toString()).toList());

        mvc.perform(professorRequest(GRADES)
                        .param("student_ids", identifiers)
                        .param("challenge_ids", identifiers)
                        .param("mandatory_challenge_ids", identifiers))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("An out of range threshold, an unknown rule and a malformed identifier are rejected for grade summary")
    void rejectsInvalidRequestValuesForGradeSummary() throws Exception {
        mvc.perform(professorRequest(GRADES_SUMMARY).param("approval_threshold", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        mvc.perform(professorRequest(GRADES_SUMMARY).param("approval_threshold", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        mvc.perform(professorRequest(GRADES_SUMMARY).param("rule", "WEIGHTED"))
                .andExpect(status().isBadRequest());
        mvc.perform(professorRequest(GRADES_SUMMARY).param("student_ids", "not-a-uuid"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("A scope with more identifiers than the engine accepts is rejected for grade summary")
    void rejectsAScopeWiderThanAllowedForGradeSummary() throws Exception {
        String identifiers = String.join(",", IntStream.range(0, 201)
                .mapToObj(index -> UUID.randomUUID().toString()).toList());

        mvc.perform(professorRequest(GRADES_SUMMARY)
                        .param("student_ids", identifiers)
                        .param("challenge_ids", identifiers)
                        .param("mandatory_challenge_ids", identifiers))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("A request without identity is not authenticated")
    void rejectsARequestWithoutIdentity() throws Exception {
        mvc.perform(get(GRADES)).andExpect(status().isUnauthorized());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("Attempt history query parameter validation and error responses")
    void attemptHistoryParameterValidation() throws Exception {
        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("page_size", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("page_size", "51"))
                .andExpect(status().isBadRequest());
        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("type", "INVALID_TYPE"))
                .andExpect(status().isBadRequest());
        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("state", "notStarted"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("search", "a".repeat(121)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("Page size 50 is accepted and default page=0 page_size=8 are applied")
    void acceptsPageSize50AndAppliesDefaults() throws Exception {
        StudentAttemptHistoryResponse historyResponse = new StudentAttemptHistoryResponse(
                List.of(),
                new AttemptHistoryPaginationResponse(0, 50, 0, 0),
                new AttemptHistorySummaryResponse(
                        STUDENT_ID, BigDecimal.valueOf(85), CourseGradeStatus.APPROVED,
                        CourseGradeRule.AVERAGE_MANDATORY, 60, LocalDateTime.of(2026, 10, 16, 12, 0),
                        0, 0, 0, 0, 0, 0, BigDecimal.ZERO.setScale(2)),
                null,
                true,
                LocalDateTime.of(2026, 10, 16, 12, 0));

        when(courseGradeQueries.getOwnAttemptHistory(any(), any(), any(), eq(COURSE_ID), any()))
                .thenReturn(historyResponse);

        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("page_size", "50"))
                .andExpect(status().isOk());

        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT"))
                .andExpect(status().isOk());

        ArgumentCaptor<AttemptHistoryQuery> captor = ArgumentCaptor.forClass(AttemptHistoryQuery.class);
        verify(courseGradeQueries, org.mockito.Mockito.atLeastOnce())
                .getOwnAttemptHistory(eq(STUDENT_ID), any(), any(), eq(COURSE_ID), captor.capture());
        AttemptHistoryQuery lastQuery = captor.getValue();
        assertThat(lastQuery.page()).isZero();
        assertThat(lastQuery.pageSize()).isEqualTo(8);
    }

    @Test
    @DisplayName("Authenticated student scoping: extra student_id query param has no effect on identity")
    void extraStudentIdQueryParamHasNoEffectOnIdentity() throws Exception {
        StudentAttemptHistoryResponse historyResponse = new StudentAttemptHistoryResponse(
                List.of(),
                new AttemptHistoryPaginationResponse(0, 8, 0, 0),
                new AttemptHistorySummaryResponse(
                        STUDENT_ID, BigDecimal.valueOf(85), CourseGradeStatus.APPROVED,
                        CourseGradeRule.AVERAGE_MANDATORY, 60, LocalDateTime.of(2026, 10, 16, 12, 0),
                        0, 0, 0, 0, 0, 0, BigDecimal.ZERO.setScale(2)),
                null,
                true,
                LocalDateTime.of(2026, 10, 16, 12, 0));

        when(courseGradeQueries.getOwnAttemptHistory(any(), any(), any(), eq(COURSE_ID), any()))
                .thenReturn(historyResponse);

        UUID rogueStudentId = UUID.randomUUID();
        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT")
                        .param("student_id", rogueStudentId.toString())
                        .param("studentId", rogueStudentId.toString()))
                .andExpect(status().isOk());

        verify(courseGradeQueries).getOwnAttemptHistory(
                eq(STUDENT_ID), eq(List.of("ROLE_STUDENT")), any(), eq(COURSE_ID), any());
    }

    @Test
    @DisplayName("Focus key is present when challenge_id is passed and absent when omitted")
    void focusKeyPresentOnlyWhenRequested() throws Exception {
        StudentAttemptHistoryResponse withFocus = new StudentAttemptHistoryResponse(
                List.of(),
                new AttemptHistoryPaginationResponse(0, 8, 1, 1),
                new AttemptHistorySummaryResponse(
                        STUDENT_ID, BigDecimal.valueOf(85), CourseGradeStatus.APPROVED,
                        CourseGradeRule.AVERAGE_MANDATORY, 60, LocalDateTime.of(2026, 10, 16, 12, 0),
                        1, 1, 1, 1, 0, 100, BigDecimal.valueOf(25).setScale(2)),
                new AttemptHistoryFocusResponse(true, 0, 0),
                true,
                LocalDateTime.of(2026, 10, 16, 12, 0));

        StudentAttemptHistoryResponse withoutFocus = new StudentAttemptHistoryResponse(
                List.of(),
                new AttemptHistoryPaginationResponse(0, 8, 1, 1),
                new AttemptHistorySummaryResponse(
                        STUDENT_ID, BigDecimal.valueOf(85), CourseGradeStatus.APPROVED,
                        CourseGradeRule.AVERAGE_MANDATORY, 60, LocalDateTime.of(2026, 10, 16, 12, 0),
                        1, 1, 1, 1, 0, 100, BigDecimal.valueOf(25).setScale(2)),
                null,
                true,
                LocalDateTime.of(2026, 10, 16, 12, 0));

        when(courseGradeQueries.getOwnAttemptHistory(any(), any(), any(), eq(COURSE_ID), any()))
                .thenReturn(withFocus)
                .thenReturn(withoutFocus);

        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT").param("challenge_id", CHALLENGE_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.focus").exists())
                .andExpect(jsonPath("$.focus.found").value(true))
                .andExpect(jsonPath("$.focus.page").value(0))
                .andExpect(jsonPath("$.focus.index").value(0));

        mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.focus").doesNotExist());
    }

    @Test
    @DisplayName("Wire example: asserts exact snake_case response structure and prints example JSON")
    void wireExampleAssertsSnakeCaseStructureAndPrintsJson() throws Exception {
        UUID attemptId = UUID.randomUUID();
        StudentAttemptHistoryResponse sample = new StudentAttemptHistoryResponse(
                List.of(new CourseGradeChallengeResponse(
                        CHALLENGE_ID, "TP 1 - Algoritmos", ChallengeType.THEORETICAL, true, WEIGHT, 60,
                        new BigDecimal("85.00"), new BigDecimal("85.00"), attemptId, null, 150, new BigDecimal("45.00"),
                        ChallengeProgressStatus.COMPLETED, 1, 0, false, false,
                        List.of(new AttemptDetailResponse(
                                attemptId, 1, ChallengeCategory.NORMAL, null, null, null, null, null, 1200L,
                                new BigDecimal("85.00"), new BigDecimal("85.00"), null,
                                LocalDateTime.of(2026, 10, 15, 17, 30), false,
                                null, null, null, null, null, null, null, null)))),
                new AttemptHistoryPaginationResponse(0, 8, 1, 1),
                new AttemptHistorySummaryResponse(
                        STUDENT_ID, new BigDecimal("85.00"), CourseGradeStatus.APPROVED,
                        CourseGradeRule.AVERAGE_MANDATORY, 60, LocalDateTime.of(2026, 10, 16, 12, 0),
                        1, 1, 1, 1, 0, 150, new BigDecimal("45.00")),
                new AttemptHistoryFocusResponse(true, 0, 0),
                true,
                LocalDateTime.of(2026, 10, 16, 12, 0));

        when(courseGradeQueries.getOwnAttemptHistory(any(), any(), any(), eq(COURSE_ID), any()))
                .thenReturn(sample);

        String json = mvc.perform(userRequest(ATTEMPT_HISTORY, "STUDENT")
                        .param("challenge_id", CHALLENGE_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.data[0].counted_score").value(85.00))
                .andExpect(jsonPath("$.data[0].counted_attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.pagination.page").value(0))
                .andExpect(jsonPath("$.pagination.page_size").value(8))
                .andExpect(jsonPath("$.pagination.total_items").value(1))
                .andExpect(jsonPath("$.pagination.total_pages").value(1))
                .andExpect(jsonPath("$.summary.student_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.summary.final_score").value(85.00))
                .andExpect(jsonPath("$.summary.status").value("APPROVED"))
                .andExpect(jsonPath("$.summary.rule").value("AVERAGE_MANDATORY"))
                .andExpect(jsonPath("$.summary.approval_threshold").value(60))
                .andExpect(jsonPath("$.summary.calculated_at").exists())
                .andExpect(jsonPath("$.summary.challenges_total").value(1))
                .andExpect(jsonPath("$.summary.challenges_passed").value(1))
                .andExpect(jsonPath("$.summary.mandatory_total").value(1))
                .andExpect(jsonPath("$.summary.mandatory_passed").value(1))
                .andExpect(jsonPath("$.summary.pending_correction").value(0))
                .andExpect(jsonPath("$.summary.xp").value(150))
                .andExpect(jsonPath("$.summary.coins").value(45.00))
                .andExpect(jsonPath("$.focus.found").value(true))
                .andExpect(jsonPath("$.focus.page").value(0))
                .andExpect(jsonPath("$.focus.index").value(0))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.timestamp").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        System.out.println("=== REAL EXAMPLE JSON RESPONSE ===");
        System.out.println(json);
        System.out.println("==================================");
    }

    private CourseGradesResponse grades() {
        return new CourseGradesResponse(
                COURSE_ID, LocalDateTime.of(2026, 10, 16, 12, 0), CourseGradeRule.AVERAGE_MANDATORY, 60,
                List.of(grade()), 1);
    }

    private CourseGradeResponse grade() {
        return new CourseGradeResponse(
                STUDENT_ID, new BigDecimal("80.50"), CourseGradeStatus.APPROVED,
                CourseGradeRule.AVERAGE_MANDATORY, 60, 3, 2, 2, 1, 1,
                LocalDateTime.of(2026, 10, 15, 18, 0));
    }

    private CourseGradeMatrixResponse matrix() {
        return new CourseGradeMatrixResponse(
                COURSE_ID, LocalDateTime.of(2026, 10, 16, 12, 0), CourseGradeRule.AVERAGE_MANDATORY, 60,
                List.of(new CourseGradeMatrixChallengeResponse(
                        CHALLENGE_ID, "TP 2", ChallengeType.THEORETICAL, true, WEIGHT, 60)),
                List.of(new CourseGradeMatrixRowResponse(
                        STUDENT_ID, new BigDecimal("85.00"), CourseGradeStatus.IN_PROGRESS,
                        List.of(new CourseGradeMatrixCellResponse(
                                CHALLENGE_ID, new BigDecimal("85.00"), UUID.randomUUID(), null,
                                ChallengeProgressStatus.COMPLETED, 1, false, false)))), 1);
    }

    private CourseGradeBreakdownResponse breakdown(UUID attemptId) {
        return new CourseGradeBreakdownResponse(
                STUDENT_ID, new BigDecimal("85.00"), CourseGradeStatus.APPROVED, CourseGradeRule.AVERAGE_MANDATORY,
                60, LocalDateTime.of(2026, 10, 16, 12, 0),
                List.of(new CourseGradeChallengeResponse(
                        CHALLENGE_ID, "TP 2", ChallengeType.THEORETICAL, true, WEIGHT, 60,
                        new BigDecimal("85.00"), new BigDecimal("85.00"), attemptId, null, 228,
                        new BigDecimal("50.00"),
                        ChallengeProgressStatus.COMPLETED, 2, 1, false, false,
                        List.of(new AttemptDetailResponse(
                                attemptId, 1, ChallengeCategory.NORMAL, null, null, null, null, null, 1800L,
                                new BigDecimal("85.00"), new BigDecimal("85.00"), null,
                                LocalDateTime.of(2026, 10, 15, 17, 55), false,
                                null, null, null, null, null, null, null, null)))));
    }

    private CourseGradeFilters requestedFilters() {
        ArgumentCaptor<CourseGradeFilters> filters = ArgumentCaptor.forClass(CourseGradeFilters.class);
        verify(courseGradeQueries).getCourseGrades(any(), any(), any(), eq(COURSE_ID), filters.capture());
        return filters.getValue();
    }

    private MockHttpServletRequestBuilder professorRequest(String path) {
        return userRequest(path, "PROFESSOR");
    }

    private MockHttpServletRequestBuilder userRequest(String path, String role) {
        return get(path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
