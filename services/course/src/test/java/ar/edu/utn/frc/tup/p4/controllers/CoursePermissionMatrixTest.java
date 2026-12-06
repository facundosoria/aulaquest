package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Matrix assignments mirror the Course entries in the agreed base packs. */
class CoursePermissionMatrixTest {

    private static final UUID ORGANIZATION_ID = TestOrganization.ID;
    private static final Set<String> ROLES = Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN");
    private static final Set<String> COHORT_ALL = Set.of(
            "course.cohort.read", "course.content.read", "course.cohort-parameters.read",
            "course.content-repository.write", "course.section-settings.write");
    private static final Set<String> COURSE_ALL = Set.of(
            "course.attendances.read", "course.attendance.self", "course.attendance.write",
            "course.cohort-archive.write", "course.cohort-content.write", "course.cohort-management.write",
            "course.cohort-scope.read", "course.cohort-lifecycle.write", "course.cohort-creation.write",
            "course.cohort-git.read", "course.cohort-parameters.read", "course.cohort-professors.read",
            "course.cohort-summary.read", "course.cohort.configure", "course.cohort.read",
            "course.cohort.write", "course.content-audit.read", "course.content-repository.write",
            "course.content.read", "course.content.write", "course.course-base.read",
            "course.course-base.write", "course.effective-restrictions.read", "course.enrollment.self",
            "course.enrollment.write", "course.enrollments.read", "course.git-installation.write",
            "course.groups.write", "course.institution.read", "course.institution.write",
            "course.interactive-html.write", "course.invitations.read", "course.invitations.write",
            "course.memberships.replay", "course.professor-invitation.write", "course.progress.self",
            "course.section-availabilities.replay", "course.section-settings.write", "course.stats.read",
            "course.surveys.read", "course.surveys.resend", "course.surveys.respond", "course.surveys.write");
    private static final Map<String, Set<String>> PACKS = Map.of(
            "STUDENT", union(COHORT_ALL, Set.of(
                    "course.cohort.write", "course.cohort.configure", "course.enrollments.read",
                    "course.enrollment.self", "course.progress.self", "course.surveys.respond")),
            "PROFESSOR", union(COHORT_ALL, Set.of(
                    "course.cohort.configure", "course.cohort.write", "course.cohort-creation.write",
                    "course.cohort-git.read", "course.cohort-summary.read", "course.content.write",
                    "course.course-base.read", "course.effective-restrictions.read", "course.enrollment.write",
                    "course.enrollments.read", "course.git-installation.write", "course.groups.write",
                    "course.institution.read", "course.invitations.read", "course.invitations.write",
                    "course.surveys.read")),
            "GESTOR", union(COHORT_ALL, Set.of(
                    "course.cohort.configure", "course.cohort.write", "course.cohort-creation.write",
                    "course.cohort-git.read", "course.cohort-professors.read", "course.cohort-summary.read",
                    "course.content.write", "course.course-base.read", "course.course-base.write",
                    "course.effective-restrictions.read", "course.enrollment.write", "course.enrollments.read",
                    "course.groups.write", "course.git-installation.write", "course.institution.read",
                    "course.institution.write", "course.invitations.read", "course.invitations.write",
                    "course.professor-invitation.write", "course.stats.read", "course.surveys.read",
                    "course.surveys.write", "course.memberships.replay", "course.section-availabilities.replay",
                    "course.cohort-management.write", "course.cohort-lifecycle.write")),
            "ADMIN", COURSE_ALL);

    private static Set<String> union(Set<String> first, Set<String> second) {
        Set<String> all = new java.util.HashSet<>(first);
        all.addAll(second);
        return all;
    }

    private final Map<UUID, Set<String>> permissionsByUser = new HashMap<>();
    private final Map<String, UUID> usersByRole = new HashMap<>();
    private PermissionEvaluator evaluator;

    @BeforeEach
    void setUp() {
        PACKS.forEach((role, permissions) -> {
            UUID userId = UUID.randomUUID();
            usersByRole.put(role, userId);
            permissionsByUser.put(userId, permissions);
        });

        evaluator = newPermissionEvaluator(AuthzProperties.Mode.ON);
    }

    private PermissionEvaluator newPermissionEvaluator(AuthzProperties.Mode mode) {
        AuthzProperties properties = new AuthzProperties();
        properties.setMode(mode);
        properties.getCache().setTtl(Duration.ofMinutes(1));
        properties.getCache().setStaleGrace(Duration.ZERO);
        properties.getCache().setMaxEntries(16);
        PermissionSource source = userId -> new PermissionSnapshot(
                userId, ORGANIZATION_ID, 1L, permissionsByUser.getOrDefault(userId, Set.of()));
        PermissionCache cache = new PermissionCache(source, Clock.systemUTC(), properties.getCache());
        return new PermissionEvaluator(properties, cache, LegacyAuthorization.headerRoles(), new DecisionLogger());
    }

    @Test
    void coursePermissionAssignmentsMatchTheStudentProfessorManagerAndAdminMatrix() {
        assertEquals(COURSE_ALL, PACKS.get("ADMIN").stream()
                .filter(code -> code.startsWith("course.")).collect(java.util.stream.Collectors.toSet()));
        assertMatrix("course.cohort.read", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.cohort.write", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.cohort.configure", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.cohort-parameters.read", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.cohort-creation.write", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.cohort-professors.read", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.cohort-git.read", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.cohort-summary.read", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.content-repository.write", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.section-settings.write", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.effective-restrictions.read", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.content-audit.read", Set.of("ADMIN"));
        assertMatrix("course.enrollments.read", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.enrollment.self", Set.of("STUDENT", "ADMIN"));
        // ADMIN intentionally receives the complete Course service pack, including student self-service operations.
        assertMatrix("course.enrollment.write", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.content.read", Set.of("STUDENT", "PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.content.write", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.course-base.read", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.course-base.write", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.groups.write", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.institution.write", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.progress.self", Set.of("STUDENT", "ADMIN"));
        assertMatrix("course.stats.read", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.surveys.read", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.surveys.write", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.surveys.respond", Set.of("STUDENT", "ADMIN"));
        assertMatrix("course.surveys.resend", Set.of("ADMIN"));
        assertMatrix("course.memberships.replay", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.professor-invitation.write", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.git-installation.write", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.institution.read", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.invitations.read", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.invitations.write", Set.of("PROFESSOR", "GESTOR", "ADMIN"));
        assertMatrix("course.section-availabilities.replay", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.cohort-scope.read", Set.of("ADMIN"));
        assertMatrix("course.cohort-management.write", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.cohort-content.write", Set.of("ADMIN"));
        assertMatrix("course.cohort-lifecycle.write", Set.of("GESTOR", "ADMIN"));
        assertMatrix("course.cohort-archive.write", Set.of("ADMIN"));
    }

    @Test
    void adminGlobalContentRequiresTheNewPermissionWhenAuthorizationIsOn() {
        AuthzIdentity admin = identity("ADMIN");
        PermissionEvaluator off = newPermissionEvaluator(AuthzProperties.Mode.OFF);
        PermissionEvaluator shadow = newPermissionEvaluator(AuthzProperties.Mode.SHADOW);
        PermissionEvaluator on = newPermissionEvaluator(AuthzProperties.Mode.ON);
        permissionsByUser.put(admin.userId(), Set.of());

        assertDoesNotThrow(() -> off.require(
                admin, "course.cohort-content.write", new String[0], false));
        assertDoesNotThrow(() -> shadow.require(admin, "course.cohort-content.write", new String[0], false));
        assertThrows(PermissionDeniedException.class,
                () -> on.require(admin, "course.cohort-content.write", new String[0], false));
    }

    @Test
    void gestorKeepsCrossCohortManagementAndLifecycleButNotGlobalContent() {
        PermissionEvaluator on = newPermissionEvaluator(AuthzProperties.Mode.ON);
        AuthzIdentity gestor = identity("GESTOR");

        assertDoesNotThrow(() -> on.require(gestor, "course.cohort-management.write", new String[] {"GESTOR"}, false));
        assertDoesNotThrow(() -> on.require(gestor, "course.cohort-lifecycle.write", new String[] {"GESTOR"}, false));
        assertThrows(PermissionDeniedException.class,
                () -> on.require(gestor, "course.cohort-content.write", new String[0], false));
    }

    @Test
    void personEndpointsUseTheMatrixCodesAndTheDevelopRoleSetOfEachRoute() throws Exception {
        assertPermission(CourseCohortsApiController.class, "getCourseCohortById", "course.cohort.read");
        RequirePermission createCohort = assertPermission(
                CourseCohortsApiController.class, "createCourseCohort", "course.cohort-creation.write");
        assertArrayEquals(new String[] {"GESTOR", "PROFESSOR"}, createCohort.legacyRoles());
        assertPermission(CourseCohortsApiController.class, "updateCourseCohort", "course.cohort.write");
        RequirePermission professors = assertPermission(
                CourseCohortsApiController.class, "getCourseCohortProfessors", "course.cohort-professors.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR"}, professors.legacyRoles());
        RequirePermission gitConfig = assertPermission(
                CourseCohortsApiController.class, "getCourseCohortGitConfig", "course.cohort-git.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR"}, gitConfig.legacyRoles());
        RequirePermission parameters = assertPermission(CourseCohortParameterConfigurationController.class,
                "getCourseCohortParameterConfiguration", "course.cohort-parameters.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"}, parameters.legacyRoles());
        RequirePermission putParameters = assertPermission(CourseCohortParameterConfigurationController.class,
                "putCourseCohortParameterConfiguration", "course.cohort.configure");
        assertArrayEquals(new String[] {"GESTOR", "PROFESSOR", "STUDENT"}, putParameters.legacyRoles());
        // Streak settings (issue #244): cohort configuration, members and the platform ADMIN read them.
        RequirePermission streakSettings = assertPermission(CourseCohortStreakSettingsController.class,
                "getCourseCohortStreakSettings", "course.cohort.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"}, streakSettings.legacyRoles());
        RequirePermission putStreakSettings = assertPermission(CourseCohortStreakSettingsController.class,
                "putCourseCohortStreakSettings", "course.cohort.write");
        assertArrayEquals(new String[] {"GESTOR", "PROFESSOR"}, putStreakSettings.legacyRoles());
        assertPermission(CourseCohortsApiController.class, "createCourseCohortGroup", "course.groups.write");

        assertPermission(EnrollmentsApiController.class, "listCohortEnrollments", "course.enrollments.read");
        assertPermission(EnrollmentsApiController.class, "createEnrollment", "course.enrollment.self");
        assertPermission(EnrollmentsApiController.class, "approveEnrollmentException", "course.enrollment.write");
        assertPermission(StudentTemplatesApiController.class, "listCourseCohortStudents", "course.enrollments.read");
        assertPermission(StudentTemplatesApiController.class, "downloadStudentTemplate", "course.enrollments.read");
        assertPermission(StudentTemplatesApiController.class, "uploadStudentTemplate", "course.enrollment.write");

        RequirePermission cohortContents = assertPermission(
                CourseContentsApiController.class, "listCohortContents", "course.content.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"},
                cohortContents.legacyRoles());
        assertPermission(CourseContentsApiController.class, "createCourseContent", "course.content.write");
        assertPermission(CourseContentsApiController.class, "getCourseContentRepositoryTree", "course.content.read");
        assertPermission(CourseContentsApiController.class, "getCourseContentRepositoryFile", "course.content.read");
        assertPermission(CourseContentsApiController.class, "refreshCourseContentRepository", "course.content-repository.write");
        assertPermission(CourseContentsApiController.class, "previewCourseContentRepository", "course.content.write");
        assertPermission(CourseContentsApiController.class,
                "getCourseContentRepositorySelection", "course.content.write");
        assertPermission(CourseContentsApiController.class,
                "updateCourseContentRepositorySelection", "course.content.write");
        assertPermission(CourseActivitiesApiController.class, "listSectionActivities", "course.content.read");
        RequirePermission materialBatch = assertPermission(
                CourseActivitiesApiController.class, "listCohortMaterialBatch", "course.content-audit.read");
        assertArrayEquals(new String[] {"ADMIN"}, materialBatch.legacyRoles());
        RequirePermission activityRestrictions = assertPermission(
                CourseSectionsApiController.class, "getActivityRestrictions", "course.content-audit.read");
        assertArrayEquals(new String[] {"ADMIN"}, activityRestrictions.legacyRoles());
        RequirePermission cohortRestrictions = assertPermission(
                CourseSectionsApiController.class, "getCohortRestrictions", "course.content.read");
        assertArrayEquals(new String[] {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"}, cohortRestrictions.legacyRoles());
        RequirePermission settings = assertPermission(
                CourseSectionsApiController.class, "patchSectionSettings", "course.section-settings.write");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"}, settings.legacyRoles());
        RequirePermission effective = assertPermission(CourseSectionsApiController.class,
                "getEffectiveSectionRestrictions", "course.effective-restrictions.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR"}, effective.legacyRoles());
        RequirePermission createSection = assertPermission(
                CourseSectionsApiController.class, "createSection", "course.content.write");
        assertArrayEquals(new String[] {"GESTOR", "PROFESSOR"}, createSection.legacyRoles());
        RequirePermission readSection = assertPermission(
                CourseSectionsApiController.class, "getSectionById", "course.content.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"}, readSection.legacyRoles());
        RequirePermission createContent = assertPermission(
                CourseContentsApiController.class, "createCourseContent", "course.content.write");
        assertArrayEquals(new String[] {"GESTOR", "PROFESSOR"}, createContent.legacyRoles());
        RequirePermission createQuiz = assertPermission(
                CourseActivitiesApiController.class, "createQuizActivity", "course.content.write");
        assertArrayEquals(new String[] {"GESTOR", "PROFESSOR"}, createQuiz.legacyRoles());
        assertPermission(CourseSectionsApiController.class, "completeMySection", "course.progress.self");
        assertPermission(CourseBasesApiController.class, "getCourseBaseById", "course.course-base.read");
        assertPermission(CourseBasesApiController.class, "createCourseBase", "course.course-base.write");
    }

    @Test
    void theContentsScopeIsDeclaredOnlyOnTheCohortContentsListAndNeverAtClassLevel() throws Exception {
        RequirePermission classPermission = CourseContentsApiController.class.getAnnotation(RequirePermission.class);
        if (classPermission != null) {
            assertEquals(0, classPermission.serviceScopes().length,
                    "a class-level @RequirePermission must not declare service scopes");
        }
        PreAuthorize classGate = CourseContentsApiController.class.getAnnotation(PreAuthorize.class);
        if (classGate != null) {
            assertFalse(classGate.value().contains("'MS'"),
                    "a class-level @PreAuthorize must not open MS (C4-A)");
        }

        for (var method : CourseContentsApiController.class.getDeclaredMethods()) {
            RequirePermission permission = method.getAnnotation(RequirePermission.class);
            if (permission != null) {
                if ("listCohortContents".equals(method.getName())) {
                    assertArrayEquals(new String[] {"course.contents.read"}, permission.serviceScopes());
                } else {
                    assertEquals(0, permission.serviceScopes().length,
                            method.getName() + " must stay closed to service principals");
                }
            }
            PreAuthorize gate = method.getAnnotation(PreAuthorize.class);
            if (gate != null && !"listCohortContents".equals(method.getName())) {
                assertFalse(gate.value().contains("'MS'"),
                        method.getName() + " must stay closed to MS");
            }
        }
    }

    @Test
    void theDashboardSummariesKeepTheRolesDevelopRequiredWithoutTheStudent() throws Exception {
        RequirePermission cohort = assertPermission(
                CohortSummaryApiController.class, "getCohortSummary", "course.cohort-summary.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR"}, cohort.legacyRoles());
        RequirePermission organization = assertPermission(
                CohortSummaryApiController.class, "getGlobalCohortSummary", "course.stats.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR"}, organization.legacyRoles());
        assertThrows(PermissionDeniedException.class, () -> evaluator.require(
                identity("PROFESSOR"), "course.stats.read", new String[] {"PROFESSOR"}, false));
        assertThrows(PermissionDeniedException.class, () -> evaluator.require(
                identity("STUDENT"), "course.cohort-summary.read", new String[] {"STUDENT"}, false));
        assertDoesNotThrow(() -> evaluator.require(
                identity("PROFESSOR"), "course.cohort-summary.read", new String[] {"PROFESSOR"}, false));
    }

    @Test
    void theStudentRosterUsesTheParticipantsPermissionAndIsNotOpenToServiceTokens() throws Exception {
        RequirePermission roster = assertPermission(
                CohortRosterApiController.class, "getCohortRoster", "course.cohort.read");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR", "PROFESSOR"}, roster.legacyRoles());
        assertEquals(0, roster.serviceScopes().length);
    }

    @Test
    void studentsCannotAuthorContentButAdminsAndStudentsReadIt() {
        assertThrows(PermissionDeniedException.class, () -> evaluator.require(
                identity("STUDENT"), "course.content.write", new String[] {"GESTOR", "PROFESSOR"}, false));
        assertDoesNotThrow(() -> evaluator.require(
                identity("ADMIN"), "course.content.write", new String[] {"GESTOR", "PROFESSOR"}, false));
        assertDoesNotThrow(() -> evaluator.require(
                identity("ADMIN"), "course.content.read", new String[] {"ADMIN"}, false));
        assertDoesNotThrow(() -> evaluator.require(
                identity("STUDENT"), "course.content.read", new String[] {"STUDENT"}, false));
        assertThrows(PermissionDeniedException.class, () -> evaluator.require(
                identity("STUDENT"), "course.cohort-creation.write", new String[] {"GESTOR", "PROFESSOR"}, false));
        assertDoesNotThrow(() -> evaluator.require(
                identity("ADMIN"), "course.cohort-creation.write", new String[] {"GESTOR", "PROFESSOR"}, false));
    }

    @Test
    void theSurveyInvitationInstitutionAndGitInstallationEndpointsUseTheirCodes() throws Exception {
        assertPermission(CohortSurveysApiController.class, "getSurveyForm", "course.surveys.respond");
        assertPermission(CohortSurveysApiController.class, "submitSurveyResponses", "course.surveys.respond");
        assertPermission(StudentSurveysApiController.class, "getPendingSurveys", "course.surveys.respond");
        assertPermission(CohortSurveysApiController.class, "closeCohortSurvey", "course.surveys.write");
        assertPermission(CohortSurveysApiController.class, "assignSurveyTemplateToCohort", "course.surveys.write");
        assertPermission(CohortSurveysApiController.class, "getGeneralSurveyAnalytics", "course.surveys.read");
        assertPermission(CohortSurveysApiController.class, "getProfessorSurveyAnalytics", "course.surveys.read");
        assertPermission(CohortSurveysApiController.class, "getSurveyComments", "course.surveys.read");
        assertPermission(SurveyTemplatesApiController.class, "listSurveyTemplates", "course.surveys.read");
        assertPermission(SurveyTemplatesApiController.class, "getSurveyTemplateById", "course.surveys.read");
        for (String method : new String[] {"createSurveyTemplate", "cloneSurveyTemplate", "updateSurveyTemplate",
            "deleteSurveyTemplate", "addTemplateSection", "updateTemplateSection", "deleteTemplateSection",
            "addTemplateQuestion", "updateTemplateQuestion", "deleteTemplateQuestion"}) {
            assertPermission(SurveyTemplatesApiController.class, method, "course.surveys.write");
        }
        assertPermission(InstitutionsApiController.class, "getInstitutionByName", "course.institution.read");
        assertPermission(InvitationsApiController.class, "getInvitationSummary", "course.invitations.read");
        assertPermission(InvitationsApiController.class, "getInvitationReport", "course.invitations.read");
        assertPermission(InvitationsApiController.class, "downloadInvitationReport", "course.invitations.read");
        assertPermission(InvitationsApiController.class, "sendPendingInvitations", "course.invitations.write");
        assertPermission(InvitationsApiController.class, "resendInvitations", "course.invitations.write");
        assertPermission(CourseCohortsApiController.class, "inviteProfessorToCohort",
                "course.professor-invitation.write");
        assertPermission(CourseCohortsApiController.class, "startCourseCohortGitInstallation",
                "course.git-installation.write");
    }

    @Test
    void theSurveySummaryResendUsesItsAdminOnlyPermission() throws Exception {
        var method = java.util.Arrays.stream(CohortSurveysApiController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals("resendCohortSurveySummary"))
                .findFirst().orElseThrow();
        assertEquals("course.surveys.resend", method.getAnnotation(RequirePermission.class).value());
        assertArrayEquals(new String[] {"ADMIN"}, method.getAnnotation(RequirePermission.class).legacyRoles());
        assertDoesNotThrow(() -> evaluator.require(identity("ADMIN"), "course.surveys.resend",
                new String[] {"ADMIN"}, false));
        assertThrows(PermissionDeniedException.class, () -> evaluator.require(identity("GESTOR"),
                "course.surveys.resend", new String[] {"ADMIN"}, false));
    }

    @Test
    void membershipReplayKeepsItsLegacyRoleButAdminPackCarriesTheOperationPermission() throws Exception {
        var method = java.util.Arrays.stream(CourseCohortsApiController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals("replayActiveCourseMemberships"))
                .findFirst().orElseThrow();
        assertEquals("course.memberships.replay", method.getAnnotation(RequirePermission.class).value());
        assertArrayEquals(new String[] {"GESTOR"}, method.getAnnotation(RequirePermission.class).legacyRoles());
        assertDoesNotThrow(() -> evaluator.require(identity("GESTOR"), "course.memberships.replay",
                new String[] {"GESTOR"}, false));
        assertDoesNotThrow(() -> evaluator.require(identity("ADMIN"),
                "course.memberships.replay", new String[] {"GESTOR"}, false));
    }

    @Test
    void sectionAvailabilityReplayKeepsAdminAndGestorLegacyAccess() throws Exception {
        RequirePermission permission = assertPermission(
                SectionAvailabilityReplayController.class, "replay", "course.section-availabilities.replay");
        assertArrayEquals(new String[] {"ADMIN", "GESTOR"}, permission.legacyRoles());
    }

    @Test
    void adminSelfServicePermissionsAreAnIntentionalPartOfTheFullCoursePack() {
        assertEquals(COURSE_ALL, PACKS.get("ADMIN"));
        for (String permission : Set.of("course.enrollment.self", "course.progress.self",
                "course.surveys.respond", "course.attendance.self")) {
            assertDoesNotThrow(() -> evaluator.require(identity("ADMIN"), permission,
                    new String[] {"ADMIN"}, false), "ADMIN intentionally has " + permission);
        }
    }

    @Test
    void theAttendanceRankingIsReadWithTheCohortPermissionSoTheStudentPackReachesIt() throws Exception {
        assertPermission(AttendanceRankingApiController.class, "getAttendanceRanking", "course.cohort.read");
        assertDoesNotThrow(() -> evaluator.require(
                identity("STUDENT"), "course.cohort.read", new String[] {"STUDENT"}, false));
    }

    private void assertMatrix(String permission, Set<String> allowedRoles) {
        for (String role : ROLES) {
            AuthzIdentity identity = identity(role);
            if (allowedRoles.contains(role)) {
                assertDoesNotThrow(() -> evaluator.require(identity, permission, new String[] {role}, false),
                        role + " should have " + permission);
            } else {
                assertThrows(PermissionDeniedException.class,
                        () -> evaluator.require(identity, permission, new String[] {role}, false),
                        role + " should not have " + permission);
            }
        }
    }

    private AuthzIdentity identity(String role) {
        return new AuthzIdentity(usersByRole.get(role), ORGANIZATION_ID, Set.of(role),
                false, true, null, null, null);
    }

    private RequirePermission assertPermission(Class<?> controller, String methodName, String expectedCode)
            throws NoSuchMethodException {
        var method = java.util.Arrays.stream(controller.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException(controller.getSimpleName() + "." + methodName));
        RequirePermission permission = method.getAnnotation(RequirePermission.class);
        if (permission == null) {
            throw new AssertionError(controller.getSimpleName() + "." + methodName + " has no @RequirePermission");
        }
        assertEquals(expectedCode, permission.value(), controller.getSimpleName() + "." + methodName);
        return permission;
    }
}
