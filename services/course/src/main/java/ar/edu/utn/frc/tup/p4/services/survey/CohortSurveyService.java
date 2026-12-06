package ar.edu.utn.frc.tup.p4.services.survey;

import ar.edu.utn.frc.tup.p4.dtos.AnswerSubmissionDto;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationFormResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.FormQuestionDto;
import ar.edu.utn.frc.tup.p4.dtos.FormSectionDto;
import ar.edu.utn.frc.tup.p4.dtos.PendingSurveyDto;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.SubmitSurveyRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveySectionTypeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyParticipant;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySection;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySubmission;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.SurveySummaryClosed;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyAnswerRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveySubmissionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service managing survey status queries, form retrieval and anonymous submissions.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.GodClass",
        "PMD.ExcessiveImports", "PMD.AvoidDuplicateLiterals"})
public class CohortSurveyService {

    /** Standard options for UTN scale. */
    public static final List<String> OPTIONS_UTN_STANDARD =
            List.of("EXCELENTE", "MUY_BUENO", "BUENO", "REGULAR", "MALO", "NO_CONTESTA");

    /** Standard options for importance scale. */
    public static final List<String> OPTIONS_IMPORTANCE =
            List.of("MUY_IMPORTANTE", "IMPORTANTE", "POCO_IMPORTANTE", "SIN_IMPORTANCIA", "NO_CONTESTA");

    /** Standard options for frequency scale. */
    public static final List<String> OPTIONS_FREQUENCY =
            List.of("SIEMPRE", "MUCHAS_VECES", "A_VECES", "CASI_NUNCA", "NUNCA", "NO_CONTESTA");

    /** Standard options for NPS scale (1 to 10). */
    public static final List<String> OPTIONS_NPS =
            List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");

    /** Minimum allowable NPS scale numeric rating. */
    private static final int NPS_MIN_RATING = 1;

    /** Maximum allowable NPS scale numeric rating. */
    private static final int NPS_MAX_RATING = 10;

    /** Message of the conflict returned when the student already completed the survey. */
    private static final String ALREADY_COMPLETED_MESSAGE = "Survey has already been completed by student";

    /** Message of the bad request returned when an NPS answer falls outside the 1-10 scale. */
    private static final String NPS_RANGE_MESSAGE = "NPS answers must be a whole number from 1 to 10";

    /** Message of the conflict returned when the survey has already been closed. */
    private static final String SURVEY_ALREADY_CLOSED_MESSAGE = "Survey has already been closed";

    /** Persistence access for Course Cohorts. */
    private final CourseCohortRepository cohortRepository;

    /** Persistence access for Enrollments. */
    private final EnrollmentRepository enrollmentRepository;

    /** Persistence access for Cohort Surveys. */
    private final CohortSurveyRepository surveyRepository;

    /** Persistence access for Teaching Staff Assignments. */
    private final CourseCohortProfessorRepository professorRepository;

    /** Persistence access for Student Participation tracking. */
    private final CohortSurveyParticipantRepository participantRepository;

    /** Persistence access for Anonymous Submissions. */
    private final CohortSurveySubmissionRepository submissionRepository;

    /** Persistence access for Anonymous Answers. */
    private final CohortSurveyAnswerRepository answerRepository;

    /** Optional survey summary closed dispatcher. */
    private SurveySummaryClosedDispatcher summaryClosedDispatcher;

    /** Optional Spring event publisher for post-commit event dispatching. */
    private ApplicationEventPublisher applicationEvents;

    /**
     * Creates the survey service with required dependencies.
     *
     * @param cohorts cohort persistence
     * @param enrollments enrollment persistence
     * @param surveys survey persistence
     * @param professors professor persistence
     * @param participants participation persistence
     * @param submissions submission persistence
     * @param answers answer persistence
     */
    public CohortSurveyService(CourseCohortRepository cohorts,
                               EnrollmentRepository enrollments,
                               CohortSurveyRepository surveys,
                               CourseCohortProfessorRepository professors,
                               CohortSurveyParticipantRepository participants,
                               CohortSurveySubmissionRepository submissions,
                               CohortSurveyAnswerRepository answers) {
        this.cohortRepository = cohorts;
        this.enrollmentRepository = enrollments;
        this.surveyRepository = surveys;
        this.professorRepository = professors;
        this.participantRepository = participants;
        this.submissionRepository = submissions;
        this.answerRepository = answers;
    }

    /**
     * Retrieves all pending surveys for an authenticated student in archived cohorts.
     *
     * @param studentId student identifier
     * @return list of pending surveys that require completion
     */
    @Transactional(readOnly = true)
    public List<PendingSurveyDto> getPendingSurveysForStudent(UUID studentId) {
        List<CohortSurvey> pendingSurveys = surveyRepository.findPendingSurveysForStudent(studentId);
        List<PendingSurveyDto> result = new ArrayList<>();
        for (CohortSurvey survey : pendingSurveys) {
            CourseCohort cohort = survey.getCourseCohort();
            String subjectName = cohort.getCourseBase() != null ? cohort.getCourseBase().getName() : "Asignatura";
            result.add(new PendingSurveyDto()
                    .surveyId(survey.getId())
                    .cohortId(cohort.getId())
                    .subjectName(subjectName)
                    .title(survey.getTitle())
                    .description(survey.getDescription())
                    .archivedAt(survey.getArchivedAt() != null ? survey.getArchivedAt().atOffset(ZoneOffset.UTC) : null));
        }
        return result;
    }

    /**
     * Retrieves the complete evaluation form for a specific cohort.
     *
     * @param cohortId cohort identifier
     * @param studentId authenticated student identifier
     * @return form ready for frontend rendering
     */
    @Transactional(readOnly = true)
    public EvaluationFormResponseDto getEvaluationFormForCohort(UUID cohortId, UUID studentId) {
        CourseCohort cohort = cohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));

        if (cohort.getStatus() != CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Survey is only available for ARCHIVED cohorts");
        }

        validateStudentEnrollment(cohortId, studentId);

        CohortSurvey survey = surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found for cohort"));

        if (survey.isClosed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, SURVEY_ALREADY_CLOSED_MESSAGE);
        }

        validateParticipantNotCompleted(survey.getId(), studentId);

        List<ProfessorSummaryDto> professorDtos = mapCohortProfessors(cohortId);
        List<FormSectionDto> sectionDtos = buildSectionDtos(survey);
        String subjectName = cohort.getCourseBase() != null ? cohort.getCourseBase().getName() : "Asignatura";

        return new EvaluationFormResponseDto()
                .surveyId(survey.getId())
                .cohortId(cohortId)
                .subjectName(subjectName)
                .title(survey.getTitle())
                .description(survey.getDescription())
                .professors(professorDtos)
                .sections(sectionDtos);
    }

    private void validateStudentEnrollment(UUID cohortId, UUID studentId) {
        Enrollment enrollment = enrollmentRepository.findByCourseCohortIdAndStudentIdAndActiveTrue(cohortId, studentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Student is not enrolled"));

        if (enrollment.getStatus() != EnrollmentStatus.VALIDATED) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Enrollment is not validated");
        }
    }

    private void validateParticipantNotCompleted(UUID surveyId, UUID studentId) {
        if (participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(surveyId, studentId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ALREADY_COMPLETED_MESSAGE);
        }
    }

    private List<ProfessorSummaryDto> mapCohortProfessors(UUID cohortId) {
        List<CourseCohortProfessor> professors = professorRepository.findByCourseCohortIdAndActiveTrue(cohortId);
        return professors.stream()
                .map(p -> new ProfessorSummaryDto()
                        .professorId(p.getProfessorId())
                        .role(p.getRole() != null ? p.getRole().name() : "")
                        .institutionalEmail(p.getInstitutionalEmail()))
                .collect(Collectors.toList());
    }

    private List<FormSectionDto> buildSectionDtos(CohortSurvey survey) {
        List<FormSectionDto> sectionDtos = new ArrayList<>();
        for (CohortSurveySection section : survey.getSections()) {
            if (!section.isActive()) {
                continue;
            }
            List<FormQuestionDto> questionDtos = buildQuestionDtos(section);
            SurveySectionTypeDto secType = section.getSectionType() != null
                    ? SurveySectionTypeDto.fromValue(section.getSectionType().name())
                    : null;
            sectionDtos.add(new FormSectionDto()
                    .sectionId(section.getId())
                    .title(section.getTitle())
                    .description(section.getDescription())
                    .sectionType(secType)
                    .orderIndex(section.getOrderIndex())
                    .questions(questionDtos));
        }
        return sectionDtos;
    }

    private List<FormQuestionDto> buildQuestionDtos(CohortSurveySection section) {
        List<FormQuestionDto> questionDtos = new ArrayList<>();
        for (CohortSurveyQuestion question : section.getQuestions()) {
            if (!question.isActive()) {
                continue;
            }
            SurveyQuestionTypeDto qType = question.getQuestionType() != null
                    ? SurveyQuestionTypeDto.fromValue(question.getQuestionType().name())
                    : null;
            questionDtos.add(new FormQuestionDto()
                    .questionId(question.getId())
                    .questionText(question.getQuestionText())
                    .questionType(qType)
                    .required(question.isRequired())
                    .orderIndex(question.getOrderIndex())
                    .availableOptions(resolveAvailableOptions(question.getQuestionType())));
        }
        return questionDtos;
    }

    /**
     * Submits survey responses anonymously into the submission envelope and records participation.
     *
     * @param cohortId cohort identifier
     * @param studentId authenticated student identifier
     * @param request submitted answers
     */
    @Transactional
    public void submitSurveyResponses(UUID cohortId, UUID studentId, SubmitSurveyRequestDto request) {
        CourseCohort cohort = cohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));

        if (cohort.getStatus() != CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cohort must be ARCHIVED to submit survey");
        }

        validateStudentEnrollment(cohortId, studentId);

        CohortSurvey survey = surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found for cohort"));

        if (survey.isClosed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, SURVEY_ALREADY_CLOSED_MESSAGE);
        }

        validateParticipantNotCompleted(survey.getId(), studentId);

        List<CourseCohortProfessor> assignedProfessors = professorRepository.findByCourseCohortIdAndActiveTrue(cohortId);
        Set<UUID> professorIds = assignedProfessors.stream()
                .map(CourseCohortProfessor::getProfessorId)
                .collect(Collectors.toSet());

        validateNpsAnswers(survey, request.getAnswers());
        validateRequiredAnswers(survey, request.getAnswers(), professorIds);

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        CohortSurveyParticipant participant = CohortSurveyParticipant.builder()
                .cohortSurvey(survey)
                .studentId(studentId)
                .completedAt(now)
                .createdDatetime(now)
                .createdUser(studentId)
                .lastUpdatedDatetime(now)
                .lastUpdatedUser(studentId)
                .active(true)
                .build();
        saveParticipantTracking(participant);

        // Decouple submission time from participant tracking by truncating to the start of the day.
        // A coarse-grained timestamp prevents correlating the participant's completedAt with
        // this anonymous submission without falsifying audit history with random past dates.
        LocalDateTime submissionTime = now.truncatedTo(ChronoUnit.DAYS);

        CohortSurveySubmission submission = CohortSurveySubmission.builder()
                .cohortSurvey(survey)
                .submittedAt(submissionTime)
                .createdDatetime(submissionTime)
                .createdUser(null)
                .lastUpdatedDatetime(submissionTime)
                .lastUpdatedUser(null)
                .active(true)
                .build();
        submission = submissionRepository.save(submission);

        Map<UUID, CohortSurveyQuestion> questionMap = survey.getSections().stream()
                .flatMap(s -> s.getQuestions().stream())
                .collect(Collectors.toMap(CohortSurveyQuestion::getId, q -> q));

        persistAnswers(submission, request.getAnswers(), questionMap, submissionTime);
    }

    /**
     * Persists anonymous answers belonging to the submission envelope, ignoring duplicates.
     *
     * @param submission parent submission envelope
     * @param answers list of submitted answer DTOs
     * @param questionMap question lookup by question ID
     * @param submissionTime coarse-grained submission timestamp
     */
    private void persistAnswers(CohortSurveySubmission submission,
                                List<AnswerSubmissionDto> answers,
                                Map<UUID, CohortSurveyQuestion> questionMap,
                                LocalDateTime submissionTime) {
        Set<AnswerKey> storedAnswers = new HashSet<>();
        for (AnswerSubmissionDto answerDto : answers) {
            CohortSurveyQuestion question = questionMap.get(answerDto.getQuestionId());
            if (question == null) {
                continue;
            }
            if (!storedAnswers.add(new AnswerKey(answerDto.getQuestionId(), answerDto.getTargetProfessorId()))) {
                continue;
            }
            CohortSurveyAnswer answer = buildSurveyAnswer(submission, question, answerDto, submissionTime);
            answerRepository.save(answer);
        }
    }

    /**
     * Constructs a single survey answer entity from the submission payload.
     *
     * @param submission parent submission envelope
     * @param question question being answered
     * @param answerDto submitted answer payload
     * @param submissionTime coarse-grained submission timestamp
     * @return constructed answer entity
     */
    private CohortSurveyAnswer buildSurveyAnswer(CohortSurveySubmission submission,
                                                 CohortSurveyQuestion question,
                                                 AnswerSubmissionDto answerDto,
                                                 LocalDateTime submissionTime) {
        Integer numericVal = answerDto.getNumericValue();
        if (question.getQuestionType() == SurveyQuestionType.SCALE_NPS_1_10 && answerDto.getSelectedOption() != null) {
            try {
                numericVal = Integer.parseInt(answerDto.getSelectedOption());
            } catch (NumberFormatException ignored) {
                // Use numericVal if already provided
            }
        }

        String textVal = null;
        if (question.getQuestionType() == SurveyQuestionType.TEXT && answerDto.getTextValue() != null) {
            String stripped = answerDto.getTextValue().strip();
            if (!stripped.isEmpty()) {
                textVal = answerDto.getTextValue();
            }
        }

        return CohortSurveyAnswer.builder()
                .submission(submission)
                .question(question)
                .targetProfessorId(answerDto.getTargetProfessorId())
                .selectedOption(answerDto.getSelectedOption())
                .numericValue(numericVal)
                .textValue(textVal)
                .createdDatetime(submissionTime)
                .createdUser(null)
                .lastUpdatedDatetime(submissionTime)
                .lastUpdatedUser(null)
                .active(true)
                .build();
    }

    /**
     * Records the student's participation, flushing immediately so a concurrent
     * submission that won the race is rejected by the partial unique index
     * {@code uq_cohort_survey_participant_active} here, where it can be mapped
     * to the documented 409 instead of surfacing as a 500 at commit time.
     *
     * @param participant participation record to persist
     */
    private void saveParticipantTracking(CohortSurveyParticipant participant) {
        try {
            participantRepository.save(participant);
            participantRepository.flush();
        } catch (DataIntegrityViolationException raced) {
            // Another request recorded the participation between the completed
            // check and this save: the contract documents 409 for a repeat submit.
            throw new ResponseStatusException(HttpStatus.CONFLICT, ALREADY_COMPLETED_MESSAGE, raced);
        }
    }

    /**
     * Closes the survey for an archived cohort, blocking further submissions.
     *
     * @param cohortId cohort identifier
     * @param userId user performing the closure
     */
    @Transactional
    public void closeSurveyForCohort(UUID cohortId, UUID userId) {
        CourseCohort cohort = cohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));

        if (cohort.getStatus() != CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cohort must be ARCHIVED to close survey");
        }

        CohortSurvey survey = surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found for cohort"));

        if (survey.isClosed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, SURVEY_ALREADY_CLOSED_MESSAGE);
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        survey.setClosedAt(now);
        survey.setLastUpdatedDatetime(now);
        survey.setLastUpdatedUser(userId);
        surveyRepository.save(survey);

        if (summaryClosedDispatcher != null) {
            SurveySummaryClosed payload = summaryClosedDispatcher.buildPayload(cohort, survey);
            if (applicationEvents != null && payload != null) {
                applicationEvents.publishEvent(payload);
            } else {
                summaryClosedDispatcher.dispatch(cohort, survey);
            }
        }
    }

    /**
     * Resends the survey summary closed event to Kafka for an already closed cohort survey.
     *
     * @param cohortId cohort identifier
     */
    @Transactional
    public void resendSurveySummary(UUID cohortId) {
        CourseCohort cohort = cohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cohort not found"));

        if (cohort.getStatus() != CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cohort must be ARCHIVED to resend survey summary");
        }

        CohortSurvey survey = surveyRepository.findByCourseCohortIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found for cohort"));

        if (!survey.isClosed()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Survey is not closed");
        }

        if (summaryClosedDispatcher != null) {
            summaryClosedDispatcher.dispatch(cohort, survey);
        }
    }

    /**
     * Injects the optional survey summary closed dispatcher.
     *
     * @param dispatcher survey summary closed dispatcher
     */
    @Autowired(required = false)
    public void setSurveySummaryClosedDispatcher(SurveySummaryClosedDispatcher dispatcher) {
        this.summaryClosedDispatcher = dispatcher;
    }

    /**
     * Injects the optional application event publisher.
     *
     * @param events application event publisher
     */
    @Autowired(required = false)
    public void setApplicationEventPublisher(ApplicationEventPublisher events) {
        this.applicationEvents = events;
    }

    /**
     * Resolves standard option labels for a given question scale type.
     *
     * @param type scale type
     * @return list of options or empty list
     */
    public List<String> resolveAvailableOptions(SurveyQuestionType type) {
        if (type == null) {
            return Collections.emptyList();
        }
        return switch (type) {
            case SCALE_UTN_STANDARD -> OPTIONS_UTN_STANDARD;
            case SCALE_IMPORTANCE -> OPTIONS_IMPORTANCE;
            case SCALE_FREQUENCY -> OPTIONS_FREQUENCY;
            case SCALE_NPS_1_10 -> OPTIONS_NPS;
            case TEXT -> Collections.emptyList();
        };
    }

    /**
     * Validates that every submitted answer for a 1-10 NPS question carries a
     * value inside the documented range, whether it arrived as numeric value or
     * as the selected option, so an out-of-range score is rejected with a 400
     * instead of being silently dropped from the analytics.
     *
     * @param survey cohort survey
     * @param submittedAnswers answers submitted by student
     */
    private void validateNpsAnswers(CohortSurvey survey, List<AnswerSubmissionDto> submittedAnswers) {
        if (submittedAnswers == null) {
            return;
        }
        Set<UUID> npsQuestionIds = survey.getSections().stream()
                .flatMap(section -> section.getQuestions().stream())
                .filter(question -> question.getQuestionType() == SurveyQuestionType.SCALE_NPS_1_10)
                .map(CohortSurveyQuestion::getId)
                .collect(Collectors.toSet());
        for (AnswerSubmissionDto answer : submittedAnswers) {
            if (npsQuestionIds.contains(answer.getQuestionId())) {
                assertNpsValueInRange(answer);
            }
        }
    }

    /**
     * Rejects a submitted NPS answer whose numeric value or selected option
     * falls outside the 1-10 scale.
     *
     * @param answer submitted answer for a 1-10 NPS question
     */
    private void assertNpsValueInRange(AnswerSubmissionDto answer) {
        if (answer.getNumericValue() != null && !isNpsRating(answer.getNumericValue())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, NPS_RANGE_MESSAGE);
        }
        String selectedOption = answer.getSelectedOption();
        if (selectedOption != null && !selectedOption.isBlank() && !isNpsRating(parseNpsOption(selectedOption))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, NPS_RANGE_MESSAGE);
        }
    }

    /**
     * Checks a parsed score against the documented 1-10 NPS scale.
     *
     * @param score parsed score, possibly null when the option was not numeric
     * @return true when the score is inside the scale
     */
    private boolean isNpsRating(Integer score) {
        return score != null && score >= NPS_MIN_RATING && score <= NPS_MAX_RATING;
    }

    /**
     * Parses a submitted NPS selected option as an integer.
     *
     * @param selectedOption raw option submitted by the student
     * @return the parsed score, or null when the option is not numeric
     */
    private Integer parseNpsOption(String selectedOption) {
        try {
            return Integer.parseInt(selectedOption.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * Validates that all required questions in the survey have received answers.
     *
     * @param survey cohort survey
     * @param submittedAnswers answers submitted by student
     * @param professorIds identifiers of professors assigned to cohort
     */
    private void validateRequiredAnswers(CohortSurvey survey,
                                         List<AnswerSubmissionDto> submittedAnswers,
                                         Set<UUID> professorIds) {
        if (submittedAnswers == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answers list cannot be null");
        }

        for (CohortSurveySection section : survey.getSections()) {
            if (!section.isActive()) {
                continue;
            }
            validateSectionQuestions(section, submittedAnswers, professorIds);
        }
    }

    private void validateSectionQuestions(CohortSurveySection section,
                                          List<AnswerSubmissionDto> submittedAnswers,
                                          Set<UUID> professorIds) {
        for (CohortSurveyQuestion question : section.getQuestions()) {
            if (!question.isActive() || !question.isRequired()) {
                continue;
            }
            if (section.getSectionType() == SurveySectionType.PER_PROFESSOR) {
                validateProfessorQuestion(question, submittedAnswers, professorIds);
            } else {
                validateGeneralQuestion(question, submittedAnswers);
            }
        }
    }

    private void validateProfessorQuestion(CohortSurveyQuestion question,
                                           List<AnswerSubmissionDto> submittedAnswers,
                                           Set<UUID> professorIds) {
        for (AnswerSubmissionDto a : submittedAnswers) {
            if (Objects.equals(a.getQuestionId(), question.getId())
                    && a.getTargetProfessorId() != null
                    && !professorIds.contains(a.getTargetProfessorId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Target professor is not assigned to this cohort");
            }
        }

        for (UUID profId : professorIds) {
            boolean answered = submittedAnswers.stream().anyMatch(a ->
                    Objects.equals(a.getQuestionId(), question.getId())
                            && Objects.equals(a.getTargetProfessorId(), profId)
                            && hasAnswerValue(a, question.getQuestionType()));
            if (!answered) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Missing answer for professor question: " + question.getQuestionText());
            }
        }
    }

    private void validateGeneralQuestion(CohortSurveyQuestion question,
                                         List<AnswerSubmissionDto> submittedAnswers) {
        boolean answered = submittedAnswers.stream().anyMatch(a ->
                Objects.equals(a.getQuestionId(), question.getId())
                        && hasAnswerValue(a, question.getQuestionType()));
        if (!answered) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Missing answer for required question: " + question.getQuestionText());
        }
    }

    /**
     * Checks whether an answer item contains a non-empty value according to its question type.
     *
     * @param answer submitted answer
     * @param type question scale type
     * @return true if valid answer value is present
     */
    private boolean hasAnswerValue(AnswerSubmissionDto answer, SurveyQuestionType type) {
        if (type == SurveyQuestionType.TEXT) {
            return answer.getTextValue() != null && !answer.getTextValue().isBlank();
        }
        if (type == SurveyQuestionType.SCALE_NPS_1_10) {
            return (answer.getNumericValue() != null
                    && answer.getNumericValue() >= NPS_MIN_RATING
                    && answer.getNumericValue() <= NPS_MAX_RATING)
                    || (answer.getSelectedOption() != null && !answer.getSelectedOption().isBlank());
        }
        return answer.getSelectedOption() != null && !answer.getSelectedOption().isBlank();
    }

    /**
     * Identity of one stored answer inside a submission: the question plus the
     * professor it targets, so repeated entries for the same question are
     * ignored while per-professor answers stay one row each.
     *
     * @param questionId question identifier
     * @param targetProfessorId target professor identifier, or null outside per-professor sections
     */
    private record AnswerKey(UUID questionId, UUID targetProfessorId) {
    }
}
