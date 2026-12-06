package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CommentItemDto;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationFormResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.GeneralSurveyAnalyticsDto;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorSurveyAnalyticsDto;
import ar.edu.utn.frc.tup.p4.dtos.SubmitSurveyRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyCommentsPageResponseDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.survey.CohortSurveyAnalyticsService;
import ar.edu.utn.frc.tup.p4.services.survey.CohortSurveyService;
import ar.edu.utn.frc.tup.p4.services.survey.SurveyTemplateService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * REST controller implementing the generated CohortSurveys API contract.
 */
@Controller
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class CohortSurveysApiController implements CohortSurveysApi {

    /** Catalogue permission course.surveys.read. */
    private static final String SURVEYS_READ = "course.surveys.read";
    /** Catalogue permission course.surveys.write. */
    private static final String SURVEYS_WRITE = "course.surveys.write";
    /** Catalogue permission course.surveys.respond. */
    private static final String SURVEYS_RESPOND = "course.surveys.respond";
    /** Catalogue permission for the administrator-only summary resend. */
    private static final String SURVEYS_RESEND = "course.surveys.resend";

    /** Default page size for qualitative comments. */
    private static final int DEFAULT_PAGE_SIZE = 20;
    /** Maximum page size for qualitative comments. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Current user provider. */
    private final CurrentUserProvider currentUserProvider;

    /** Survey business service. */
    private final CohortSurveyService surveyService;

    /** Analytics business service. */
    private final CohortSurveyAnalyticsService analyticsService;

    /** Template configuration service. */
    private final SurveyTemplateService templateService;

    /**
     * Creates the cohort surveys controller with required dependencies.
     *
     * @param userProvider user provider
     * @param surveys survey service
     * @param analytics analytics service
     * @param templates template service
     */
    public CohortSurveysApiController(CurrentUserProvider userProvider,
                                      CohortSurveyService surveys,
                                      CohortSurveyAnalyticsService analytics,
                                      SurveyTemplateService templates) {
        this.currentUserProvider = userProvider;
        this.surveyService = surveys;
        this.analyticsService = analytics;
        this.templateService = templates;
    }

    /**
     * Retrieves the evaluation form for a cohort.
     *
     * @param courseCohortId cohort identifier
     * @return 200 OK with evaluation form
     */
    @Override
    @RequirePermission(value = SURVEYS_RESPOND, legacyRoles = {"STUDENT"})
    public ResponseEntity<EvaluationFormResponseDto> getSurveyForm(UUID courseCohortId) {
        UUID studentId = currentUserProvider.getUserId();
        EvaluationFormResponseDto form = surveyService.getEvaluationFormForCohort(courseCohortId, studentId);
        return ResponseEntity.ok(form);
    }

    /**
     * Submits survey answers anonymously.
     *
     * @param courseCohortId cohort identifier
     * @param submitSurveyRequestDto submission payload
     * @return 204 No Content
     */
    @Override
    @RequirePermission(value = SURVEYS_RESPOND, legacyRoles = {"STUDENT"})
    public ResponseEntity<Void> submitSurveyResponses(UUID courseCohortId,
                                                      SubmitSurveyRequestDto submitSurveyRequestDto) {
        UUID studentId = currentUserProvider.getUserId();
        surveyService.submitSurveyResponses(courseCohortId, studentId, submitSurveyRequestDto);
        return ResponseEntity.noContent().build();
    }

    /**
     * Closes the survey for an archived cohort, blocking further submissions.
     *
     * @param courseCohortId cohort identifier
     * @return 204 No Content
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {"ADMIN", "GESTOR"})
    public ResponseEntity<Void> closeCohortSurvey(UUID courseCohortId) {
        UUID userId = currentUserProvider.getUserId();
        surveyService.closeSurveyForCohort(courseCohortId, userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Resends the survey summary event to Kafka for a closed cohort.
     *
     * @param courseCohortId cohort identifier
     * @return 204 No Content
     */
    @Override
    @RequirePermission(value = SURVEYS_RESEND, legacyRoles = {"ADMIN"})
    public ResponseEntity<Void> resendCohortSurveySummary(UUID courseCohortId) {
        surveyService.resendSurveySummary(courseCohortId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Assigns a survey template to a course cohort.
     *
     * @param courseCohortId cohort identifier
     * @param templateId template identifier
     * @return 204 No Content
     */
    @Override
    @RequirePermission(value = SURVEYS_WRITE, legacyRoles = {"ADMIN", "GESTOR"})
    public ResponseEntity<Void> assignSurveyTemplateToCohort(UUID courseCohortId, UUID templateId) {
        UUID userId = currentUserProvider.getUserId();
        templateService.assignTemplateToCohort(courseCohortId, templateId, userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Retrieves aggregated general survey metrics and NPS.
     *
     * @param courseCohortId cohort identifier
     * @return 200 OK with general analytics
     */
    @Override
    @RequirePermission(value = SURVEYS_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<GeneralSurveyAnalyticsDto> getGeneralSurveyAnalytics(UUID courseCohortId) {
        GeneralSurveyAnalyticsDto analytics = analyticsService.getGeneralAnalytics(courseCohortId);
        return ResponseEntity.ok(analytics);
    }

    /**
     * Retrieves teaching staff evaluations and ratings.
     *
     * @param courseCohortId cohort identifier
     * @return 200 OK with professor analytics
     */
    @Override
    @RequirePermission(value = SURVEYS_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<ProfessorSurveyAnalyticsDto> getProfessorSurveyAnalytics(UUID courseCohortId) {
        ProfessorSurveyAnalyticsDto analytics = analyticsService.getProfessorAnalytics(courseCohortId);
        return ResponseEntity.ok(analytics);
    }

    /**
     * Retrieves qualitative comments for a text question.
     *
     * @param courseCohortId cohort identifier
     * @param questionId question identifier
     * @param page page number
     * @param size page size
     * @return 200 OK with paginated comments page
     */
    @Override
    @RequirePermission(value = SURVEYS_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    public ResponseEntity<SurveyCommentsPageResponseDto> getSurveyComments(UUID courseCohortId, UUID questionId,
                                                                          Integer page, Integer size) {
        if (page != null && page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page index must not be less than zero");
        }
        if (size != null && (size < 1 || size > MAX_PAGE_SIZE)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page size must be between 1 and 100");
        }
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        Page<CommentItemDto> comments = analyticsService.getQualitativeComments(courseCohortId, questionId, pageable);
        SurveyCommentsPageResponseDto response = new SurveyCommentsPageResponseDto()
                .content(comments.getContent())
                .page(comments.getNumber())
                .size(comments.getSize())
                .totalElements(comments.getTotalElements())
                .totalPages(comments.getTotalPages());
        return ResponseEntity.ok(response);
    }
}
