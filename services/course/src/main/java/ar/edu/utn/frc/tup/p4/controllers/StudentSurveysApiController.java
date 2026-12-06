package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.PendingSurveyDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.survey.CohortSurveyService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.UUID;

/**
 * REST controller implementing the generated StudentSurveys API contract.
 */
@Controller
@SuppressWarnings("PMD.CommentSize")
public class StudentSurveysApiController implements StudentSurveysApi {

    /** Catalogue permission course.surveys.respond. */
    private static final String SURVEYS_RESPOND = "course.surveys.respond";

    /** Current user provider. */
    private final CurrentUserProvider currentUserProvider;

    /** Survey business service. */
    private final CohortSurveyService surveyService;

    /**
     * Creates the student surveys controller.
     *
     * @param userProvider user provider
     * @param surveyBusinessService survey service
     */
    public StudentSurveysApiController(CurrentUserProvider userProvider,
                                       CohortSurveyService surveyBusinessService) {
        this.currentUserProvider = userProvider;
        this.surveyService = surveyBusinessService;
    }

    /**
     * Retrieves all pending surveys for the authenticated student.
     *
     * @return 200 OK with list of pending surveys
     */
    @Override
    @RequirePermission(value = SURVEYS_RESPOND, legacyRoles = {"STUDENT"})
    public ResponseEntity<List<PendingSurveyDto>> getPendingSurveys() {
        UUID studentId = currentUserProvider.getUserId();
        List<PendingSurveyDto> pending = surveyService.getPendingSurveysForStudent(studentId);
        return ResponseEntity.ok(pending);
    }
}
