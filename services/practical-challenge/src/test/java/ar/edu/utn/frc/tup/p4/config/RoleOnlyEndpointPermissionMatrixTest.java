package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.web.GradeAdjustmentController;
import ar.edu.utn.frc.tup.p4.assessment.regrade.web.AttemptRegradeController;
import ar.edu.utn.frc.tup.p4.assessment.review.web.CodeReviewController;
import ar.edu.utn.frc.tup.p4.assessment.review.web.MyReviewMarkController;
import ar.edu.utn.frc.tup.p4.assessment.review.web.ReviewMarkController;
import ar.edu.utn.frc.tup.p4.assessment.session.web.DevDeadlineController;
import ar.edu.utn.frc.tup.p4.assessment.session.web.PairingCodeController;
import ar.edu.utn.frc.tup.p4.assessment.session.web.DevSessionEventsController;
import ar.edu.utn.frc.tup.p4.assessment.session.web.SessionStatusController;
import ar.edu.utn.frc.tup.p4.authoring.web.AuthoringCopilotController;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.bugfix.web.BugFixBaselineController;
import ar.edu.utn.frc.tup.p4.composition.web.ChallengeCompositionController;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionController;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionController;
import ar.edu.utn.frc.tup.p4.controllers.AttemptCorrectionController;
import ar.edu.utn.frc.tup.p4.controllers.EngineController;
import ar.edu.utn.frc.tup.p4.controllers.GradingPlanController;
import ar.edu.utn.frc.tup.p4.controllers.LlmGradingRubricController;
import ar.edu.utn.frc.tup.p4.controllers.PracticalChallengeController;
import ar.edu.utn.frc.tup.p4.controllers.PracticalTechnologyCatalogController;
import ar.edu.utn.frc.tup.p4.controllers.ReferenceSolutionController;
import ar.edu.utn.frc.tup.p4.controllers.SubmitController;
import ar.edu.utn.frc.tup.p4.criteria.web.CriteriaCatalogController;
import ar.edu.utn.frc.tup.p4.criteria.web.CriteriaRubricController;
import ar.edu.utn.frc.tup.p4.inline.web.InlineAttemptController;
import ar.edu.utn.frc.tup.p4.refactoring.web.RefactoringBaselineController;
import ar.edu.utn.frc.tup.p4.sql.web.SqlAttemptController;
import ar.edu.utn.frc.tup.p4.sokoban.controllers.SokobanAuthoringController;
import ar.edu.utn.frc.tup.p4.sokoban.controllers.SokobanGameController;
import ar.edu.utn.frc.tup.p4.workspace.web.ChallengeProvisioningController;
import ar.edu.utn.frc.tup.p4.workspace.web.TemplateAuthoringController;
import ar.edu.utn.frc.tup.p4.workspace.web.WorkspaceController;
import ar.edu.utn.frc.tup.p4.workspace.web.AttemptSubmissionController;
import ar.edu.utn.frc.tup.p4.llm.evaluation.AiEvaluationController;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.TeacherGitAuthorizationController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The endpoints develop guarded only by role carry a catalogue code derived from the roles they accepted: the code,
 * the legacy roles and the base packs that hold the code must give the same access as the role check did.
 */
@DisplayName("Role-only endpoints carry the permission derived from their roles")
class RoleOnlyEndpointPermissionMatrixTest {

    private static final String PROFESSOR = "PROFESSOR";
    private static final String STUDENT = "STUDENT";
    private static final List<String> PERSON_ROLES = List.of(STUDENT, PROFESSOR, "GESTOR", "ADMIN");
    private static final String PREFIX = "practical-challenge.";

    /** Packs of the person roles that hold each code of the matrix (paquetes-base.yml). */
    private static final Map<String, Set<String>> HOLDERS = Map.ofEntries(
            Map.entry(PREFIX + "attempt.read", Set.of(STUDENT, PROFESSOR)),
            Map.entry(PREFIX + "my-attempt.read", Set.of(STUDENT)),
            Map.entry(PREFIX + "correction.read", Set.of(STUDENT, PROFESSOR)),
            Map.entry(PREFIX + "course-attempt-summary.read", Set.of(PROFESSOR, "ADMIN", "GESTOR")),
            Map.entry(PREFIX + "attempt.write", Set.of(STUDENT)),
            Map.entry(PREFIX + "attempt-evaluation.write", Set.of(STUDENT, PROFESSOR)),
            Map.entry(PREFIX + "challenge.read", Set.of(STUDENT, PROFESSOR, "GESTOR", "ADMIN")),
            Map.entry(PREFIX + "reference-solution.read", Set.of(PROFESSOR, "GESTOR", "ADMIN")),
            Map.entry(PREFIX + "reference-solution.write", Set.of(PROFESSOR, "GESTOR", "ADMIN")),
            Map.entry(PREFIX + "challenge.write", Set.of(PROFESSOR, "GESTOR", "ADMIN")),
            Map.entry(PREFIX + "challenge-authoring.read", Set.of(PROFESSOR, "GESTOR", "ADMIN")),
            Map.entry(PREFIX + "sokoban.read", Set.of(STUDENT)),
            Map.entry(PREFIX + "sokoban-authoring.read", Set.of(PROFESSOR)),
            Map.entry(PREFIX + "my-workspace.read", Set.of(STUDENT)),
            Map.entry(PREFIX + "workspace.read", Set.of(STUDENT, PROFESSOR)),
            Map.entry(PREFIX + "workspace-status.read", Set.of(PROFESSOR)),
            Map.entry(PREFIX + "rubric.read", Set.of(PROFESSOR)),
            Map.entry(PREFIX + "rubric.write", Set.of(PROFESSOR)),
            Map.entry(PREFIX + "review-mark.write", Set.of(PROFESSOR, "ADMIN")));

    /**
     * Roles that hold a reused code without having had the route: the service keeps refusing them because the
     * caller must teach the cohort (review marks).
     */
    private static final Map<String, Set<String>> SERVICE_GATED_EXTRAS = Map.of(
            PREFIX + "review-mark.write", Set.of("ADMIN"),
            // GESTOR and ADMIN read a challenge through GET /{id} and its template files. The other holders of the
            // code stay safe: the technology catalog is static and the rubric criteria go through the challenge
            // read policy, which still refuses a caller who does not teach the cohort.
            PREFIX + "challenge.read", Set.of("GESTOR", "ADMIN"));

    private record Row(Class<?> controller, String verb, String path, String code, List<String> roles) {
        @Override
        public String toString() {
            return controller.getSimpleName() + " " + verb + " " + path;
        }
    }

    private static Row row(Class<?> controller, String verb, String path, String code, String... roles) {
        return new Row(controller, verb, path, PREFIX + code, List.of(roles));
    }

    private static List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        rows.add(row(AiEvaluationController.class, "GET", "/{attemptId}/ai-evaluation", "correction.read", STUDENT, PROFESSOR));
        for (String suffix : List.of("", "/files", "/diff")) {
            rows.add(row(AttemptSubmissionController.class, "GET", "/{attemptId}/submission" + suffix,
                    "attempt.read", PROFESSOR, STUDENT, "MS"));
        }
        rows.add(row(CodeReviewController.class, "GET", "", "code-review.read", PROFESSOR));
        for (String[] write : new String[][] {{"POST", "/grading-feedback/draft"}, {"PATCH", "/grading-feedback/draft"},
            {"POST", "/grading-feedback/draft/comments"}, {"POST", "/grading-feedback/draft/publish"},
            {"DELETE", "/grading-feedback/draft"}, {"POST", "/draft/comments"},
            {"PATCH", "/draft/comments/{commentId}"}, {"DELETE", "/draft/comments/{commentId}"},
            {"POST", "/draft/publish"}}) {
            rows.add(row(CodeReviewController.class, write[0], write[1], "code-review.write", PROFESSOR));
        }
        rows.add(row(GradeAdjustmentController.class, "GET", "", "grade-adjustment.read", PROFESSOR));
        rows.add(row(GradeAdjustmentController.class, "POST", "", "grade-adjustment.write", PROFESSOR));
        rows.add(row(AttemptRegradeController.class, "POST", "", "regrade.write", PROFESSOR));
        rows.add(row(AttemptRegradeController.class, "GET", "", "regrade.read", PROFESSOR));
        rows.add(row(AttemptRegradeController.class, "GET", "/{regradeId}", "regrade.read", PROFESSOR));
        rows.add(row(ReviewMarkController.class, "POST", "", "review-mark.write", PROFESSOR));
        rows.add(row(ReviewMarkController.class, "POST", "/{markId}/state", "review-mark.write", PROFESSOR));
        rows.add(row(TeacherGitAuthorizationController.class, "POST", "", "git-authorization.write", PROFESSOR));
        rows.add(row(TeacherGitAuthorizationController.class, "GET", "", "git-authorization.read", PROFESSOR));
        rows.add(row(TeacherGitAuthorizationController.class, "DELETE", "/{authorizationId}",
                "git-authorization.write", PROFESSOR));
        rows.add(row(AttemptCorrectionController.class, "POST", "/{attemptId}/corrections/{correctionId}/requeue",
                "correction.requeue", PROFESSOR));
        rows.add(row(AttemptCorrectionController.class, "POST", "/{attemptId}/ai-grading/retry",
                "correction.requeue", PROFESSOR));
        rows.add(row(AuthoringCopilotController.class, "POST", "/{challenge_id}/authoring/operations",
                "authoring-copilot.write", PROFESSOR));
        rows.add(row(AuthoringCopilotController.class, "GET",
                "/{challenge_id}/authoring/operations/{operation_id}", "authoring-copilot.read", PROFESSOR));
        rows.add(row(AuthoringCopilotController.class, "GET", "/{challenge_id}/authoring/proposals/{proposal_id}",
                "authoring-copilot.read", PROFESSOR));
        rows.add(row(AuthoringCopilotController.class, "POST",
                "/{challenge_id}/authoring/proposals/{proposal_id}/decision", "authoring-copilot.write", PROFESSOR));
        rows.add(row(InlineAttemptController.class, "GET", "/{attemptId}/inline", "my-attempt.read", STUDENT));
        rows.add(row(MyReviewMarkController.class, "GET", "", "my-attempt.read", STUDENT));
        rows.add(row(DevSessionEventsController.class, "GET", "", "my-attempt.read", STUDENT));
        rows.add(row(SessionStatusController.class, "GET", "", "my-attempt.read", STUDENT));
        rows.add(row(SqlAttemptController.class, "GET", "/{attemptId}/sql", "my-attempt.read", STUDENT));
        rows.add(row(SqlAttemptController.class, "POST", "/{attemptId}/sql/run", "attempt.write", STUDENT));
        rows.add(row(SubmitController.class, "POST", "/{attemptId}/submit", "attempt.write", STUDENT));
        rows.add(row(DevDeadlineController.class, "PUT", "/deadline", "attempt.write", STUDENT));
        rows.add(row(DevDeadlineController.class, "POST", "/close", "attempt.write", STUDENT));
        rows.add(row(PairingCodeController.class, "POST", "", "attempt.write", STUDENT));
        rows.add(row(InlineAttemptController.class, "PUT", "/{attemptId}/answer", "attempt.write", STUDENT));
        rows.add(row(InlineAttemptController.class, "POST", "/{attemptId}/answer/submit", "attempt.write", STUDENT));
        rows.add(row(EngineController.class, "POST", "/evaluate", "attempt-evaluation.write", PROFESSOR, STUDENT));
        rows.add(row(ChallengeProvisioningController.class, "GET", "/{id}/provisioning-status",
                "challenge-authoring.read", PROFESSOR, "GESTOR", "ADMIN"));
        rows.add(row(TemplateAuthoringController.class, "GET", "/{id}/content/status",
                "challenge-authoring.read", PROFESSOR, "GESTOR", "ADMIN"));
        // Technology catalog and composition authoring replace the retired LanguageCatalogController.
        rows.add(row(PracticalTechnologyCatalogController.class, "GET", "/technology-catalog", "challenge.read",
                PROFESSOR, STUDENT));
        rows.add(row(PracticalTechnologyCatalogController.class, "POST", "/technology-catalog/composition",
                "challenge.read", PROFESSOR, STUDENT));
        rows.add(row(CompositionController.class, "GET", "/technology-catalog/composition-capabilities",
                "challenge-authoring.read", PROFESSOR, "GESTOR", "ADMIN"));
        rows.add(row(CompositionController.class, "POST", "/technology-catalog/composition/validate",
                "challenge-authoring.read", PROFESSOR, "GESTOR", "ADMIN"));
        for (String[] read : new String[][] {{"GET", "/{id}/composition"},
            {"POST", "/{id}/composition/validate-draft"}, {"POST", "/{id}/composition/scaffold-preview"},
            {"POST", "/{id}/composition/initial-preview"}}) {
            rows.add(row(ChallengeCompositionController.class, read[0], read[1], "challenge-authoring.read",
                    PROFESSOR, "GESTOR", "ADMIN"));
        }
        rows.add(row(DetectedCompositionController.class, "POST", "/{id}/composition/detected-preview",
                "challenge-authoring.read", PROFESSOR, "GESTOR", "ADMIN"));
        rows.add(row(PracticalChallengeController.class, "GET", "/{id}", "challenge.read",
                PROFESSOR, "GESTOR", "ADMIN", STUDENT));
        rows.add(row(TemplateAuthoringController.class, "GET", "/{id}/template/files", "challenge.read",
                PROFESSOR, "GESTOR", "ADMIN", STUDENT));
        rows.add(row(PracticalChallengeController.class, "PATCH", "/{id}", "challenge.write",
                PROFESSOR, "GESTOR", "ADMIN"));
        rows.add(row(PracticalChallengeController.class, "POST", "/{id}/variants", "challenge.write",
                PROFESSOR, "GESTOR", "ADMIN"));
        rows.add(row(ReferenceSolutionController.class, "GET", "", "reference-solution.read",
                PROFESSOR, "GESTOR", "ADMIN"));
        rows.add(row(ReferenceSolutionController.class, "POST", "/revisions", "reference-solution.write",
                PROFESSOR, "GESTOR", "ADMIN"));
        rows.add(row(SokobanAuthoringController.class, "GET", "/level", "sokoban-authoring.read", PROFESSOR));
        rows.add(row(SokobanGameController.class, "GET", "/level/public", "sokoban.read", STUDENT));
        rows.add(row(WorkspaceController.class, "GET", "/attempts/{attemptId}/workspace/files",
                "my-workspace.read", STUDENT));
        rows.add(row(WorkspaceController.class, "GET", "/attempts/{attemptId}/workspace/versions",
                "workspace.read", STUDENT, PROFESSOR));
        rows.add(row(WorkspaceController.class, "GET", "/workspace/git/status", "workspace-status.read",
                PROFESSOR));
        rows.add(row(CriteriaCatalogController.class, "GET", "/criteria-catalog", "rubric.read", PROFESSOR));
        rows.add(row(CriteriaCatalogController.class, "GET", "/criteria-presets", "rubric.read", PROFESSOR));
        rows.add(row(CriteriaRubricController.class, "POST", "/evaluation-rubric/validate", "rubric.read", PROFESSOR));
        rows.add(row(CriteriaRubricController.class, "GET", "/challenges/{challenge_id}/evaluation-rubric/document",
                "rubric.read", PROFESSOR));
        rows.add(row(CriteriaRubricController.class, "PUT", "/challenges/{challenge_id}/evaluation-rubric/document",
                "rubric.write", PROFESSOR));
        rows.add(row(BugFixBaselineController.class, "GET", "", "bugfix-baseline.read", PROFESSOR));
        rows.add(row(BugFixBaselineController.class, "POST", "/runs", "bugfix-baseline.write", PROFESSOR));
        rows.add(row(BugFixBaselineController.class, "POST", "/previews", "bugfix-baseline.write", PROFESSOR));
        rows.add(row(BugFixBaselineController.class, "GET", "/previews/{previewId}", "bugfix-baseline.read",
                PROFESSOR));
        rows.add(row(RefactoringBaselineController.class, "GET", "", "refactoring-baseline.read", PROFESSOR));
        rows.add(row(RefactoringBaselineController.class, "POST", "/runs", "refactoring-baseline.write", PROFESSOR));
        rows.add(row(RefactoringBaselineController.class, "POST", "/previews", "refactoring-baseline.write",
                PROFESSOR));
        rows.add(row(RefactoringBaselineController.class, "GET", "/previews/{previewId}", "refactoring-baseline.read",
                PROFESSOR));
        rows.add(row(LlmGradingRubricController.class, "GET", "/llm-grading-rubric-template", "rubric.read",
                PROFESSOR));
        rows.add(row(LlmGradingRubricController.class, "GET", "/challenges/{challenge_id}/llm-grading-rubric",
                "rubric.read", PROFESSOR));
        rows.add(row(LlmGradingRubricController.class, "PUT", "/challenges/{challenge_id}/llm-grading-rubric",
                "rubric.write", PROFESSOR));
        rows.add(row(LlmGradingRubricController.class, "GET", "/challenges/{challenge_id}/llm-grading-evaluator",
                "rubric.read", PROFESSOR));
        rows.add(row(LlmGradingRubricController.class, "PUT", "/challenges/{challenge_id}/llm-grading-evaluator",
                "rubric.write", PROFESSOR));
        rows.add(row(LlmGradingRubricController.class, "GET",
                "/challenges/{challenge_id}/llm-grading-rubric/criteria", "challenge.read", PROFESSOR, STUDENT));
        rows.add(row(LlmGradingRubricController.class, "GET",
                "/attempts/{attempt_id}/llm-grading-rubric/criteria", "challenge.read", PROFESSOR, STUDENT));
        // The grading plan mirrors the LLM rubric: reads and prompt approvals use rubric.read, saving uses rubric.write.
        rows.add(row(GradingPlanController.class, "GET", "", "rubric.read", PROFESSOR));
        rows.add(row(GradingPlanController.class, "PUT", "", "rubric.write", PROFESSOR));
        rows.add(row(GradingPlanController.class, "GET", "/versions/{plan_version_id}/prompts", "rubric.read",
                PROFESSOR));
        rows.add(row(GradingPlanController.class, "PUT", "/versions/{plan_version_id}/items/{item_id}/prompt/approval",
                "rubric.read", PROFESSOR));
        return rows;
    }

    static Stream<Row> allRows() {
        return rows().stream();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static Method handler(Row row) {
        List<Method> found = new ArrayList<>();
        for (Method method : row.controller().getDeclaredMethods()) {
            RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
            if (mapping == null || mapping.method().length == 0) {
                continue;
            }
            String path = mapping.path().length == 0 ? "" : mapping.path()[0];
            if (mapping.method()[0].name().equals(row.verb()) && path.equals(row.path())) {
                found.add(method);
            }
        }
        assertThat(found).as("handler of %s", row).hasSize(1);
        return found.get(0);
    }

    private static RequirePermission effective(Method method) {
        RequirePermission onMethod = AnnotatedElementUtils.findMergedAnnotation(method, RequirePermission.class);
        return onMethod != null ? onMethod
                : AnnotatedElementUtils.findMergedAnnotation(method.getDeclaringClass(), RequirePermission.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("allRows")
    @DisplayName("The handler carries the code and the legacy roles of its row and no role check")
    void handlerCarriesItsRow(Row row) {
        Method handler = handler(row);
        RequirePermission permission = effective(handler);

        assertThat(permission).as("@RequirePermission of %s", row).isNotNull();
        assertThat(permission.value()).isEqualTo(row.code());
        assertThat(permission.legacyRoles()).containsExactlyInAnyOrderElementsOf(row.roles());
        PreAuthorize barrier = AnnotatedElementUtils.findMergedAnnotation(handler, PreAuthorize.class);
        if (handler.isAnnotationPresent(RequirePerson.class)) {
            assertThat(barrier.value()).isEqualTo("hasAuthority('ROLE_PERSON')");
        } else {
            assertThat(barrier).isNull();
        }
        PreAuthorize classBarrier = AnnotatedElementUtils.findMergedAnnotation(
                handler.getDeclaringClass(), PreAuthorize.class);
        if (handler.getDeclaringClass().isAnnotationPresent(RequirePerson.class)) {
            assertThat(classBarrier.value()).isEqualTo("hasAuthority('ROLE_PERSON')");
        } else {
            assertThat(classBarrier).isNull();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("allRows")
    @DisplayName("Authz off or shadow: each role is allowed exactly when the endpoint accepted it before")
    void legacyRolesGiveTheOldAccess(Row row) {
        GatewayLegacyAuthorization legacy = new GatewayLegacyAuthorization();
        String[] roles = effective(handler(row)).legacyRoles();

        for (String role : PERSON_ROLES) {
            SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    "10000000-0000-4000-8000-000000000001", null, Set.of(new SimpleGrantedAuthority("ROLE_" + role))));

            assertThat(legacy.allowed(new AuthzIdentity(null, null, Set.of(), false, true, null, null, null), roles))
                    .as("%s as %s", row, role).isEqualTo(row.roles().contains(role));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("allRows")
    @DisplayName("Authz on: the base packs holding the code open the endpoint for the same roles")
    void packsGiveTheOldAccess(Row row) {
        Set<String> holders = HOLDERS.getOrDefault(row.code(), Set.of(PROFESSOR));
        Set<String> extras = SERVICE_GATED_EXTRAS.getOrDefault(row.code(), Set.of());

        for (String role : PERSON_ROLES) {
            boolean accepted = row.roles().contains(role);
            if (accepted) {
                assertThat(holders).as("%s must keep %s", row, role).contains(role);
            } else if (holders.contains(role)) {
                assertThat(extras).as("%s would widen to %s", row, role).contains(role);
            }
        }
    }

    @Test
    @DisplayName("The published code-review read stays open to the attempt owner: ownership, not a role")
    void ownerReadsAreNotRoleGuarded() throws Exception {
        Method published = CodeReviewController.class.getMethod("published", String.class, String.class,
                org.springframework.security.core.Authentication.class);

        assertThat(AnnotatedElementUtils.findMergedAnnotation(published, RequirePermission.class)).isNull();
    }
}
