package ar.edu.utn.frc.tup.p4.assessment.adjustment.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentManualGradingException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceExceptionHandler;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP, gateway identity and the real cohort policy run before every grade adjustment operation. */
@WebMvcTest(GradeAdjustmentController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, EvidenceExceptionHandler.class, GradeAdjustmentExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, EvidenceAccessPolicy.class, TeachingCourseAccessPolicy.class})
class GradeAdjustmentControllerTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID ADJUSTMENT = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID CORRECTION = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID REVIEW = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final String PATH = "/api/practical-challenge/assessment/attempts/" + ATTEMPT
            + "/grade-adjustments";
    private static final String CREATE_BODY = """
            {"quality":80.00,"reason":"Compiles; a missing semicolon cost the grade.",
             "code_review_id":"66666666-6666-6666-6666-666666666666"}
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AttemptGradeAdjustmentService adjustments;

    @MockitoBean
    private AttemptJpaRepository attempts;

    @MockitoBean
    private TeachingMembershipPort memberships;

    @MockitoBean
    private ClosedCourseGuard closedCourse;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void attemptExists() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId("student-1").courseCohortId("cohort-1").build()));
    }

    @Test
    void assignedProfessorConfirmsAGradeAndReadsItWithSnakeCaseWire() throws Exception {
        assignedProfessor();
        when(adjustments.adjust(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(adjustment());
        when(adjustments.view(ATTEMPT)).thenReturn(new AttemptGradeAdjustmentService.GradeView(ATTEMPT, 2,
                new BigDecimal("80.00"), null, List.of(adjustment())));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.adjustment_id").value(ADJUSTMENT.toString()))
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT))
                .andExpect(jsonPath("$.grade_revision").value(2))
                .andExpect(jsonPath("$.previous_quality").value(70.00))
                .andExpect(jsonPath("$.quality").value(80.00))
                .andExpect(jsonPath("$.performed_by_user_id").value("professor-1"))
                .andExpect(jsonPath("$.confirmed_at").value("2026-10-21T12:00:00Z"))
                .andExpect(jsonPath("$.correction_id").value(CORRECTION.toString()))
                .andExpect(jsonPath("$.code_review_id").value(REVIEW.toString()))
                .andExpect(jsonPath("$.minimums_waived").value(false))
                .andExpect(jsonPath("$.origin").value("MANUAL"))
                .andExpect(jsonPath("$.delivery_status").doesNotExist());
        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT))
                .andExpect(jsonPath("$.current_revision").value(2))
                .andExpect(jsonPath("$.current_quality").value(80.00))
                .andExpect(jsonPath("$.adjustments[0].grade_revision").value(2));
        verify(adjustments).adjust(ATTEMPT, "professor-1", new AdjustCommand(new BigDecimal("80.00"),
                "Compiles; a missing semicolon cost the grade.", REVIEW, false));
    }

    @Test
    void aGradeWithoutCitedReviewIsAcceptedWithoutCodeReviewId() throws Exception {
        assignedProfessor();
        when(adjustments.adjust(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(adjustment());

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quality\":80,\"reason\":\"Fair.\"}")).andExpect(status().isCreated());
        verify(adjustments).adjust(ATTEMPT, "professor-1", new AdjustCommand(new BigDecimal("80"), "Fair.", null, false));
    }

    @Test
    void aGradeWithoutReasonIsAccepted() throws Exception {
        assignedProfessor();
        when(adjustments.adjust(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(adjustment());

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quality\":80}")).andExpect(status().isCreated());
        verify(adjustments).adjust(ATTEMPT, "professor-1", new AdjustCommand(new BigDecimal("80"), null, null, false));
    }

    @Test
    void criterionAdjustmentRoutesToAdjustCriteriaAndSerializesBreakdownInSnakeCase() throws Exception {
        assignedProfessor();
        GradeAdjustment stored = new GradeAdjustment(ADJUSTMENT, ATTEMPT, 2, new BigDecimal("55.00"),
                new BigDecimal("65.00"), "Edge cases fixed.", "professor-1", NOW, CORRECTION, null,
                GradeAdjustmentOrigin.MANUAL, null, false, Boolean.TRUE, true, List.of(
                        new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "c1", "Correctness",
                                new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("75"),
                                new BigDecimal("45.00"), new BigDecimal("60"), Boolean.TRUE, false, true,
                                "NON_DETERMINISTIC", null)));
        when(adjustments.adjustCriteria(eq(ATTEMPT), eq("professor-1"), any(CriteriaCommand.class)))
                .thenReturn(stored);
        when(adjustments.view(ATTEMPT)).thenReturn(new AttemptGradeAdjustmentService.GradeView(ATTEMPT, 2,
                new BigDecimal("65.00"), Boolean.TRUE, List.of(stored)));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Edge cases fixed.","expected_revision":1,
                                 "criteria":[{"criterion_id":"c1","score":75}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.criteria_revision").value(true))
                .andExpect(jsonPath("$.required_minimums_met").value(true))
                .andExpect(jsonPath("$.criteria[0].kind").value("CRITERION"))
                .andExpect(jsonPath("$.criteria[0].criterion_id").value("c1"))
                .andExpect(jsonPath("$.criteria[0].edited").value(true))
                .andExpect(jsonPath("$.criteria[0].minimum_met").value(true))
                .andExpect(jsonPath("$.criteria[0].capped").doesNotExist());

        mvc.perform(get(PATH).headers(identity("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.required_minimums_met").value(true))
                .andExpect(jsonPath("$.adjustments[0].criteria_revision").value(true))
                .andExpect(jsonPath("$.adjustments[0].criteria[0].criterion_id").value("c1"));
    }

    @Test
    void dimensionAdjustmentSerializesCappedAndOmitsMinimums() throws Exception {
        assignedProfessor();
        GradeAdjustment stored = new GradeAdjustment(ADJUSTMENT, ATTEMPT, 2, new BigDecimal("68.00"),
                new BigDecimal("39.20"), "Correctness below threshold.", "professor-1", NOW, CORRECTION, null,
                GradeAdjustmentOrigin.MANUAL, null, false, null, true, List.of(
                        new GradeAdjustmentCriterion(GradeAdjustmentKind.DIMENSION, "STYLE", "Style",
                                new BigDecimal("20"), new BigDecimal("20"), new BigDecimal("100"),
                                new BigDecimal("0.00"), null, null, false, false, "STATIC", Boolean.TRUE)));
        when(adjustments.adjustCriteria(eq(ATTEMPT), eq("professor-1"), any(CriteriaCommand.class)))
                .thenReturn(stored);

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Correctness below threshold.","expected_revision":1,
                                 "dimensions":[{"dimension":"CORRECTNESS","score":49}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.criteria_revision").value(true))
                .andExpect(jsonPath("$.required_minimums_met").doesNotExist())
                .andExpect(jsonPath("$.criteria[0].kind").value("DIMENSION"))
                .andExpect(jsonPath("$.criteria[0].criterion_id").value("STYLE"))
                .andExpect(jsonPath("$.criteria[0].capped").value(true))
                .andExpect(jsonPath("$.criteria[0].minimum").doesNotExist())
                .andExpect(jsonPath("$.criteria[0].minimum_met").doesNotExist());
    }

    @Test
    void staleRevisionAnswers409WithCurrentRevisionInParamsAndErrors() throws Exception {
        assignedProfessor();
        when(adjustments.adjustCriteria(eq(ATTEMPT), eq("professor-1"), any(CriteriaCommand.class)))
                .thenThrow(new GradeAdjustmentStaleException(3));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Retry","expected_revision":2,
                                 "criteria":[{"criterion_id":"c1","score":75}]}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GRADE_ADJUSTMENT_STALE_REVISION"))
                .andExpect(jsonPath("$.params.current_revision").value(3))
                .andExpect(jsonPath("$.errors[0].field").value("expected_revision"))
                .andExpect(jsonPath("$.errors[0].code").value("GRADE_ADJUSTMENT_STALE_REVISION"))
                .andExpect(jsonPath("$.errors[0].params.current_revision").value(3));
    }

    @Test
    void criteriaUnavailableAnswers409WithErrorsFieldAndParamsForBothKindsAndDisabledAnswers503() throws Exception {
        assignedProfessor();
        when(adjustments.adjustCriteria(eq(ATTEMPT), eq("professor-1"), any(CriteriaCommand.class)))
                .thenThrow(new GradeAdjustmentCriteriaUnavailableException("No frozen criteria.", "criteria"))
                .thenThrow(new GradeAdjustmentCriteriaUnavailableException("No frozen dimensions.", "dimensions"))
                .thenThrow(new GradeAdjustmentCriteriaDisabledException());

        String criteriaBody = """
                {"reason":"Update","expected_revision":1,"criteria":[{"criterion_id":"c1","score":75}]}
                """;
        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(criteriaBody))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE"))
                .andExpect(jsonPath("$.errors[0].field").value("criteria"))
                .andExpect(jsonPath("$.errors[0].code").value("GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE"))
                .andExpect(jsonPath("$.errors[0].params").isMap());

        String dimensionsBody = """
                {"reason":"Update","expected_revision":1,"dimensions":[{"dimension":"STYLE","score":75}]}
                """;
        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(dimensionsBody))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE"))
                .andExpect(jsonPath("$.errors[0].field").value("dimensions"))
                .andExpect(jsonPath("$.errors[0].code").value("GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE"))
                .andExpect(jsonPath("$.errors[0].params").isMap());

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(criteriaBody))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("GRADE_ADJUSTMENT_CRITERIA_DISABLED"));
    }

    @Test
    void compatibilityConstructorsAndDefaultExceptionFormsBehaveConsistently() throws Exception {
        var compatRequest = new ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.CreateGradeAdjustmentRequest(
                new BigDecimal("85.00"), "Global compat", REVIEW, Boolean.TRUE);
        org.assertj.core.api.Assertions.assertThat(compatRequest.quality()).isEqualByComparingTo("85.00");
        org.assertj.core.api.Assertions.assertThat(compatRequest.criteria()).isNull();
        org.assertj.core.api.Assertions.assertThat(compatRequest.dimensions()).isNull();
        org.assertj.core.api.Assertions.assertThat(compatRequest.expectedRevision()).isNull();

        assignedProfessor();
        when(adjustments.adjustCriteria(eq(ATTEMPT), eq("professor-1"), any(CriteriaCommand.class)))
                .thenThrow(new GradeAdjustmentStaleException())
                .thenThrow(new GradeAdjustmentCriteriaUnavailableException("Missing baseline."));

        String body = """
                {"reason":"Retry","expected_revision":2,"criteria":[{"criterion_id":"c1","score":75}]}
                """;
        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GRADE_ADJUSTMENT_STALE_REVISION"))
                .andExpect(jsonPath("$.errors[0].field").value("expected_revision"))
                .andExpect(jsonPath("$.params").isEmpty());

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE"))
                .andExpect(jsonPath("$.errors[0].field").value("criteria"));
    }

    @Test
    void realServiceValidationErrorsExposeSnakeCaseFieldsOverHttp() throws Exception {
        var adjustmentRepo = mock(ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.class);
        var correctionRepo = mock(ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository.class);
        var publisher = mock(ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher.class);
        var baselineProvider = mock(ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.class);
        var realService = new AttemptGradeAdjustmentService(
                adjustmentRepo, correctionRepo, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC),
                publisher, baselineProvider, true);

        var attemptRepo = mock(AttemptJpaRepository.class);
        when(attemptRepo.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId("student-1").courseCohortId("cohort-1").build()));
        var policy = mock(EvidenceAccessPolicy.class);
        when(policy.canReadEvidence(eq("professor-1"), any(), any())).thenReturn(true);
        var closedGuard = mock(ClosedCourseGuard.class);

        var standalone = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(new GradeAdjustmentController(realService, attemptRepo, policy, closedGuard))
                .setControllerAdvice(new GradeAdjustmentExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge")
                .build();
        var auth = new org.springframework.security.authentication.TestingAuthenticationToken(
                "professor-1", null, "ROLE_PROFESSOR");

        standalone.perform(post(PATH).principal(auth).header(IdentityHeaders.USER_ID, "professor-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quality":80,"reason":"","criteria":[{"criterion_id":"c1","score":105}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field=='quality')].code").value("VALIDATION_INVALID_VALUE"))
                .andExpect(jsonPath("$.errors[?(@.field=='expected_revision')].code").value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.errors[?(@.field=='reason')].code").value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.errors[?(@.field=='criteria[0].score')].code")
                        .value("GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE"));

        standalone.perform(post(PATH).principal(auth).header(IdentityHeaders.USER_ID, "professor-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Ok","expected_revision":1,"dimensions":[{"dimension":"","score":50.123}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[?(@.field=='dimensions[0].dimension')].code")
                        .value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.errors[?(@.field=='dimensions[0].score')].code")
                        .value("GRADE_ADJUSTMENT_SCORE_PRECISION"));
    }

    @Test
    void aProfessorWaivesTheFailedMinimumsAndReadsTheWaiverAndTheMinimumFact() throws Exception {
        assignedProfessor();
        GradeAdjustment waived = new GradeAdjustment(ADJUSTMENT, ATTEMPT, 2, new BigDecimal("70.00"),
                new BigDecimal("80.00"), "Minimums waived.", "professor-1", NOW, CORRECTION, null,
                GradeAdjustmentOrigin.MANUAL, null, true);
        when(adjustments.adjust(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(waived);
        when(adjustments.view(ATTEMPT)).thenReturn(new AttemptGradeAdjustmentService.GradeView(ATTEMPT, 2,
                new BigDecimal("80.00"), false, List.of(waived)));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quality\":80,\"reason\":\"Minimums waived.\",\"minimums_waived\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.minimums_waived").value(true));
        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.required_minimums_met").value(false))
                .andExpect(jsonPath("$.adjustments[0].minimums_waived").value(true));
        verify(adjustments).adjust(ATTEMPT, "professor-1", new AdjustCommand(new BigDecimal("80"),
                "Minimums waived.", null, true));
    }

    @Test
    void invalidGradeAnswersFieldErrorsInSnakeCase() throws Exception {
        assignedProfessor();
        when(adjustments.adjust(eq(ATTEMPT), eq("professor-1"), any())).thenThrow(new GradeAdjustmentValidationException(
                List.of(new FieldIssue("quality", PracticalErrorCode.VALIDATION_OUT_OF_RANGE,
                        Map.of("min", 0, "max", 100)))));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("quality"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"));
    }

    @Test
    void anAttemptWithoutFinalCorrectionAnswersConflict() throws Exception {
        assignedProfessor();
        when(adjustments.adjust(eq(ATTEMPT), eq("professor-1"), any())).thenThrow(
                new GradeAdjustmentConflictException("The attempt has no final correction to adjust."));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isConflict());
    }

    @Test
    void anAttemptGradedByTheMotorAnswersConflictWithItsOwnType() throws Exception {
        assignedProfessor();
        when(adjustments.adjust(eq(ATTEMPT), eq("professor-1"), any()))
                .thenThrow(new GradeAdjustmentManualGradingException());

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/grade-adjustment-manual-grading"));
    }

    @Test
    void aClosedCourseAnswersConflictAndNothingIsStored() throws Exception {
        assignedProfessor();
        doThrow(new GradeAdjustmentConflictException("The course is closed, so the grade can no longer be adjusted."))
                .when(closedCourse).assertOpen("cohort-1");

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isConflict());
        verifyNoInteractions(adjustments);
    }

    @Test
    void aCourseThatCannotBeReadAnswersServiceUnavailableAndNothingIsStored() throws Exception {
        assignedProfessor();
        doThrow(new CourseCohortUnavailableException(new IllegalStateException("Unavailable")))
                .when(closedCourse).assertOpen("cohort-1");

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.params.dependency").value("courses"));
        verifyNoInteractions(adjustments);
    }

    @Test
    void readingTheGradeOfAClosedCourseIsStillAllowed() throws Exception {
        assignedProfessor();
        when(adjustments.view(ATTEMPT)).thenReturn(new AttemptGradeAdjustmentService.GradeView(ATTEMPT, 1,
                new BigDecimal("70.00"), null, List.of()));

        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isOk());
        verifyNoInteractions(closedCourse);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "ADMIN", "GESTOR", "UNKNOWN"})
    void otherRolesCannotReachTheGradeAdjustments(String role) throws Exception {
        assertAllOperationsDenied(identity(role), 403);
        verifyNoInteractions(adjustments, memberships);
    }

    @Test
    void unassignedProfessorCannotReachTheGradeAdjustments() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.empty());

        assertAllOperationsDenied(identity("PROFESSOR"), 403);
        verifyNoInteractions(adjustments);
    }

    @Test
    void membershipOutageNeverReachesTheService() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1"))
                .thenThrow(new TeachingMembershipUnavailableException(new IllegalStateException("Unavailable")));

        assertAllOperationsDenied(identity("PROFESSOR"), 503);
        verifyNoInteractions(adjustments);
    }

    @Test
    void missingIdentityCannotReachTheGradeAdjustments() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        assertAllOperationsDenied(headers, 401);
        verifyNoInteractions(adjustments, memberships);
    }

    private void assignedProfessor() {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("cohort-1", "professor-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private void assertAllOperationsDenied(HttpHeaders headers, int expected) throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get(PATH), post(PATH).content(CREATE_BODY))) {
            mvc.perform(request.headers(headers).contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().is(expected));
        }
    }

    private HttpHeaders identity(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, "professor-1");
        headers.set(IdentityHeaders.USER_ROLES, role);
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private static GradeAdjustment adjustment() {
        return new GradeAdjustment(ADJUSTMENT, ATTEMPT, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                "Compiles; a missing semicolon cost the grade.", "professor-1", NOW, CORRECTION, REVIEW,
                GradeAdjustmentOrigin.MANUAL, null, false);
    }
}
