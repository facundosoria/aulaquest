package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySection;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.SurveySummaryClosed;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyAnswerRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveySubmissionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for {@link SurveySummaryClosedDispatcher} validating event building,
 * CSAT/NPS distributions and Kafka publication.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
class SurveySummaryClosedDispatcherTest {

    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CohortSurveySubmissionRepository submissionRepository;

    @Mock
    private CohortSurveyAnswerRepository answerRepository;

    private SurveySummaryClosedDispatcher dispatcher;

    private UUID cohortId;
    private UUID surveyId;
    private UUID institutionId;
    private CourseCohort cohort;
    private CohortSurvey survey;

    @BeforeEach
    void setUp() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setRetryBackoffMs(0);
        dispatcher = new SurveySummaryClosedDispatcher(
                kafkaEventPublisher,
                enrollmentRepository,
                submissionRepository,
                answerRepository);

        institutionId = UUID.randomUUID();
        Institution institution = new Institution("UTN-FRC", true);
        ReflectionTestUtils.setField(institution, "id", institutionId);

        CourseBase courseBase = TestOrganization.courseBase(institution, "Desarrollo de Software");
        ReflectionTestUtils.setField(courseBase, "id", UUID.randomUUID());

        cohortId = UUID.randomUUID();
        cohort = new CourseCohort(courseBase, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 7, 1));
        cohort.setId(cohortId);

        surveyId = UUID.randomUUID();
        survey = CohortSurvey.builder()
                .id(surveyId)
                .courseCohort(cohort)
                .title("Encuesta de Fin de Curso")
                .active(true)
                .sections(new ArrayList<>())
                .build();
    }

    @Test
    void publishesSurveySummaryClosedWithCsatAndNps() {
        CohortSurveyQuestion utnQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Calidad general del curso")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .active(true)
                .build();

        CohortSurveyQuestion npsQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("¿Recomendarías el curso?")
                .questionType(SurveyQuestionType.SCALE_NPS_1_10)
                .active(true)
                .build();

        CohortSurveySection generalSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(utnQuestion, npsQuestion))
                .build();
        survey.getSections().add(generalSection);

        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                eq(cohortId), eq(List.of(EnrollmentStatus.VALIDATED)))).thenReturn(20L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(15L);

        List<CohortSurveyAnswer> utnAnswers = List.of(
                CohortSurveyAnswer.builder().selectedOption("EXCELENTE").build(),
                CohortSurveyAnswer.builder().selectedOption("MUY_BUENO").build(),
                CohortSurveyAnswer.builder().selectedOption("MUY_BUENO").build(),
                CohortSurveyAnswer.builder().selectedOption("BUENO").build(),
                CohortSurveyAnswer.builder().selectedOption("REGULAR").build(),
                CohortSurveyAnswer.builder().selectedOption("MALO").build(),
                CohortSurveyAnswer.builder().selectedOption("NO_CONTESTA").build()
        );
        when(answerRepository.findAllByQuestionIdAndActiveTrue(utnQuestion.getId())).thenReturn(utnAnswers);

        List<CohortSurveyAnswer> npsAnswers = List.of(
                CohortSurveyAnswer.builder().numericValue(10).build(),
                CohortSurveyAnswer.builder().numericValue(10).build(),
                CohortSurveyAnswer.builder().selectedOption("9").build(),
                CohortSurveyAnswer.builder().numericValue(7).build()
        );
        when(answerRepository.findAllByQuestionIdAndActiveTrue(npsQuestion.getId())).thenReturn(npsAnswers);

        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch(cohort, survey);

        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(cohortId.toString()), eventCaptor.capture());

        EventEnvelope<?> envelope = eventCaptor.getValue();
        assertEquals(CourseEventTypes.SURVEY_SUMMARY_CLOSED, envelope.eventType());
        assertEquals(CourseEventTypes.SURVEY_SUMMARY_CLOSED_VERSION, envelope.eventVersion());
        assertEquals("tema-02-cursos", envelope.producer());
        assertNull(envelope.organizationId());
        assertNotNull(envelope.eventId());

        SurveySummaryClosed payload = (SurveySummaryClosed) envelope.payload();
        assertEquals(cohortId, payload.courseId());
        assertEquals(20L, payload.eligibleStudents());
        assertEquals(15L, payload.submissions());

        assertNotNull(payload.csat());
        assertEquals(1L, payload.csat().distribution().get("5")); // EXCELENTE
        assertEquals(2L, payload.csat().distribution().get("4")); // MUY_BUENO
        assertEquals(1L, payload.csat().distribution().get("3")); // BUENO
        assertEquals(1L, payload.csat().distribution().get("2")); // REGULAR
        assertEquals(1L, payload.csat().distribution().get("1")); // MALO
        assertEquals(1L, payload.csat().abstentions());

        assertNotNull(payload.nps());
        assertEquals(2L, payload.nps().distribution().get("10"));
        assertEquals(1L, payload.nps().distribution().get("9"));
        assertEquals(1L, payload.nps().distribution().get("7"));
        assertEquals(0L, payload.nps().distribution().get("1"));
    }

    @Test
    void omitsCsatWhenNoUtnStandardQuestionsInGeneralSection() {
        CohortSurveyQuestion npsQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("NPS")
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
        survey.getSections().add(generalSection);

        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                eq(cohortId), eq(List.of(EnrollmentStatus.VALIDATED)))).thenReturn(5L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(3L);
        when(answerRepository.findAllByQuestionIdAndActiveTrue(npsQuestion.getId())).thenReturn(List.of());

        SurveySummaryClosed payload = dispatcher.buildPayload(cohort, survey);
        assertNull(payload.csat());
        assertNotNull(payload.nps());
    }

    @Test
    void omitsNpsWhenNoNpsQuestionsInGeneralSection() {
        CohortSurveyQuestion utnQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Calidad")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .active(true)
                .build();

        CohortSurveySection generalSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(utnQuestion))
                .build();
        survey.getSections().add(generalSection);

        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                eq(cohortId), eq(List.of(EnrollmentStatus.VALIDATED)))).thenReturn(5L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(3L);
        when(answerRepository.findAllByQuestionIdAndActiveTrue(utnQuestion.getId())).thenReturn(List.of());

        SurveySummaryClosed payload = dispatcher.buildPayload(cohort, survey);
        assertNotNull(payload.csat());
        assertNull(payload.nps());
    }

    @Test
    void ignoresPerProfessorSectionsWhenBuildingCsatAndNps() {
        CohortSurveyQuestion profQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Docente")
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
        survey.getSections().add(profSection);

        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                eq(cohortId), eq(List.of(EnrollmentStatus.VALIDATED)))).thenReturn(5L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(3L);

        SurveySummaryClosed payload = dispatcher.buildPayload(cohort, survey);
        assertNull(payload.csat());
        assertNull(payload.nps());
    }

    @Test
    void brokerFailureDoesNotThrow() {
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                eq(cohortId), eq(List.of(EnrollmentStatus.VALIDATED)))).thenReturn(1L);
        when(submissionRepository.countByCohortSurveyIdAndActiveTrue(surveyId)).thenReturn(1L);
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        assertDoesNotThrow(() -> dispatcher.dispatch(cohort, survey));
    }
}
