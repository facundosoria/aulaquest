package ar.edu.utn.frc.tup.p4.community.cohorts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Tests the cohort community contract (HU-C1.1) against PostgreSQL and the
 * real HTTP filters: auto-provisioning on first visit, the /me role view and
 * the access rules of the D8 matrix.
 */
class CohortCommunityEndpointIT extends AbstractIntegrationTest {

    private static final String PROBLEM = "https://tpi.utn.frc/errors/";

    private final UUID userId = UUID.randomUUID();
    private final UUID courseBaseId = UUID.randomUUID();
    private UUID cohortId;

    @BeforeEach
    void prepareCohort() {
        cohortId = UUID.randomUUID();
        when(courseClient.getCohort(eq(cohortId), any()))
                .thenReturn(new CourseClient.CourseCohort(courseBaseId, "Comunidad Algoritmos 2026", "ACTIVE"));
    }

    // ---- GET /cohorts/{cohortId} ----

    @Test
    void memberGetsAnAlreadyProvisionedCommunityWithoutProvisioningItAgain() throws Exception {
        seedCommunity();
        memberAs("STUDENT");

        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.course_base_id").value(courseBaseId.toString()))
                .andExpect(jsonPath("$.name").value("Comunidad Algoritmos 2026"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.created_at").isNotEmpty())
                .andExpect(jsonPath("$.archived_at").doesNotExist());

        // Reading the color does go to the course client (cached there); provisioning must not.
        verify(courseClient, never()).getCohort(any(), any());
    }

    @Test
    void communityCarriesTheColorTheTeacherChoseForTheCohort() throws Exception {
        seedCommunity();
        memberAs("STUDENT");
        when(courseClient.getCohortColor(cohortId, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(Optional.of("#3A86FF"));

        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_color").value("#3A86FF"));
    }

    @Test
    void communityOmitsTheColorWhenTheCohortHasNone() throws Exception {
        seedCommunity();
        memberAs("STUDENT");
        when(courseClient.getCohortColor(cohortId, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_color").doesNotExist());
    }

    @Test
    void firstVisitWhenCourseDoesNotReportTheOwnerPersistsTheCommunityWithTheRequestedOrganization()
            throws Exception {
        memberAs("STUDENT");

        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT organization_id FROM cohort_communities WHERE cohort_id = ?",
                UUID.class, cohortId)).isEqualTo(TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    void firstVisitWhenCourseAnswersNotFoundForTheOrganizationIsNotFoundAndPersistsNothing() throws Exception {
        memberAs("STUDENT");
        doThrow(CommunityException.notFound("La cohorte " + cohortId + " no existe"))
                .when(courseClient).getCohort(eq(cohortId), eq(TestOrganizations.ORGANIZATION_ID));

        expectProblem(mvc.perform(communityAs("STUDENT")), 404, "not-found");
        assertThat(countCommunities()).isZero();
    }

    @Test
    void firstVisitWhenCourseReportsAnotherOwnerIsNotFoundAndPersistsNothing() throws Exception {
        memberAs("STUDENT");
        when(courseClient.getCohort(eq(cohortId), any())).thenReturn(new CourseClient.CourseCohort(
                courseBaseId, "Comunidad Ajena", "ACTIVE", UUID.randomUUID()));

        expectProblem(mvc.perform(communityAs("STUDENT")), 404, "not-found");
        assertThat(countCommunities()).isZero();
    }

    @Test
    void firstVisitWhenCourseReportsTheSameOwnerProvisionsTheCommunity() throws Exception {
        memberAs("STUDENT");
        when(courseClient.getCohort(eq(cohortId), any())).thenReturn(new CourseClient.CourseCohort(
                courseBaseId, "Comunidad Propia", "ACTIVE", TestOrganizations.ORGANIZATION_ID));

        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Comunidad Propia"));
        assertThat(countCommunities()).isEqualTo(1);
    }

    @Test
    void firstVisitProvisionsTheCommunityWithStatusActive() throws Exception {
        memberAs("STUDENT");

        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Comunidad Algoritmos 2026"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.created_at").isNotEmpty())
                .andExpect(jsonPath("$.archived_at").doesNotExist());

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT cohort_id, course_base_id, name, status FROM cohort_communities WHERE cohort_id = ?",
                cohortId);
        assertThat(row).containsEntry("cohort_id", cohortId)
                .containsEntry("course_base_id", courseBaseId)
                .containsEntry("name", "Comunidad Algoritmos 2026")
                .containsEntry("status", "ACTIVE");
        verify(courseClient, times(1)).getCohort(eq(cohortId), any());
    }

    @Test
    void firstVisitWhenCourseOmitsTheNameProvisionsWithTheFallbackName() throws Exception {
        when(courseClient.getCohort(eq(cohortId), any()))
                .thenReturn(new CourseClient.CourseCohort(courseBaseId, null, "ACTIVE"));
        memberAs("STUDENT");

        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Comunidad de la cohorte"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertThat(jdbc.queryForObject(
                "SELECT name FROM cohort_communities WHERE cohort_id = ?", String.class, cohortId))
                .isEqualTo("Comunidad de la cohorte");
    }

    @Test
    void concurrentFirstVisitsOfCommunityMeAndForumsProvisionASingleCommunityWithoutServerErrors()
            throws Exception {
        // The frontend fires these three calls in parallel on a cohort nobody visited yet.
        when(courseClient.getCohort(eq(cohortId), any())).thenAnswer(invocation -> {
            TimeUnit.MILLISECONDS.sleep(150);
            return new CourseClient.CourseCohort(courseBaseId, null, "ACTIVE");
        });
        memberAs("STUDENT");
        final List<String> paths = List.of(communityPath(), mePath(), communityPath() + "/forums");

        final ExecutorService executor = Executors.newFixedThreadPool(paths.size());
        try {
            final List<Callable<Integer>> calls = paths.stream()
                    .map(path -> (Callable<Integer>) () -> mvc.perform(
                            get(path).with(IdentityRequests.asUser(userId, "STUDENT")))
                            .andReturn().getResponse().getStatus())
                    .toList();
            for (final Future<Integer> call : executor.invokeAll(calls, 30, TimeUnit.SECONDS)) {
                assertThat(call.get()).isEqualTo(200);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(countCommunities()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT name FROM cohort_communities WHERE cohort_id = ?",
                String.class, cohortId)).isEqualTo("Comunidad de la cohorte");
    }

    @Test
    void firstVisitWithArchivedStatusProvisionsReadOnlyWithArchivedAt() throws Exception {
        final UUID archivedCohortId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(archivedCohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(courseClient.getCohort(eq(archivedCohortId), any())).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, "Comunidad Archivada", "ARCHIVED", TestOrganizations.ORGANIZATION_ID));

        mvc.perform(get("/api/community/cohorts/{id}", archivedCohortId)
                .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ_ONLY"))
                .andExpect(jsonPath("$.archived_at").isNotEmpty());

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, archived_at FROM cohort_communities WHERE cohort_id = ?",
                archivedCohortId);
        assertThat(row).containsEntry("status", "READ_ONLY");
        assertThat(row.get("archived_at")).isNotNull();
    }

    @Test
    void firstVisitWithReadOnlyStatusProvisionsReadOnlyWithNullArchivedAt() throws Exception {
        final UUID roCohortId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(roCohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(courseClient.getCohort(eq(roCohortId), any())).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, "Comunidad Solo Lectura", "READ_ONLY", TestOrganizations.ORGANIZATION_ID));

        mvc.perform(get("/api/community/cohorts/{id}", roCohortId)
                .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ_ONLY"))
                .andExpect(jsonPath("$.archived_at").doesNotExist());

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, archived_at FROM cohort_communities WHERE cohort_id = ?",
                roCohortId);
        assertThat(row).containsEntry("status", "READ_ONLY");
        assertThat(row.get("archived_at")).isNull();
    }

    @Test
    void firstVisitWithLowerCaseActiveProvisionsActive() throws Exception {
        final UUID activeCohortId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(activeCohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(courseClient.getCohort(eq(activeCohortId), any())).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, "Comunidad Activa", "active", TestOrganizations.ORGANIZATION_ID));

        mvc.perform(get("/api/community/cohorts/{id}", activeCohortId)
                .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.archived_at").doesNotExist());

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, archived_at FROM cohort_communities WHERE cohort_id = ?",
                activeCohortId);
        assertThat(row).containsEntry("status", "ACTIVE");
        assertThat(row.get("archived_at")).isNull();
    }

    @Test
    void firstVisitWithNullStatusProvisionsActive() throws Exception {
        final UUID nullStatusCohortId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(nullStatusCohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(courseClient.getCohort(eq(nullStatusCohortId), any())).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, "Comunidad Sin Estado", null, TestOrganizations.ORGANIZATION_ID));

        mvc.perform(get("/api/community/cohorts/{id}", nullStatusCohortId)
                .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.archived_at").doesNotExist());

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, archived_at FROM cohort_communities WHERE cohort_id = ?",
                nullStatusCohortId);
        assertThat(row).containsEntry("status", "ACTIVE");
        assertThat(row.get("archived_at")).isNull();
    }

    @Test
    void secondVisitDoesNotProvisionAgain() throws Exception {
        memberAs("STUDENT");
        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk());
        mvc.perform(communityAs("STUDENT")).andExpect(status().isOk());
        assertThat(countCommunities()).isEqualTo(1);
    }

    @Test
    void nonMemberIsRejectedWithoutProvisioningAnything() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.empty());

        expectProblem(mvc.perform(communityAs("STUDENT")), 403, "access-denied")
                .andExpect(jsonPath("$.detail").value("No tenés acceso a esta comunidad"));
        assertThat(countCommunities()).isZero();
        verifyNoInteractions(courseClient);
    }

    @Test
    void cohortUnknownToCourseIsNotFound() throws Exception {
        final UUID missing = UUID.randomUUID();
        when(cohortMembershipPort.findRole(missing, userId)).thenReturn(Optional.of("STUDENT"));
        doThrow(CommunityException.notFound("La cohorte " + missing + " no existe"))
                .when(courseClient).getCohort(eq(missing), any());

        expectProblem(mvc.perform(get("/api/community/cohorts/{id}", missing)
                .with(IdentityRequests.asUser(userId))), 404, "not-found");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM cohort_communities WHERE cohort_id = ?", Integer.class, missing))
                .isZero();
    }

    @Test
    void courseOutagePropagatesAsServiceUnavailable() throws Exception {
        doThrow(CommunityException.serviceUnavailable("El servicio de cursos no esta disponible", 30))
                .when(courseClient).getCohort(eq(cohortId), any());
        memberAs("STUDENT");

        expectProblem(mvc.perform(communityAs("STUDENT")), 503, "service-unavailable")
                .andExpect(header().string("Retry-After", "30"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalAdminAndGestorAccessWithoutMembershipLookup(final String globalRole) throws Exception {
        seedCommunity();

        mvc.perform(communityAs(globalRole)).andExpect(status().isOk());
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    void serviceCallersAreRejected() throws Exception {
        seedCommunity();
        expectProblem(mvc.perform(get(communityPath()).with(IdentityRequests.asService("course-service"))),
                403, "access-denied");
        verifyNoInteractions(courseClient);
    }

    @Test
    void unauthenticatedCallersAreRejected() throws Exception {
        seedCommunity();
        mvc.perform(get(communityPath())).andExpect(status().isUnauthorized());
        verifyNoInteractions(courseClient);
    }

    // ---- GET /cohorts/{cohortId}/me ----

    @ParameterizedTest(name = "role {0} reports cohort_role {1}")
    @CsvSource({
            "STUDENT,STUDENT,false",
            "PROFESSOR,PROFESSOR,false",
            "PROFESSOR_READ_ONLY,PROFESSOR_READ_ONLY,false",
            "GESTOR,GESTOR,false"
    })
    void meReportsTheWireRoleOfEveryCohortMember(final String cohortRole, final String wireRole,
            final boolean moderator) throws Exception {
        seedCommunity();
        memberAs(cohortRole);

        mvc.perform(meAs(cohortRole)).andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").value(userId.toString()))
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.cohort_role").value(wireRole))
                .andExpect(jsonPath("$.is_cohort_moderator").value(moderator))
                .andExpect(jsonPath("$.is_read_only").value(false));
    }

    @Test
    void studentModeratorReportsStudentRoleWithTheModerationFlag() throws Exception {
        seedCommunity();
        memberAs("STUDENT");
        assignModerator();

        mvc.perform(meAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("STUDENT"))
                .andExpect(jsonPath("$.is_cohort_moderator").value(true))
                .andExpect(jsonPath("$.permissions.can_edit_tags_and_titles").value(true))
                .andExpect(jsonPath("$.permissions.can_hide_content").value(true))
                .andExpect(jsonPath("$.permissions.can_assign_moderators").value(false));
    }

    @Test
    void studentGetsTheStudentMatrixOfTheD8Table() throws Exception {
        seedCommunity();
        memberAs("STUDENT");

        mvc.perform(meAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.can_create_posts").value(true))
                .andExpect(jsonPath("$.permissions.can_reply").value(true))
                .andExpect(jsonPath("$.permissions.can_vote").value(true))
                .andExpect(jsonPath("$.permissions.can_edit_tags_and_titles").value(false))
                .andExpect(jsonPath("$.permissions.can_close_questions").value(false))
                .andExpect(jsonPath("$.permissions.can_mark_duplicates").value(false))
                .andExpect(jsonPath("$.permissions.can_hide_content").value(false))
                .andExpect(jsonPath("$.permissions.can_manage_reports").value(false))
                .andExpect(jsonPath("$.permissions.can_validate_officially").value(false))
                .andExpect(jsonPath("$.permissions.can_lock_posts").value(false))
                .andExpect(jsonPath("$.permissions.can_feature_posts").value(false))
                .andExpect(jsonPath("$.permissions.can_assign_moderators").value(false))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(false))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(false));
    }

    @Test
    void readOnlyProfessorCanViewAuditButNeverModerate() throws Exception {
        seedCommunity();
        memberAs("PROFESSOR_READ_ONLY");

        mvc.perform(meAs("PROFESSOR_READ_ONLY")).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.can_create_posts").value(true))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(true))
                .andExpect(jsonPath("$.permissions.can_hide_content").value(false))
                .andExpect(jsonPath("$.permissions.can_assign_moderators").value(false))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(false));
    }

    @Test
    void professorGetsTheFullMatrix() throws Exception {
        seedCommunity();
        memberAs("PROFESSOR");

        mvc.perform(meAs("PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.can_create_forums").value(true))
                .andExpect(jsonPath("$.permissions.can_validate_officially").value(true))
                .andExpect(jsonPath("$.permissions.can_assign_moderators").value(true))
                .andExpect(jsonPath("$.permissions.can_view_audit").value(true));
    }

    @Test
    void archivedCommunityReportsReadOnlyInMe() throws Exception {
        seedCommunity();
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);
        memberAs("STUDENT");

        mvc.perform(meAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.is_read_only").value(true))
                .andExpect(jsonPath("$.cohort_role").value("STUDENT"));
    }

    @Test
    void meProvisionsTheCommunityOnFirstVisit() throws Exception {
        memberAs("STUDENT");

        mvc.perform(meAs("STUDENT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("STUDENT"));
        assertThat(countCommunities()).isEqualTo(1);
    }

    @Test
    void meOfNonMemberIsForbiddenAndProvisionsNothing() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.empty());

        expectProblem(mvc.perform(meAs("STUDENT")), 403, "access-denied")
                .andExpect(jsonPath("$.detail").value("No tenés acceso a esta comunidad"));
        assertThat(countCommunities()).isZero();
        verifyNoInteractions(courseClient);
    }

    @Test
    void meOfGlobalAdminSkipsMembershipLookup() throws Exception {
        seedCommunity();

        mvc.perform(meAs("ADMIN")).andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("ADMIN"))
                .andExpect(jsonPath("$.permissions.can_create_forums").value(true));
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    void meOfServiceCallerIsForbidden() throws Exception {
        seedCommunity();
        expectProblem(mvc.perform(get(mePath()).with(IdentityRequests.asService("course-service"))),
                403, "access-denied");
    }

    // ---- helpers ----

    private MockHttpServletRequestBuilder communityAs(final String globalRole) {
        return get(communityPath()).with(IdentityRequests.asUser(userId, globalRole));
    }

    private MockHttpServletRequestBuilder meAs(final String globalRole) {
        return get(mePath()).with(IdentityRequests.asUser(userId, globalRole));
    }

    private static ResultActions expectProblem(final ResultActions result, final int httpStatus,
            final String slug) throws Exception {
        return result.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.type").value(PROBLEM + slug));
    }

    private void memberAs(final String cohortRole) {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of(cohortRole));
    }

    private void assignModerator() {
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", cohortId, userId, UUID.randomUUID());
    }

    private void seedCommunity() {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, courseBaseId, "Comunidad Algoritmos 2026", TestOrganizations.ORGANIZATION_ID);
    }

    private int countCommunities() {
        return jdbc.queryForObject("SELECT count(*) FROM cohort_communities", Integer.class);
    }

    private String communityPath() {
        return "/api/community/cohorts/" + cohortId;
    }

    private String mePath() {
        return communityPath() + "/me";
    }
}
