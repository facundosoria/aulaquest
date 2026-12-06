package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.AnswerSubmissionDto;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationFormResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.PendingSurveyDto;
import ar.edu.utn.frc.tup.p4.dtos.SubmitSurveyRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyParticipant;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySection;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySubmission;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyAnswerRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveySubmissionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for CohortSurveyService.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class CohortSurveyServiceTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CohortSurveyRepository surveyRepository;

    @Mock
    private CourseCohortProfessorRepository professorRepository;

    @Mock
    private CohortSurveyParticipantRepository participantRepository;

    @Mock
    private CohortSurveySubmissionRepository submissionRepository;

    @Mock
    private CohortSurveyAnswerRepository answerRepository;

    private CohortSurveyService surveyService;

    private UUID cohortId;
    private UUID studentId;
    private UUID surveyId;
    private UUID professorId;
    private CourseCohort cohort;
    private CohortSurvey survey;
    private Enrollment enrollment;
    private CohortSurveyQuestion generalQuestion;
    private CohortSurveyQuestion professorQuestion;

    @BeforeEach
    void setUp() {
        surveyService = new CohortSurveyService(
                cohortRepository,
                enrollmentRepository,
                surveyRepository,
                professorRepository,
                participantRepository,
                submissionRepository,
                answerRepository);

        cohortId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        surveyId = UUID.randomUUID();
        professorId = UUID.randomUUID();

        CourseBase courseBase = TestOrganization.courseBase(new Institution("UTN", true), "Programación III");

        cohort = CourseCohort.builder()
                .id(cohortId)
                .courseBase(courseBase)
                .status(CohortStatus.ARCHIVED)
                .active(true)
                .build();

        survey = CohortSurvey.builder()
                .id(surveyId)
                .courseCohort(cohort)
                .title("Evaluación Docente UTN")
                .description("Encuesta obligatoria")
                .archivedAt(LocalDateTime.now())
                .active(true)
                .sections(new ArrayList<>())
                .build();

        generalQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Desarrollo general de la asignatura")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .required(true)
                .active(true)
                .build();

        CohortSurveySection generalSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .title("1. Asignatura")
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(generalQuestion))
                .build();

        professorQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Claridad de los temas")
                .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                .required(true)
                .active(true)
                .build();

        CohortSurveySection professorSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .title("2. Sobre el Docente")
                .sectionType(SurveySectionType.PER_PROFESSOR)
                .active(true)
                .questions(List.of(professorQuestion))
                .build();

        survey.getSections().add(generalSection);
        survey.getSections().add(professorSection);

        enrollment = Enrollment.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .studentId(studentId)
                .status(EnrollmentStatus.VALIDATED)
                .active(true)
                .build();
    }

    @Test
    void getPendingSurveysForStudentReturnsPendingList() {
        when(surveyRepository.findPendingSurveysForStudent(studentId)).thenReturn(List.of(survey));

        List<PendingSurveyDto> result = surveyService.getPendingSurveysForStudent(studentId);

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(surveyId, result.get(0).getSurveyId());
        assertEquals("Programación III", result.get(0).getSubjectName());
    }

    @Test
    void getEvaluationFormForCohortSuccess() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .institutionalEmail("usuario131@example.com")
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        EvaluationFormResponseDto form = surveyService.getEvaluationFormForCohort(cohortId, studentId);

        assertNotNull(form);
        assertEquals(surveyId, form.getSurveyId());
        assertEquals(1, form.getProfessors().size());
        assertEquals(professorId, form.getProfessors().get(0).getProfessorId());
        assertEquals(2, form.getSections().size());
    }

    @Test
    void getEvaluationFormThrowsConflictIfAlreadyCompleted() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(true);

        assertThrows(ResponseStatusException.class, () ->
                surveyService.getEvaluationFormForCohort(cohortId, studentId));
    }

    @Test
    void submitSurveyResponsesSuccessAnonymous() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        List<AnswerSubmissionDto> answers = List.of(
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE"),
                new AnswerSubmissionDto().questionId(professorQuestion.getId()).targetProfessorId(professorId).selectedOption("MUY_BUENO")
        );

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        CohortSurveySubmission mockSubmission = CohortSurveySubmission.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .submittedAt(LocalDateTime.now())
                .build();
        when(submissionRepository.save(any(CohortSurveySubmission.class))).thenReturn(mockSubmission);

        surveyService.submitSurveyResponses(cohortId, studentId, request);

        // Verify participant tracker is saved with studentId
        ArgumentCaptor<CohortSurveyParticipant> participantCaptor =
                ArgumentCaptor.forClass(CohortSurveyParticipant.class);
        verify(participantRepository).save(participantCaptor.capture());
        assertEquals(studentId, participantCaptor.getValue().getStudentId());

        // Verify submission envelope is saved WITHOUT studentId (anonymous)
        // and submission timestamp is truncated to the start of the day
        ArgumentCaptor<CohortSurveySubmission> submissionCaptor =
                ArgumentCaptor.forClass(CohortSurveySubmission.class);
        verify(submissionRepository).save(submissionCaptor.capture());
        CohortSurveySubmission capturedSubmission = submissionCaptor.getValue();
        assertNull(capturedSubmission.getCreatedUser());
        assertEquals(participantCaptor.getValue().getCompletedAt().truncatedTo(ChronoUnit.DAYS),
                capturedSubmission.getSubmittedAt());

        // Verify answers saved with matching decorrelated timestamp
        ArgumentCaptor<CohortSurveyAnswer> answerCaptor =
                ArgumentCaptor.forClass(CohortSurveyAnswer.class);
        verify(answerRepository, org.mockito.Mockito.times(2)).save(answerCaptor.capture());
        List<CohortSurveyAnswer> savedAnswers = answerCaptor.getAllValues();
        assertEquals(2, savedAnswers.size());
        assertNull(savedAnswers.get(0).getCreatedUser());
        assertEquals(capturedSubmission.getSubmittedAt(), savedAnswers.get(0).getCreatedDatetime());
    }

    @Test
    void submitSurveyResponsesDoesNotPersistTextValueForNonTextQuestions() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        List<AnswerSubmissionDto> answers = List.of(
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE").textValue("Unexpected text"),
                new AnswerSubmissionDto().questionId(professorQuestion.getId()).targetProfessorId(professorId).selectedOption("MUY_BUENO")
        );

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        CohortSurveySubmission mockSubmission = CohortSurveySubmission.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .submittedAt(LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.DAYS))
                .build();
        when(submissionRepository.save(any(CohortSurveySubmission.class))).thenReturn(mockSubmission);

        surveyService.submitSurveyResponses(cohortId, studentId, request);

        ArgumentCaptor<CohortSurveyAnswer> answerCaptor = ArgumentCaptor.forClass(CohortSurveyAnswer.class);
        verify(answerRepository, times(2)).save(answerCaptor.capture());
        CohortSurveyAnswer generalAnswer = answerCaptor.getAllValues().stream()
                .filter(a -> a.getQuestion().getId().equals(generalQuestion.getId()))
                .findFirst()
                .orElseThrow();
        assertNull(generalAnswer.getTextValue());
    }

    @Test
    void submitSurveyResponsesThrowsBadRequestWhenMissingRequiredAnswer() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        // Only answer general, miss professor question
        List<AnswerSubmissionDto> answers = List.of(
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE")
        );

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        assertThrows(ResponseStatusException.class, () ->
                surveyService.submitSurveyResponses(cohortId, studentId, request));
    }

    @Test
    void getEvaluationFormThrowsNotFoundWhenCohortMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.getEvaluationFormForCohort(cohortId, studentId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void getEvaluationFormThrowsBadRequestWhenCohortNotArchived() {
        cohort.setStatus(CohortStatus.ACTIVE);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.getEvaluationFormForCohort(cohortId, studentId));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void getEvaluationFormThrowsForbiddenWhenStudentNotEnrolled() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.getEvaluationFormForCohort(cohortId, studentId));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void getEvaluationFormThrowsForbiddenWhenEnrollmentNotValidated() {
        enrollment.setStatus(EnrollmentStatus.PENDING);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.getEvaluationFormForCohort(cohortId, studentId));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void getEvaluationFormThrowsNotFoundWhenSurveyMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.getEvaluationFormForCohort(cohortId, studentId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsNotFoundWhenCohortMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsBadRequestWhenCohortNotArchived() {
        cohort.setStatus(CohortStatus.ACTIVE);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsForbiddenWhenStudentNotEnrolled() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.empty());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsForbiddenWhenEnrollmentNotValidated() {
        enrollment.setStatus(EnrollmentStatus.PENDING);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsConflictWhenAlreadyCompleted() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(true);

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsNotFoundWhenSurveyMissingForCohort() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsBadRequestWhenAnswersListIsNull() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(null);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("Answers list cannot be null", ex.getReason());
    }

    @Test
    void submitSurveyResponsesThrowsBadRequestWhenProfessorNotAssignedToCohort() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        UUID unassignedProfId = UUID.randomUUID();
        List<AnswerSubmissionDto> answers = List.of(
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE"),
                new AnswerSubmissionDto().questionId(professorQuestion.getId())
                        .targetProfessorId(unassignedProfId)
                        .selectedOption("BUENO")
        );
        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("Target professor is not assigned to this cohort", ex.getReason());
    }

    @Test
    void submitSurveyResponsesThrowsBadRequestWhenGeneralQuestionMissing() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        // Submit professor answer but blank general answer
        List<AnswerSubmissionDto> answers = List.of(
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("   "),
                new AnswerSubmissionDto().questionId(professorQuestion.getId())
                        .targetProfessorId(professorId)
                        .selectedOption("BUENO")
        );
        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Missing answer for required question"));
    }

    @Test
    void submitSurveyResponsesHandlesTextAndNpsQuestionsAndInactiveSections() {
        CohortSurveyQuestion textQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Comentarios adicionales")
                .questionType(SurveyQuestionType.TEXT)
                .required(true)
                .active(true)
                .build();

        CohortSurveyQuestion npsQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Recomendarías este curso")
                .questionType(SurveyQuestionType.SCALE_NPS_1_10)
                .required(true)
                .active(true)
                .build();

        CohortSurveyQuestion inactiveQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Pregunta inactiva")
                .questionType(SurveyQuestionType.TEXT)
                .required(false)
                .active(false)
                .build();

        CohortSurveySection additionalSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .title("3. Adicionales")
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(textQuestion, npsQuestion, inactiveQuestion))
                .build();

        CohortSurveySection inactiveSection = CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .title("4. Inactiva")
                .sectionType(SurveySectionType.GENERAL)
                .active(false)
                .questions(List.of())
                .build();

        survey.getSections().add(additionalSection);
        survey.getSections().add(inactiveSection);

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        CohortSurveySubmission sub = CohortSurveySubmission.builder().id(UUID.randomUUID()).build();
        when(submissionRepository.save(any())).thenReturn(sub);

        UUID unknownQuestionId = UUID.randomUUID();
        List<AnswerSubmissionDto> answers = List.of(
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE"),
                new AnswerSubmissionDto().questionId(professorQuestion.getId())
                        .targetProfessorId(professorId)
                        .selectedOption("BUENO"),
                new AnswerSubmissionDto().questionId(textQuestion.getId()).textValue("Muy buen contenido"),
                new AnswerSubmissionDto().questionId(npsQuestion.getId()).selectedOption("10"),
                new AnswerSubmissionDto().questionId(unknownQuestionId).textValue("Ignorado")
        );

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);
        surveyService.submitSurveyResponses(cohortId, studentId, request);

        verify(participantRepository).save(any());
        verify(submissionRepository).save(any());
    }

    // Additional tests from our branch
    @Test
    void submitSurveyResponsesThrowsConflictWhenConcurrentParticipantInsertIsRejected() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of());

        // Simulates the partial unique index rejecting a duplicate participation
        // row after a concurrent submission won the race.
        when(participantRepository.save(any(CohortSurveyParticipant.class)))
                .thenThrow(new DataIntegrityViolationException("uq_cohort_survey_participant_active"));

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of(
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE")));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(submissionRepository, never()).save(any(CohortSurveySubmission.class));
    }

    @Test
    void submitSurveyResponsesThrowsBadRequestWhenNpsOptionOutOfRange() {
        CohortSurveyQuestion npsQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Recomendación")
                .questionType(SurveyQuestionType.SCALE_NPS_1_10)
                .required(false)
                .active(true)
                .build();
        survey.getSections().add(CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(npsQuestion))
                .build());

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of(
                new AnswerSubmissionDto().questionId(npsQuestion.getId()).selectedOption("11")));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(participantRepository, never()).save(any(CohortSurveyParticipant.class));
    }

    @Test
    void submitSurveyResponsesThrowsBadRequestWhenNpsNumericValueOutOfRange() {
        CohortSurveyQuestion npsQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Recomendación")
                .questionType(SurveyQuestionType.SCALE_NPS_1_10)
                .required(false)
                .active(true)
                .build();
        survey.getSections().add(CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(npsQuestion))
                .build());

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of(
                new AnswerSubmissionDto().questionId(npsQuestion.getId()).numericValue(0)));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesAcceptsNpsOptionInsideRange() {
        CohortSurveyQuestion npsQuestion = CohortSurveyQuestion.builder()
                .id(UUID.randomUUID())
                .questionText("Recomendación")
                .questionType(SurveyQuestionType.SCALE_NPS_1_10)
                .required(false)
                .active(true)
                .build();
        survey.getSections().add(CohortSurveySection.builder()
                .id(UUID.randomUUID())
                .cohortSurvey(survey)
                .sectionType(SurveySectionType.GENERAL)
                .active(true)
                .questions(List.of(npsQuestion))
                .build());

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of());
        when(submissionRepository.save(any(CohortSurveySubmission.class)))
                .thenReturn(CohortSurveySubmission.builder().id(UUID.randomUUID()).cohortSurvey(survey).build());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of(
                new AnswerSubmissionDto().questionId(npsQuestion.getId()).selectedOption("10"),
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE")));

        surveyService.submitSurveyResponses(cohortId, studentId, request);

        ArgumentCaptor<CohortSurveyAnswer> answerCaptor = ArgumentCaptor.forClass(CohortSurveyAnswer.class);
        verify(answerRepository, times(2)).save(answerCaptor.capture());
        CohortSurveyAnswer npsAnswer = answerCaptor.getAllValues().stream()
                .filter(a -> npsQuestion.getId().equals(a.getQuestion().getId()))
                .findFirst()
                .orElseThrow();
        assertEquals(10, npsAnswer.getNumericValue());
    }

    @Test
    void submitSurveyResponsesStoresDuplicateAnswersOnlyOnce() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);

        CourseCohortProfessor prof = CourseCohortProfessor.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of(prof));

        AnswerSubmissionDto generalAnswer =
                new AnswerSubmissionDto().questionId(generalQuestion.getId()).selectedOption("EXCELENTE");
        AnswerSubmissionDto professorAnswer = new AnswerSubmissionDto()
                .questionId(professorQuestion.getId()).targetProfessorId(professorId).selectedOption("MUY_BUENO");

        // The same (question, target professor) pair repeated in the payload must
        // not produce a second active answer row.
        List<AnswerSubmissionDto> answers = List.of(generalAnswer, professorAnswer, generalAnswer, professorAnswer);

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);
        when(submissionRepository.save(any(CohortSurveySubmission.class)))
                .thenReturn(CohortSurveySubmission.builder().id(UUID.randomUUID()).cohortSurvey(survey).build());

        surveyService.submitSurveyResponses(cohortId, studentId, request);

        verify(answerRepository, times(2)).save(any(CohortSurveyAnswer.class));
    }

    @Test
    void resolveAvailableOptionsCoversAllTypes() {
        assertEquals(CohortSurveyService.OPTIONS_UTN_STANDARD,
                surveyService.resolveAvailableOptions(SurveyQuestionType.SCALE_UTN_STANDARD));
        assertEquals(CohortSurveyService.OPTIONS_IMPORTANCE,
                surveyService.resolveAvailableOptions(SurveyQuestionType.SCALE_IMPORTANCE));
        assertEquals(CohortSurveyService.OPTIONS_FREQUENCY,
                surveyService.resolveAvailableOptions(SurveyQuestionType.SCALE_FREQUENCY));
        assertEquals(CohortSurveyService.OPTIONS_NPS,
                surveyService.resolveAvailableOptions(SurveyQuestionType.SCALE_NPS_1_10));
        assertEquals(List.of(), surveyService.resolveAvailableOptions(SurveyQuestionType.TEXT));
        assertEquals(List.of(), surveyService.resolveAvailableOptions(null));
    }

    @Test
    void getPendingSurveysAndEvaluationFormHandleNullCourseBaseAndArchivedAt() {
        cohort.setCourseBase(null);
        survey.setArchivedAt(null);

        when(surveyRepository.findPendingSurveysForStudent(studentId)).thenReturn(List.of(survey));
        List<PendingSurveyDto> pending = surveyService.getPendingSurveysForStudent(studentId);
        assertEquals(1, pending.size());
        assertEquals("Asignatura", pending.get(0).getSubjectName());
        assertNull(pending.get(0).getArchivedAt());

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));
        when(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId))
                .thenReturn(false);
        when(professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(List.of());

        EvaluationFormResponseDto form = surveyService.getEvaluationFormForCohort(cohortId, studentId);
        assertEquals("Asignatura", form.getSubjectName());
    }

    @Test
    void closeSurveyForCohortSuccessfullyClosesSurvey() {
        UUID userId = UUID.randomUUID();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        surveyService.closeSurveyForCohort(cohortId, userId);

        assertTrue(survey.isClosed());
        assertNotNull(survey.getClosedAt());
        assertEquals(userId, survey.getLastUpdatedUser());
        verify(surveyRepository).save(survey);
    }

    @Test
    void closeSurveyForCohortThrowsNotFoundWhenCohortNotFound() {
        UUID userId = UUID.randomUUID();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.closeSurveyForCohort(cohortId, userId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void closeSurveyForCohortThrowsBadRequestWhenCohortNotArchived() {
        UUID userId = UUID.randomUUID();
        cohort.setStatus(CohortStatus.ACTIVE);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.closeSurveyForCohort(cohortId, userId));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void closeSurveyForCohortThrowsNotFoundWhenSurveyNotFound() {
        UUID userId = UUID.randomUUID();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.closeSurveyForCohort(cohortId, userId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void closeSurveyForCohortThrowsConflictWhenAlreadyClosed() {
        UUID userId = UUID.randomUUID();
        survey.setClosedAt(LocalDateTime.now());
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.closeSurveyForCohort(cohortId, userId));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void getEvaluationFormForCohortThrowsConflictWhenSurveyClosed() {
        survey.setClosedAt(LocalDateTime.now());
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.getEvaluationFormForCohort(cohortId, studentId));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void submitSurveyResponsesThrowsConflictWhenSurveyClosed() {
        survey.setClosedAt(LocalDateTime.now());
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId))
                .thenReturn(Optional.of(enrollment));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.submitSurveyResponses(cohortId, studentId, request));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void closeSurveyForCohortInvokesDispatcherWhenConfigured() {
        SurveySummaryClosedDispatcher mockDispatcher = org.mockito.Mockito.mock(SurveySummaryClosedDispatcher.class);
        surveyService.setSurveySummaryClosedDispatcher(mockDispatcher);

        UUID userId = UUID.randomUUID();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        surveyService.closeSurveyForCohort(cohortId, userId);

        verify(mockDispatcher).dispatch(cohort, survey);
    }

    @Test
    void closeSurveyForCohortPublishesApplicationEventWhenPublisherConfigured() {
        SurveySummaryClosedDispatcher mockDispatcher = org.mockito.Mockito.mock(SurveySummaryClosedDispatcher.class);
        org.springframework.context.ApplicationEventPublisher mockEvents =
                org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class);
        surveyService.setSurveySummaryClosedDispatcher(mockDispatcher);
        surveyService.setApplicationEventPublisher(mockEvents);

        ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.SurveySummaryClosed mockPayload =
                new ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.SurveySummaryClosed(cohortId, 10L, 5L, null, null);
        when(mockDispatcher.buildPayload(cohort, survey)).thenReturn(mockPayload);

        UUID userId = UUID.randomUUID();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        surveyService.closeSurveyForCohort(cohortId, userId);

        verify(mockEvents).publishEvent(mockPayload);
        verify(mockDispatcher, never()).dispatch(cohort, survey);
    }

    @Test
    void resendSurveySummarySuccessfullyDispatchesWhenSurveyClosed() {
        survey.setClosedAt(LocalDateTime.now());
        SurveySummaryClosedDispatcher mockDispatcher = org.mockito.Mockito.mock(SurveySummaryClosedDispatcher.class);
        surveyService.setSurveySummaryClosedDispatcher(mockDispatcher);

        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        surveyService.resendSurveySummary(cohortId);

        verify(mockDispatcher).dispatch(cohort, survey);
    }

    @Test
    void resendSurveySummaryThrowsBadRequestWhenSurveyNotClosed() {
        survey.setClosedAt(null);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.of(survey));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.resendSurveySummary(cohortId));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void resendSurveySummaryThrowsBadRequestWhenCohortNotArchived() {
        cohort.setStatus(CohortStatus.ACTIVE);
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> surveyService.resendSurveySummary(cohortId));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void resendSurveySummaryThrowsNotFoundWhenCohortNotFound() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class,
                () -> surveyService.resendSurveySummary(cohortId));
    }

    @Test
    void resendSurveySummaryThrowsNotFoundWhenSurveyNotFound() {
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class,
                () -> surveyService.resendSurveySummary(cohortId));
    }
}