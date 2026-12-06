package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.dtos.CommentItemDto;
import ar.edu.utn.frc.tup.p4.dtos.GeneralSurveyAnalyticsDto;
import ar.edu.utn.frc.tup.p4.dtos.NpsMetricsDto;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorEvaluationDto;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorSurveyAnalyticsDto;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySection;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyAnswerRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveySubmissionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for CohortSurveyAnalyticsService.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveImports"})
class CohortSurveyAnalyticsServiceTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private CohortSurveyRepository surveyRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CohortSurveySubmissionRepository submissionRepository;

    @Mock
    private CohortSurveyAnswerRepository answerRepository;

    @Mock
    private CourseCohortProfessorRepository professorRepository;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @Mock
    private BackofficeParameterCache parameterCache;

    private CohortSurveyAnalyticsService analyticsService;

    private UUID cohortId;
    private UUID surveyId;
    private UUID professorId;
    private CourseCohort cohort;
    private CohortSurvey survey;
    private CohortSurveyQuestion npsQuestion;
    private CohortSurveyQuestion profQuestion;

    @BeforeEach
    void setUp() {
        analyticsService = new CohortSurveyAnalyticsService(
                cohortRepository,
                surveyRepository,
                enrollmentRepository,
                submissionRepository,
                answerRepository,
                professorRepository,
                membershipResolver);
        analyticsService.setBackofficeParameterCache(parameterCache);

        // Default: caller is staff with read access (an ADMIN test never resolves it)
        lenient().when(membershipResolver.getMembership(any(UUID.class)))
                .thenReturn(new CohortMembership(cohortId, CohortStatus.ARCHIVED, CohortMembershipRole.PROFESSOR, true, true));

        cohortId = UUID.randomUUID();
        surveyId = UUID.randomUUID();
        professorId = UUID.randomUUID();

        cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ARCHIVED)
                .active(true)
                .build();
        cohort.setCourseBase(TestOrganization.courseBase(null, "Survey analytics test"));
        lenient().when(cohortRepository.findUnscopedById(cohortId)).thenReturn(Optional.of(cohort));
        BackofficeParameterResponse defaultThreshold = new BackofficeParameterResponse();
        defaultThreshold.setParameterType("SYSTEM");
        defaultThreshold.setValue(5);
        lenient().when(parameterCache.getEffective(TestOrganization.ID,
                CohortSurveyAnalyticsService.PAR_ANONYMITY_THRESHOLD_KEY))
                .thenReturn(Optional.of(defaultThreshold));

        survey = CohortSurvey.builder()
                .id(surveyId)
                .courseCohort(cohort)
                .title("Evaluación UTN")
                .active(true)
                .closedAt(LocalDateTime.now())
                .sections(new ArrayList<>())
                .build();

        npsQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Satisfacción general")
                .questionType(SurveyQuestionType.SCALE_NPS_1_10)
                .active(true)
                .build();

        CohortSurveySection generalSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(npsQuestion))
                .build();

        profQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Claridad docente")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .active(true)
                .build();

        CohortSurveySection profSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.PER_PROFESSOR)
                .active(true)
                .questions(List.of(profQuestion))
                .build();

        survey.getSections().add(generalSection);
        survey.getSections().add(profSection);
    }

    @Test
    void getGeneralAnalyticsCalculatesNpsAndParticipationCorrectly() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        // 10 eligible students, 8 submissions (80.0% participation)
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                eq(cohortId), eq(List.of(EnrollmentStatus.VALIDATED)))).thenReturn(10L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(8L);

        // NPS answers: 5 promoters (10, 10, 9, 9, 9), 2 passives (8, 7), 1 detractor (5)
        // Promoters = 5/8 = 62.5%, Passives = 2/8 = 25.0%, Detractors = 1/8 = 12.5%
        // NPS = 62.5 - 12.5 = +50.0
        List<CohortSurveyAnswer> npsAnswers = List.of(
                createNpsAnswer(10), createNpsAnswer(10),
                createNpsAnswer(9), createNpsAnswer(9), createNpsAnswer(9),
                createNpsAnswer(8), createNpsAnswer(7),
                createNpsAnswer(5)
        );
        when(answerRepository.findAllByQuestionIdAndActiveTrue(npsQuestion.getId())).thenReturn(npsAnswers);

        GeneralSurveyAnalyticsDto result = analyticsService.getGeneralAnalytics(cohortId);

        assertNotNull(result);
        assertEquals(10L, result.getTotalEligibleStudents());
        assertEquals(8L, result.getTotalSubmissionsReceived());
        assertEquals(80.0, result.getParticipationRatePercentage());

        NpsMetricsDto nps = result.getNpsMetrics();
        assertNotNull(nps);
        assertEquals(50.0, nps.getScore());
        assertEquals(5L, nps.getPromotersCount());
        assertEquals(62.5, nps.getPromotersPercentage());
        assertEquals(2L, nps.getPassivesCount());
        assertEquals(25.0, nps.getPassivesPercentage());
        assertEquals(1L, nps.getDetractorsCount());
        assertEquals(12.5, nps.getDetractorsPercentage());
        assertEquals(2L, nps.getScoreDistribution().get("10"));
        assertEquals(3L, nps.getScoreDistribution().get("9"));
    }

    @Test
    void getProfessorAnalyticsCalculatesFavorableRatings() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(5L);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .institutionalEmail("usuario20@example.com")
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        // 3 Excelente, 1 Muy Bueno, 1 Regular (4 favorable out of 5 valid = 80.0%)
        List<CohortSurveyAnswer> answers = List.of(
                createProfAnswer("EXCELENTE"),
                createProfAnswer("EXCELENTE"),
                createProfAnswer("EXCELENTE"),
                createProfAnswer("MUY_BUENO"),
                createProfAnswer("REGULAR")
        );
        when(answerRepository.findAllByQuestionIdAndTargetProfessorIdAndActiveTrue(
                profQuestion.getId(), professorId)).thenReturn(answers);

        ProfessorSurveyAnalyticsDto result = analyticsService.getProfessorAnalytics(cohortId);

        assertNotNull(result);
        assertEquals(1, result.getEvaluations().size());
        ProfessorEvaluationDto evaluation = result.getEvaluations().get(0);
        assertEquals(professorId, evaluation.getProfessorId());
        assertEquals(80.0, evaluation.getFavorableRatingPercentage());
        assertEquals(1, evaluation.getQuestions().size());
        assertEquals(3L, evaluation.getQuestions().get(0).getOptionCounts().get("EXCELENTE"));
    }

    @Test
    void getQualitativeCommentsReturnsPage() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(5L);

        // Add a text question to the survey for this test
        UUID questionId = UUID.randomUUID();
        CohortSurveyQuestion textQuestion = CohortSurveyQuestion.builder()
                .id(questionId)
                .questionText("Feedback abierto")
                .questionType(SurveyQuestionType.TEXT)
                .active(true)
                .build();
        CohortSurveySection textSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(textQuestion))
                .build();
        survey.getSections().add(textSection);

        CohortSurveyAnswer commentAnswer = CohortSurveyAnswer.builder()
                .id(UUID.randomUUID())
                .question(textQuestion)
                .textValue("Excelente curso muy recomendado")
                .createdDatetime(LocalDateTime.now())
                .active(true)
                .build();

        when(answerRepository.findTextAnswersByQuestionId(eq(questionId), any()))
                .thenReturn(new PageImpl<>(List.of(commentAnswer)));

        Page<CommentItemDto> comments = analyticsService.getQualitativeComments(
                cohortId, questionId, PageRequest.of(0, 10));

        assertNotNull(comments);
        assertEquals(1, comments.getTotalElements());
        assertEquals("Excelente curso muy recomendado", comments.getContent().get(0).getTextValue());
    }

    @Test
    void getGeneralAnalyticsThrowsNotFoundWhenCohortMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> analyticsService.getGeneralAnalytics(cohortId));
    }

    @Test
    void getGeneralAnalyticsThrowsNotFoundWhenSurveyMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> analyticsService.getGeneralAnalytics(cohortId));
    }

    @Test
    void getProfessorAnalyticsThrowsNotFoundWhenSurveyMissing() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> analyticsService.getProfessorAnalytics(cohortId));
    }

    @Test
    void getProfessorAnalyticsWhenNoProfessorsAssignedReturnsEmptyList() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(5L);
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of());

        ProfessorSurveyAnalyticsDto result = analyticsService.getProfessorAnalytics(cohortId);

        assertNotNull(result);
        assertEquals(0, result.getEvaluations().size());
    }

    @Test
    void getQualitativeCommentsThrowsNotFoundWhenSurveyMissing() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () ->
                analyticsService.getQualitativeComments(cohortId, UUID.randomUUID(), PageRequest.of(0, 10)));
    }

    @Test
    void getQualitativeCommentsResolvesFirstTextQuestionWhenQuestionIdNull() {
        CohortSurveyQuestion textQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Feedback abierto")
                .questionType(SurveyQuestionType.TEXT)
                .active(true)
                .build();
        CohortSurveySection textSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(textQuestion))
                .build();
        survey.getSections().add(textSection);

        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(5L);

        CohortSurveyAnswer commentAnswer = CohortSurveyAnswer.builder()
                .id(UUID.randomUUID())
                .question(textQuestion)
                .textValue("Comentario de prueba")
                .createdDatetime(LocalDateTime.now())
                .active(true)
                .build();
        when(answerRepository.findTextAnswersByQuestionId(eq(textQuestion.getId()), any()))
                .thenReturn(new PageImpl<>(List.of(commentAnswer)));

        Page<CommentItemDto> comments = analyticsService.getQualitativeComments(
                cohortId, null, PageRequest.of(0, 10));

        assertNotNull(comments);
        assertEquals(1, comments.getTotalElements());
        assertEquals("Feedback abierto", comments.getContent().get(0).getQuestionText());
    }

    @Test
    void getQualitativeCommentsSkipsInactiveAndPerProfessorSectionsWhenResolvingDefaultQuestion() {
        CohortSurveyQuestion profQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Feedback profesor")
                .questionType(SurveyQuestionType.TEXT)
                .active(true)
                .build();
        CohortSurveySection profSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.PER_PROFESSOR)
                .active(true)
                .questions(List.of(profQuestion))
                .build();

        CohortSurveyQuestion inactiveQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Pregunta inactiva")
                .questionType(SurveyQuestionType.TEXT)
                .active(true)
                .build();
        CohortSurveySection inactiveSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(false)
                .questions(List.of(inactiveQuestion))
                .build();

        CohortSurveyQuestion validGeneralQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Feedback general")
                .questionType(SurveyQuestionType.TEXT)
                .active(true)
                .build();
        CohortSurveySection validSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(validGeneralQuestion))
                .build();

        survey.getSections().add(profSection);
        survey.getSections().add(inactiveSection);
        survey.getSections().add(validSection);

        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(5L);

        CohortSurveyAnswer commentAnswer = CohortSurveyAnswer.builder()
                .id(UUID.randomUUID())
                .question(validGeneralQuestion)
                .textValue("Comentario general")
                .createdDatetime(LocalDateTime.now())
                .active(true)
                .build();
        when(answerRepository.findTextAnswersByQuestionId(eq(validGeneralQuestion.getId()), any()))
                .thenReturn(new PageImpl<>(List.of(commentAnswer)));

        Page<CommentItemDto> comments = analyticsService.getQualitativeComments(
                cohortId, null, PageRequest.of(0, 10));

        assertNotNull(comments);
        assertEquals(1, comments.getTotalElements());
        assertEquals("Feedback general", comments.getContent().get(0).getQuestionText());
        verify(answerRepository).findTextAnswersByQuestionId(eq(validGeneralQuestion.getId()), any());
    }

    @Test
    void getQualitativeCommentsReturnsEmptyPageWhenNoTextQuestionsExist() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(5L);

        Page<CommentItemDto> comments = analyticsService.getQualitativeComments(
                cohortId, null, PageRequest.of(0, 10));

        assertNotNull(comments);
        assertEquals(0, comments.getTotalElements());
    }

    @Test
    void getQualitativeCommentsReturnsEmptyPageWhenSurveyOpen() {
        survey.setClosedAt(null);
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(10L);

        Page<CommentItemDto> comments = analyticsService.getQualitativeComments(
                cohortId, null, PageRequest.of(0, 10));

        assertNotNull(comments);
        assertEquals(0, comments.getTotalElements());
    }

    @Test
    void getQualitativeCommentsReturnsEmptyPageWhenSubmissionsBelowThreshold() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(3L);

        Page<CommentItemDto> comments = analyticsService.getQualitativeComments(
                cohortId, null, PageRequest.of(0, 10));

        assertNotNull(comments);
        assertEquals(0, comments.getTotalElements());
    }

    @Test
    void getGeneralAnalyticsHandlesMissingNpsQuestionAndStringOrInvalidScores() {
        // Survey without NPS question
        CohortSurvey surveyNoNps = CohortSurvey.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .title("Sin NPS")
                .active(true)
                .closedAt(LocalDateTime.now())
                .sections(new ArrayList<>())
                .build();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(surveyNoNps));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(any(), any())).thenReturn(5L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(any())).thenReturn(6L);

        GeneralSurveyAnalyticsDto resultNoNps = analyticsService.getGeneralAnalytics(cohortId);
        assertNull(resultNoNps.getNpsMetrics());

        // Now with NPS question and varied answers (numeric null with valid string, invalid string, out of bounds)
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        List<CohortSurveyAnswer> diverseAnswers = List.of(
                CohortSurveyAnswer.builder().id(UUID.randomUUID()).selectedOption("10").active(true).build(),
                CohortSurveyAnswer.builder().id(UUID.randomUUID()).selectedOption("not-number").active(true).build(),
                CohortSurveyAnswer.builder().id(UUID.randomUUID()).numericValue(0).active(true).build(),
                CohortSurveyAnswer.builder().id(UUID.randomUUID()).numericValue(11).active(true).build(),
                CohortSurveyAnswer.builder().id(UUID.randomUUID()).numericValue(8).active(true).build(), // passive
                CohortSurveyAnswer.builder().id(UUID.randomUUID()).numericValue(4).active(true).build()  // detractor
        );
        when(answerRepository.findAllByQuestionIdAndActiveTrue(npsQuestion.getId())).thenReturn(diverseAnswers);

        GeneralSurveyAnalyticsDto resultWithNps = analyticsService.getGeneralAnalytics(cohortId);
        assertNotNull(resultWithNps.getNpsMetrics());
        assertEquals(1, resultWithNps.getNpsMetrics().getPromotersCount());
        assertEquals(1, resultWithNps.getNpsMetrics().getPassivesCount());
        assertEquals(1, resultWithNps.getNpsMetrics().getDetractorsCount());
    }

    @Test
    void getGeneralAnalyticsHidesMetricsWhenSurveyNotClosed() {
        survey.setClosedAt(null);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(eq(cohortId), any())).thenReturn(10L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(10L);

        GeneralSurveyAnalyticsDto dto = analyticsService.getGeneralAnalytics(cohortId);

        assertNotNull(dto);
        assertEquals(10L, dto.getTotalEligibleStudents());
        assertEquals(10L, dto.getTotalSubmissionsReceived());
        assertEquals(100.0, dto.getParticipationRatePercentage());
        assertNull(dto.getNpsMetrics());
        assertTrue(dto.getQuestionDistributions().isEmpty());
    }

    @Test
    void getGeneralAnalyticsHidesMetricsWhenSubmissionsBelowThreshold() {
        survey.setClosedAt(LocalDateTime.now());
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(eq(cohortId), any())).thenReturn(10L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(4L);

        GeneralSurveyAnalyticsDto dto = analyticsService.getGeneralAnalytics(cohortId);

        assertNotNull(dto);
        assertEquals(10L, dto.getTotalEligibleStudents());
        assertEquals(4L, dto.getTotalSubmissionsReceived());
        assertNull(dto.getNpsMetrics());
        assertTrue(dto.getQuestionDistributions().isEmpty());
    }

    @Test
    void getProfessorAnalyticsHidesEvaluationsWhenSurveyNotClosed() {
        survey.setClosedAt(null);
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(10L);

        ProfessorSurveyAnalyticsDto dto = analyticsService.getProfessorAnalytics(cohortId);

        assertNotNull(dto);
        assertTrue(dto.getEvaluations().isEmpty());
    }

    @Test
    void getProfessorAnalyticsHidesEvaluationsWhenSubmissionsBelowThreshold() {
        survey.setClosedAt(LocalDateTime.now());
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(4L);

        ProfessorSurveyAnalyticsDto dto = analyticsService.getProfessorAnalytics(cohortId);

        assertNotNull(dto);
        assertTrue(dto.getEvaluations().isEmpty());
    }

    @Test
    void getGeneralAnalyticsRespectsConfiguredPar18Threshold() {
        survey.setClosedAt(LocalDateTime.now());
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(eq(cohortId), any())).thenReturn(20L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(7L);

        // When PAR-18 is configured as 10 (SYSTEM parameter) in Backoffice cache: 7 submissions is insufficient
        BackofficeParameterResponse param = new BackofficeParameterResponse();
        param.setKey("PAR-18");
        param.setParameterType("SYSTEM");
        param.setValue(10);
        when(parameterCache.getEffective(TestOrganization.ID, "PAR-18")).thenReturn(Optional.of(param));

        GeneralSurveyAnalyticsDto dto = analyticsService.getGeneralAnalytics(cohortId);
        assertNotNull(dto);
        assertNull(dto.getNpsMetrics());
        assertTrue(dto.getQuestionDistributions().isEmpty());
    }

    @Test
    void getGeneralAnalyticsThrowsForbiddenWhenCallerIsStudent() {
        when(membershipResolver.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortStatus.ARCHIVED, CohortMembershipRole.STUDENT, true, false));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getGeneralAnalytics(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(cohortRepository, times(0)).findByIdAndActiveTrue(cohortId);
    }

    @Test
    void getProfessorAnalyticsThrowsForbiddenWhenCallerCannotRead() {
        when(membershipResolver.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortStatus.ARCHIVED,
                        CohortMembershipRole.PROFESSOR_READ_ONLY, false, false));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getProfessorAnalytics(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(surveyRepository, times(0)).findByCourseCohortIdAndActiveTrue(cohortId);
    }

    @Test
    void getQualitativeCommentsThrowsForbiddenWhenCallerIsNotStaff() {
        when(membershipResolver.getMembership(cohortId)).thenReturn(
                new CohortMembership(cohortId, CohortStatus.ARCHIVED, CohortMembershipRole.STUDENT, true, false));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getQualitativeComments(cohortId, null, PageRequest.of(0, 10)));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(surveyRepository, times(0)).findByCourseCohortIdAndActiveTrue(cohortId);
    }

    @Test
    void getGeneralAnalyticsLetsAdminReadWithoutCohortMembership() {
        when(membershipResolver.canReadAnyCohort()).thenReturn(true);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getGeneralAnalytics(cohortId));

        // Past the access check: the lookup answers, not a 403.
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        verify(membershipResolver, never()).getMembership(any(UUID.class));
    }

    @Test
    void getQualitativeCommentsThrowsNotFoundWhenQuestionBelongsToAnotherSurvey() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        UUID foreignQuestionId = UUID.randomUUID();

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getQualitativeComments(cohortId, foreignQuestionId, PageRequest.of(0, 10)));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        verify(answerRepository, times(0)).findTextAnswersByQuestionId(eq(foreignQuestionId), any());
    }

    @Test
    void getQualitativeCommentsThrowsNotFoundWhenQuestionIsNotTextType() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        UUID nonTextQuestionId = npsQuestion.getId();

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getQualitativeComments(cohortId, nonTextQuestionId, PageRequest.of(0, 10)));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        verify(answerRepository, times(0)).findTextAnswersByQuestionId(eq(nonTextQuestionId), any());
    }

    @Test
    void getQualitativeCommentsThrowsNotFoundWhenQuestionBelongsToPerProfessorSection() {
        CohortSurveyQuestion textQuestionProf = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Feedback para el docente")
                .questionType(SurveyQuestionType.TEXT)
                .orderIndex(1)
                .active(true)
                .build();
        CohortSurveySection profSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.PER_PROFESSOR)
                .active(true)
                .questions(List.of(textQuestionProf))
                .build();
        survey.getSections().add(profSection);

        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getQualitativeComments(cohortId, textQuestionProf.getId(), PageRequest.of(0, 10)));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        verify(answerRepository, times(0)).findTextAnswersByQuestionId(eq(textQuestionProf.getId()), any());
    }

    @Test
    void getGeneralAnalyticsIncludesTextQuestionsWithCountWhenVisible() {
        CohortSurveyQuestion textQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Comentarios adicionales")
                .questionType(SurveyQuestionType.TEXT)
                .orderIndex(2)
                .active(true)
                .build();
        CohortSurveySection textSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(textQuestion))
                .build();
        survey.getSections().add(textSection);

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(any(), any())).thenReturn(10L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(6L);
        when(answerRepository.countTextAnswersByQuestionId(textQuestion.getId())).thenReturn(4L);

        GeneralSurveyAnalyticsDto result = analyticsService.getGeneralAnalytics(cohortId);

        assertNotNull(result.getTextQuestions());
        assertEquals(1, result.getTextQuestions().size());
        assertEquals(textQuestion.getId(), result.getTextQuestions().get(0).getQuestionId());
        assertEquals("Comentarios adicionales", result.getTextQuestions().get(0).getQuestionText());
        assertEquals(2, result.getTextQuestions().get(0).getOrderIndex());
        assertEquals(4L, result.getTextQuestions().get(0).getCommentsCount());
    }

    @Test
    void getGeneralAnalyticsHidesTextQuestionsCommentsCountWhenThresholdNotMet() {
        CohortSurveyQuestion textQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Comentarios adicionales")
                .questionType(SurveyQuestionType.TEXT)
                .orderIndex(2)
                .active(true)
                .build();
        CohortSurveySection textSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(textQuestion))
                .build();
        survey.getSections().add(textSection);

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(any(), any())).thenReturn(10L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(2L);

        GeneralSurveyAnalyticsDto result = analyticsService.getGeneralAnalytics(cohortId);

        assertNotNull(result.getTextQuestions());
        assertEquals(1, result.getTextQuestions().size());
        assertNull(result.getTextQuestions().get(0).getCommentsCount());
        verify(answerRepository, never()).countTextAnswersByQuestionId(any());
    }

    @Test
    void getGeneralAnalyticsFiltersOutPerProfessorTextQuestions() {
        CohortSurveyQuestion textQuestionProf = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Feedback para el docente")
                .questionType(SurveyQuestionType.TEXT)
                .orderIndex(3)
                .active(true)
                .build();
        CohortSurveySection profTextSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.PER_PROFESSOR)
                .active(true)
                .questions(List.of(textQuestionProf))
                .build();
        survey.getSections().add(profTextSection);

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(any(), any())).thenReturn(10L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(6L);

        GeneralSurveyAnalyticsDto result = analyticsService.getGeneralAnalytics(cohortId);

        assertNotNull(result.getTextQuestions());
        assertTrue(result.getTextQuestions().isEmpty());
    }

    @Test
    void getQualitativeCommentsFailsClosedWhenThresholdIsMissing() {
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(parameterCache.getEffective(TestOrganization.ID,
                CohortSurveyAnalyticsService.PAR_ANONYMITY_THRESHOLD_KEY)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getQualitativeComments(cohortId, null, PageRequest.of(0, 10)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }

    private CohortSurveyAnswer createNpsAnswer(int score) {
        return CohortSurveyAnswer.builder()
                .id(UUID.randomUUID())
                .question(npsQuestion)
                .numericValue(score)
                .active(true)
                .build();
    }

    private CohortSurveyAnswer createProfAnswer(String option) {
        return CohortSurveyAnswer.builder()
                .id(UUID.randomUUID())
                .question(profQuestion)
                .targetProfessorId(professorId)
                .selectedOption(option)
                .active(true)
                .build();
    }
}
