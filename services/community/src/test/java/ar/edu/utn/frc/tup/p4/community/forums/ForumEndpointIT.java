package ar.edu.utn.frc.tup.p4.community.forums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.forums.services.ForumService;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Tests the forum contract (HU-C2.1) against PostgreSQL and the real HTTP filters. */
class ForumEndpointIT extends AbstractIntegrationTest {

    private static final String PROBLEM = "https://tpi.utn.frc/errors/";

    private final UUID userId = UUID.randomUUID();
    private UUID cohortId;

    @BeforeEach
    void seedCommunity() {
        cohortId = UUID.randomUUID();
        createCommunity(cohortId);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.empty());
    }

    // ---- create ----

    @Test
    void professorCreatesForumAndGetsThePersistedRepresentation() throws Exception {
        memberAs("PROFESSOR");
        create("{\"title\":\"Consultas generales\",\"description\":\"Dudas de cursado\",\"display_order\":3}",
                "PROFESSOR")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.title").value("Consultas generales"))
                .andExpect(jsonPath("$.description").value("Dudas de cursado"))
                .andExpect(jsonPath("$.display_order").value(3))
                .andExpect(jsonPath("$.is_official").value(true))
                .andExpect(jsonPath("$.is_archived").value(false))
                .andExpect(jsonPath("$.created_by_user_id").value(userId.toString()))
                .andExpect(jsonPath("$.created_at").isNotEmpty());

        assertThat(jdbc.queryForMap("SELECT cohort_id, title, description, display_order, is_official, "
                + "is_archived, created_by_user_id FROM forums"))
                .containsEntry("cohort_id", cohortId).containsEntry("title", "Consultas generales")
                .containsEntry("description", "Dudas de cursado").containsEntry("display_order", 3)
                .containsEntry("is_official", true).containsEntry("is_archived", false)
                .containsEntry("created_by_user_id", userId);
    }

    @Test
    void createDefaultsDisplayOrderToZeroAndStoresBlankDescriptionAsNull() throws Exception {
        memberAs("PROFESSOR");
        create("{\"title\":\"General\",\"description\":\"  \"}", "PROFESSOR")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.display_order").value(0))
                .andExpect(jsonPath("$.description").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT description FROM forums", String.class)).isNull();
    }

    @Test
    void createAcceptsTitlesOfOneAndOneHundredFiftyCharacters() throws Exception {
        memberAs("PROFESSOR");
        create(titleBody("x"), "PROFESSOR").andExpect(status().isCreated());
        create(titleBody("x".repeat(150)), "PROFESSOR").andExpect(status().isCreated());
        assertThat(count()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR"})
    void cohortTeachersCanCreate(final String cohortRole) throws Exception {
        memberAs(cohortRole);
        create(titleBody("General"), "STUDENT").andExpect(status().isCreated());
        assertThat(count()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalAdminAndGestorCreateWithoutMembershipLookup(final String globalRole) throws Exception {
        create(titleBody("General"), globalRole).andExpect(status().isCreated());
        assertThat(count()).isEqualTo(1);
        verifyNoInteractions(cohortMembershipPort);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR_READ_ONLY", "UNKNOWN"})
    void cohortRolesWithoutForumPermissionCannotCreate(final String cohortRole) throws Exception {
        memberAs(cohortRole);
        expectProblem(create(titleBody("General"), "STUDENT"), 403, "access-denied");
        assertThat(count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "PROFESSOR_READ_ONLY", "STUDENT"})
    void globalTeacherRoleWithoutCohortMembershipCannotCreate(final String globalRole) throws Exception {
        expectProblem(create(titleBody("General"), globalRole), 403, "access-denied");
        assertThat(count()).isZero();
    }

    @Test
    void createInReadOnlyCommunityIsConflict() throws Exception {
        memberAs("PROFESSOR");
        markReadOnly();
        expectProblem(create(titleBody("General"), "PROFESSOR"), 409, "community-read-only");
        assertThat(count()).isZero();
    }

    @Test
    void createInCohortWithoutCommunityRowIsNotFound() throws Exception {
        final UUID unprovisioned = UUID.randomUUID();
        expectProblem(mvc.perform(json(post("/api/community/cohorts/{id}/forums", unprovisioned),
                titleBody("General")).with(IdentityRequests.asUser(userId, "ADMIN"))), 404, "not-found");
        assertThat(count()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cohort_communities WHERE cohort_id = ?",
                Integer.class, unprovisioned)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}",
        "{\"title\":null}",
        "{\"title\":\"\"}",
        "{\"title\":\"   \"}",
        "{\"title\":\"\\u00a0\"}",
        "{\"title\":\"a\\u0000b\"}"
    })
    void createRejectsMissingBlankOrNulTitles(final String body) throws Exception {
        memberAs("PROFESSOR");
        expectProblem(create(body, "PROFESSOR"), 422, "validation-failed")
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        assertThat(count()).isZero();
    }

    @Test
    void createRejectsTitleOfOneHundredFiftyOneCharacters() throws Exception {
        memberAs("PROFESSOR");
        expectProblem(create(titleBody("x".repeat(151)), "PROFESSOR"), 422, "validation-failed")
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        assertThat(count()).isZero();
    }

    @Test
    void createRejectsNegativeDisplayOrderAndNulInDescription() throws Exception {
        memberAs("PROFESSOR");
        expectProblem(create("{\"title\":\"General\",\"display_order\":-1}", "PROFESSOR"),
                422, "validation-failed");
        expectProblem(create("{\"title\":\"General\",\"description\":\"a\\u0000b\"}", "PROFESSOR"),
                422, "validation-failed");
        assertThat(count()).isZero();
    }

    @Test
    void malformedOrWronglyTypedBodiesAreBadRequests() throws Exception {
        memberAs("PROFESSOR");
        final UUID forum = seedForum(cohortId, "General", 0, false);
        expectProblem(create("{\"title\":", "PROFESSOR"), 400, "bad-request");
        expectProblem(create("{\"title\":\"Other\",\"display_order\":\"first\"}", "PROFESSOR"), 400, "bad-request");
        expectProblem(update(forum, "{\"is_archived\":\"maybe\"}", "PROFESSOR"), 400, "bad-request");
        assertThat(row(forum)).containsEntry("is_archived", false);
        assertThat(count()).isEqualTo(1);
    }

    // ---- list ----

    @Test
    void listOrdersByDisplayOrderThenTitleIncludesArchivedAndIsolatesCohorts() throws Exception {
        // Ids and insertion order run opposite to the expected order, so neither
        // can stand in for the display_order and title sort keys.
        seedForum(fixedId(1), cohortId, "Alpha", 2, false, null);
        seedForum(fixedId(2), cohortId, "Zeta", 1, false, null);
        seedForum(fixedId(3), cohortId, "Beta", 1, true, null);
        seedForum(fixedId(4), cohortId, "Gamma", 0, false, null);
        final UUID otherCohort = UUID.randomUUID();
        createCommunity(otherCohort);
        seedForum(otherCohort, "Foreign", 0, false);
        memberAs("STUDENT");

        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].title").value("Gamma"))
                .andExpect(jsonPath("$[1].title").value("Beta"))
                .andExpect(jsonPath("$[1].is_archived").value(true))
                .andExpect(jsonPath("$[2].title").value("Zeta"))
                .andExpect(jsonPath("$[3].title").value("Alpha"))
                .andExpect(jsonPath("$[3].display_order").value(2));
    }

    @Test
    void listOfCommunityWithoutForumsIsEmptyArray() throws Exception {
        memberAs("STUDENT");
        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    void everyRecognizedCohortMemberCanList(final String cohortRole) throws Exception {
        memberAs(cohortRole);
        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalAdminAndGestorListWithoutMembershipLookup(final String globalRole) throws Exception {
        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, globalRole)))
                .andExpect(status().isOk());
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    void nonMemberAndUnrecognizedRoleCannotList() throws Exception {
        expectProblem(mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "PROFESSOR"))),
                403, "access-denied");
        memberAs("UNKNOWN");
        expectProblem(mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT"))),
                403, "access-denied");
    }

    @Test
    void listOfCohortWithoutCommunityRowProvisionsItForAMemberAndReturnsAnEmptyArray() throws Exception {
        final UUID fresh = UUID.randomUUID();
        when(cohortMembershipPort.findRole(fresh, userId)).thenReturn(Optional.of("STUDENT"));
        when(courseClient.getCohort(eq(fresh), any()))
                .thenReturn(new CourseClient.CourseCohort(UUID.randomUUID(), null, "ACTIVE", TestOrganizations.ORGANIZATION_ID));

        mvc.perform(get("/api/community/cohorts/{id}/forums", fresh)
                .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        assertThat(jdbc.queryForList("SELECT name FROM cohort_communities WHERE cohort_id = ?",
                String.class, fresh)).containsExactly("Comunidad de la cohorte");
    }

    @Test
    void listOfCohortWithoutCommunityRowByANonMemberIsForbiddenAndProvisionsNothing() throws Exception {
        final UUID fresh = UUID.randomUUID();
        expectProblem(mvc.perform(get("/api/community/cohorts/{id}/forums", fresh)
                .with(IdentityRequests.asUser(userId, "STUDENT"))), 403, "access-denied");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cohort_communities WHERE cohort_id = ?",
                Integer.class, fresh)).isZero();
        verifyNoInteractions(courseClient);
    }

    @Test
    void listOfCohortUnknownToCourseIsNotFound() throws Exception {
        final UUID missing = UUID.randomUUID();
        doThrow(CommunityException.notFound("La cohorte " + missing + " no existe"))
                .when(courseClient).getCohort(eq(missing), any());
        expectProblem(mvc.perform(get("/api/community/cohorts/{id}/forums", missing)
                .with(IdentityRequests.asUser(userId, "ADMIN"))), 404, "not-found");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cohort_communities WHERE cohort_id = ?",
                Integer.class, missing)).isZero();
    }

    @Test
    void readOnlyCommunityStillLists() throws Exception {
        seedForum(cohortId, "General", 0, false);
        markReadOnly();
        memberAs("PROFESSOR_READ_ONLY");
        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value("General"));
    }

    // ---- edit and archive ----

    @Test
    void patchChangesOnlyThePresentFields() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 4, false, "Original description");
        memberAs("PROFESSOR");

        update(forum, "{\"title\":\"Renamed\"}", "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(forum.toString()))
                .andExpect(jsonPath("$.title").value("Renamed"))
                .andExpect(jsonPath("$.description").value("Original description"))
                .andExpect(jsonPath("$.display_order").value(4))
                .andExpect(jsonPath("$.is_archived").value(false));

        update(forum, "{\"display_order\":7,\"description\":\"New description\"}", "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Renamed"))
                .andExpect(jsonPath("$.description").value("New description"))
                .andExpect(jsonPath("$.display_order").value(7));

        assertThat(row(forum)).containsEntry("title", "Renamed").containsEntry("description", "New description")
                .containsEntry("display_order", 7).containsEntry("is_archived", false)
                .containsEntry("created_by_user_id", userId);
    }

    @Test
    void patchWithoutFieldsOrWithNullsKeepsTheForum() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 4, false, "Kept");
        memberAs("PROFESSOR");
        update(forum, "{}", "PROFESSOR").andExpect(status().isOk());
        update(forum, "{\"title\":null,\"description\":null,\"display_order\":null,\"is_archived\":null}",
                "PROFESSOR").andExpect(status().isOk()).andExpect(jsonPath("$.title").value("General"));
        assertThat(row(forum)).containsEntry("title", "General").containsEntry("description", "Kept")
                .containsEntry("display_order", 4).containsEntry("is_archived", false);
    }

    @Test
    void patchBlankDescriptionClearsIt() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false, "To be removed");
        memberAs("PROFESSOR");
        update(forum, "{\"description\":\"\"}", "PROFESSOR")
                .andExpect(status().isOk()).andExpect(jsonPath("$.description").doesNotExist());
        assertThat(row(forum).get("description")).isNull();
    }

    @Test
    void patchArchivesAndRestoresAForum() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs("PROFESSOR");

        update(forum, "{\"is_archived\":true}", "PROFESSOR")
                .andExpect(status().isOk()).andExpect(jsonPath("$.is_archived").value(true));
        assertThat(row(forum)).containsEntry("is_archived", true);
        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(jsonPath("$[0].is_archived").value(true));

        update(forum, "{\"is_archived\":false}", "PROFESSOR")
                .andExpect(status().isOk()).andExpect(jsonPath("$.is_archived").value(false));
        assertThat(row(forum)).containsEntry("is_archived", false).containsEntry("title", "General");
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR_READ_ONLY"})
    void studentAndReadOnlyProfessorCannotEditOrArchive(final String cohortRole) throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs(cohortRole);
        expectProblem(update(forum, "{\"title\":\"Hijacked\",\"is_archived\":true}", "STUDENT"),
                403, "access-denied");
        assertThat(row(forum)).containsEntry("title", "General").containsEntry("is_archived", false);
    }

    @Test
    void currentStudentModeratorListsButCannotCreateOrEditForums() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs("STUDENT");
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", cohortId, userId, UUID.randomUUID());
        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk());
        expectProblem(create(titleBody("Moderated"), "STUDENT"), 403, "access-denied");
        expectProblem(update(forum, "{\"title\":\"Hijacked\"}", "STUDENT"), 403, "access-denied");
        assertThat(row(forum)).containsEntry("title", "General");
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void nonMemberCannotEditAForumOfAnotherCohort() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        expectProblem(update(forum, "{\"title\":\"Hijacked\"}", "PROFESSOR"), 403, "access-denied");
        assertThat(row(forum)).containsEntry("title", "General");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalAdminAndGestorEditWithoutMembershipLookup(final String globalRole) throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        update(forum, "{\"title\":\"Renamed\"}", globalRole).andExpect(status().isOk());
        assertThat(row(forum)).containsEntry("title", "Renamed");
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    void patchOfUnknownForumIsNotFoundBeforeAnyMembershipLookup() throws Exception {
        expectProblem(update(UUID.randomUUID(), "{\"title\":\"Renamed\"}", "PROFESSOR"), 404, "not-found");
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    void patchInReadOnlyCommunityIsConflictAndChangesNothing() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs("PROFESSOR");
        markReadOnly();
        expectProblem(update(forum, "{\"is_archived\":true}", "PROFESSOR"), 409, "community-read-only");
        assertThat(row(forum)).containsEntry("is_archived", false);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"title\":\"\"}",
        "{\"title\":\"  \"}",
        "{\"display_order\":-1}"
    })
    void patchRejectsInvalidPresentFields(final String body) throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs("PROFESSOR");
        expectProblem(update(forum, body, "PROFESSOR"), 422, "validation-failed");
        assertThat(row(forum)).containsEntry("title", "General").containsEntry("display_order", 0);
    }

    @Test
    void patchRejectsTitleOfOneHundredFiftyOneCharacters() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs("PROFESSOR");
        expectProblem(update(forum, titleBody("x".repeat(151)), "PROFESSOR"), 422, "validation-failed")
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        update(forum, titleBody("x".repeat(150)), "PROFESSOR").andExpect(status().isOk());
    }

    // ---- delete ----

    @Test
    void professorDeletesAnEmptyForumAndKeepsTheOthers() throws Exception {
        final UUID doomed = seedForum(cohortId, "Creado por error", 0, false);
        final UUID kept = seedForum(cohortId, "General", 1, false);
        memberAs("PROFESSOR");
        delete(doomed, "PROFESSOR").andExpect(status().isNoContent());
        assertThat(count()).isEqualTo(1);
        assertThat(row(kept)).containsEntry("title", "General");
    }

    @Test
    void archivedEmptyForumCanBeDeleted() throws Exception {
        final UUID forum = seedForum(cohortId, "Viejo", 0, true);
        memberAs("PROFESSOR");
        delete(forum, "PROFESSOR").andExpect(status().isNoContent());
        assertThat(count()).isZero();
    }

    @Test
    void forumWithPostsIsConflictAndNothingIsDeleted() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        seedPost(forum, "OPEN", false);
        memberAs("PROFESSOR");
        expectProblem(delete(forum, "PROFESSOR"), 409, "conflict");
        assertThat(count()).isEqualTo(1);
        assertThat(postCount()).isEqualTo(1);
    }

    @Test
    void forumWithAHiddenPostIsStillConflict() throws Exception {
        final UUID hidden = seedForum(cohortId, "Con oculta", 0, false);
        seedPost(hidden, "HIDDEN", false);
        memberAs("PROFESSOR");
        expectProblem(delete(hidden, "PROFESSOR"), 409, "conflict");
        assertThat(count()).isEqualTo(1);
        assertThat(postCount()).isEqualTo(1);
    }

    @Test
    void forumWithOnlySoftDeletedPostsIsDeletedAndKeepsThePosts() throws Exception {
        final UUID emptied = seedForum(cohortId, "Con borrada", 0, false);
        seedPost(emptied, "OPEN", true);
        memberAs("PROFESSOR");
        delete(emptied, "PROFESSOR").andExpect(status().isNoContent());
        assertThat(count()).isZero();
        assertThat(postCount()).isEqualTo(1);
    }

    @Test
    void deletedForumKeepsItsRowButLeavesEveryRead() throws Exception {
        final UUID doomed = seedForum(cohortId, "Creado por error", 0, false);
        final UUID kept = seedForum(cohortId, "General", 1, false);
        memberAs("PROFESSOR");
        delete(doomed, "PROFESSOR").andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM forums WHERE id = ?", Boolean.class,
                doomed)).isTrue();
        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(kept.toString()));
        expectProblem(update(doomed, titleBody("Revivido"), "PROFESSOR"), 404, "not-found");
        expectProblem(delete(doomed, "PROFESSOR"), 404, "not-found");
        expectProblem(mvc.perform(json(post("/api/community/forums/{id}/posts", doomed),
                "{\"title\":\"Pregunta en foro borrado\",\"content_markdown\":\"Contenido\","
                        + "\"post_type\":\"QUESTION\"}").with(IdentityRequests.asUser(userId, "PROFESSOR"))),
                404, "not-found");
        create(titleBody("General"), "PROFESSOR").andExpect(status().isCreated());
    }

    @Test
    void reorderLeavesDeletedForumsOut() throws Exception {
        final UUID doomed = seedForum(cohortId, "Creado por error", 0, false);
        final UUID first = seedForum(cohortId, "Uno", 1, false);
        final UUID second = seedForum(cohortId, "Dos", 2, false);
        memberAs("PROFESSOR");
        delete(doomed, "PROFESSOR").andExpect(status().isNoContent());

        reorder(List.of(second, first), "PROFESSOR").andExpect(status().isOk());
        expectProblem(reorder(List.of(second, first, doomed), "PROFESSOR"), 422, "validation-failed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalAdminAndGestorDeleteWithoutMembershipLookup(final String globalRole) throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        delete(forum, globalRole).andExpect(status().isNoContent());
        assertThat(count()).isZero();
        verifyNoInteractions(cohortMembershipPort);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR_READ_ONLY", "UNKNOWN"})
    void cohortRolesWithoutForumPermissionCannotDelete(final String cohortRole) throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs(cohortRole);
        expectProblem(delete(forum, "STUDENT"), 403, "access-denied");
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void deleteOfUnknownForumIsNotFound() throws Exception {
        memberAs("PROFESSOR");
        expectProblem(delete(UUID.randomUUID(), "PROFESSOR"), 404, "not-found");
    }

    @Test
    void deleteInReadOnlyCommunityIsConflictAndKeepsTheForum() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        memberAs("PROFESSOR");
        markReadOnly();
        expectProblem(delete(forum, "PROFESSOR"), 409, "community-read-only");
        assertThat(count()).isEqualTo(1);
    }

    // ---- reorder ----

    @Test
    void professorReordersTheForumsAndGetsThemInTheNewOrder() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        final UUID gamma = seedForum(cohortId, "Gamma", 2, false);
        memberAs("PROFESSOR");

        reorder(List.of(gamma, alpha, beta), "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value(gamma.toString()))
                .andExpect(jsonPath("$[0].display_order").value(0))
                .andExpect(jsonPath("$[1].id").value(alpha.toString()))
                .andExpect(jsonPath("$[1].display_order").value(1))
                .andExpect(jsonPath("$[2].id").value(beta.toString()))
                .andExpect(jsonPath("$[2].display_order").value(2));

        assertThat(orderOf(gamma)).isZero();
        assertThat(orderOf(alpha)).isEqualTo(1);
        assertThat(orderOf(beta)).isEqualTo(2);
    }

    @Test
    void reorderPersistsAndTheListEndpointReturnsTheNewOrder() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        memberAs("PROFESSOR");

        reorder(List.of(beta, alpha), "PROFESSOR").andExpect(status().isOk());

        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(beta.toString()))
                .andExpect(jsonPath("$[0].display_order").value(0))
                .andExpect(jsonPath("$[1].id").value(alpha.toString()))
                .andExpect(jsonPath("$[1].display_order").value(1));
    }

    @Test
    void reorderNormalizesGapsAndTiesToConsecutivePositions() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 5, false);
        final UUID beta = seedForum(cohortId, "Beta", 5, false);
        final UUID gamma = seedForum(cohortId, "Gamma", 40, false);
        memberAs("PROFESSOR");

        reorder(List.of(gamma, beta, alpha), "PROFESSOR").andExpect(status().isOk());

        assertThat(orderOf(gamma)).isZero();
        assertThat(orderOf(beta)).isEqualTo(1);
        assertThat(orderOf(alpha)).isEqualTo(2);
    }

    @Test
    void reorderIncludesArchivedForumsAndKeepsThemListed() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID archived = seedForum(cohortId, "Viejo", 1, true);
        final UUID gamma = seedForum(cohortId, "Gamma", 2, false);
        memberAs("PROFESSOR");

        reorder(List.of(archived, gamma, alpha), "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(archived.toString()))
                .andExpect(jsonPath("$[0].is_archived").value(true));

        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value(archived.toString()))
                .andExpect(jsonPath("$[0].is_archived").value(true))
                .andExpect(jsonPath("$[1].id").value(gamma.toString()))
                .andExpect(jsonPath("$[2].id").value(alpha.toString()));
        assertThat(row(archived)).containsEntry("is_archived", true).containsEntry("display_order", 0);
    }

    @Test
    void reorderChangesNothingButTheDisplayOrder() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false, "Alpha description");
        final UUID beta = seedForum(cohortId, "Beta", 1, true, null);
        memberAs("PROFESSOR");

        reorder(List.of(beta, alpha), "PROFESSOR").andExpect(status().isOk());

        assertThat(row(alpha)).containsEntry("title", "Alpha").containsEntry("description", "Alpha description")
                .containsEntry("is_archived", false).containsEntry("created_by_user_id", userId);
        assertThat(row(beta)).containsEntry("title", "Beta").containsEntry("is_archived", true);
    }

    @Test
    void reorderLeavesTheForumsOfOtherCohortsUntouched() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        final UUID otherCohort = UUID.randomUUID();
        createCommunity(otherCohort);
        final UUID foreign = seedForum(otherCohort, "Foreign", 9, false);
        memberAs("PROFESSOR");

        reorder(List.of(beta, alpha), "PROFESSOR").andExpect(status().isOk());

        assertThat(orderOf(foreign)).isEqualTo(9);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR"})
    void cohortTeachersCanReorder(final String cohortRole) throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        memberAs(cohortRole);
        reorder(List.of(beta, alpha), "STUDENT").andExpect(status().isOk());
        assertThat(orderOf(beta)).isZero();
        assertThat(orderOf(alpha)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalAdminAndGestorReorderWithoutMembershipLookup(final String globalRole) throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        reorder(List.of(beta, alpha), globalRole).andExpect(status().isOk());
        assertThat(orderOf(beta)).isZero();
        assertThat(orderOf(alpha)).isEqualTo(1);
        verifyNoInteractions(cohortMembershipPort);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR_READ_ONLY", "UNKNOWN"})
    void cohortRolesWithoutForumPermissionCannotReorder(final String cohortRole) throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        memberAs(cohortRole);
        expectProblem(reorder(List.of(beta, alpha), "STUDENT"), 403, "access-denied");
        assertThat(orderOf(alpha)).isZero();
        assertThat(orderOf(beta)).isEqualTo(1);
    }

    @Test
    void nonMemberCannotReorder() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        expectProblem(reorder(List.of(alpha), "PROFESSOR"), 403, "access-denied");
        assertThat(orderOf(alpha)).isZero();
    }

    @Test
    void currentStudentModeratorCannotReorder() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        memberAs("STUDENT");
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", cohortId, userId, UUID.randomUUID());
        expectProblem(reorder(List.of(beta, alpha), "STUDENT"), 403, "access-denied");
        assertThat(orderOf(alpha)).isZero();
    }

    @Test
    void reorderInReadOnlyCommunityIsConflictAndChangesNothing() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        memberAs("PROFESSOR");
        markReadOnly();
        expectProblem(reorder(List.of(beta, alpha), "PROFESSOR"), 409, "community-read-only");
        assertThat(orderOf(alpha)).isZero();
        assertThat(orderOf(beta)).isEqualTo(1);
    }

    @Test
    void reorderInCohortWithoutCommunityRowIsNotFound() throws Exception {
        final UUID unprovisioned = UUID.randomUUID();
        expectProblem(mvc.perform(json(put("/api/community/cohorts/{id}/forums/order", unprovisioned),
                idsBody(List.of(UUID.randomUUID()))).with(IdentityRequests.asUser(userId, "ADMIN"))),
                404, "not-found");
    }

    @Test
    void reorderWithAnIncompleteSetIsUnprocessableAndChangesNothing() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        seedForum(cohortId, "Gamma", 2, false);
        memberAs("PROFESSOR");
        expectProblem(reorder(List.of(beta, alpha), "PROFESSOR"), 422, "validation-failed");
        assertThat(orderOf(alpha)).isZero();
        assertThat(orderOf(beta)).isEqualTo(1);
    }

    @Test
    void reorderThatOmitsAnArchivedForumIsUnprocessable() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID archived = seedForum(cohortId, "Viejo", 1, true);
        memberAs("PROFESSOR");
        expectProblem(reorder(List.of(alpha), "PROFESSOR"), 422, "validation-failed");
        assertThat(orderOf(alpha)).isZero();
        assertThat(orderOf(archived)).isEqualTo(1);
    }

    @Test
    void reorderWithDuplicatedIdsIsUnprocessable() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        memberAs("PROFESSOR");
        expectProblem(reorder(List.of(alpha, beta, alpha), "PROFESSOR"), 422, "validation-failed");
        expectProblem(reorder(List.of(alpha, alpha), "PROFESSOR"), 422, "validation-failed");
        assertThat(orderOf(alpha)).isZero();
        assertThat(orderOf(beta)).isEqualTo(1);
    }

    @Test
    void reorderWithAForumOfAnotherCohortOrAnUnknownIdIsUnprocessable() throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        final UUID beta = seedForum(cohortId, "Beta", 1, false);
        final UUID otherCohort = UUID.randomUUID();
        createCommunity(otherCohort);
        final UUID foreign = seedForum(otherCohort, "Foreign", 3, false);
        memberAs("PROFESSOR");

        expectProblem(reorder(List.of(alpha, foreign), "PROFESSOR"), 422, "validation-failed");
        expectProblem(reorder(List.of(alpha, beta, foreign), "PROFESSOR"), 422, "validation-failed");
        expectProblem(reorder(List.of(alpha, UUID.randomUUID()), "PROFESSOR"), 422, "validation-failed");

        assertThat(orderOf(alpha)).isZero();
        assertThat(orderOf(beta)).isEqualTo(1);
        assertThat(orderOf(foreign)).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}",
        "{\"forum_ids\":null}",
        "{\"forum_ids\":[]}",
        "{\"forum_ids\":[null]}"
    })
    void reorderRejectsMissingEmptyOrNullForumIds(final String body) throws Exception {
        seedForum(cohortId, "Alpha", 0, false);
        memberAs("PROFESSOR");
        expectProblem(mvc.perform(json(put(reorderPath()), body)
                .with(IdentityRequests.asUser(userId, "PROFESSOR"))), 422, "validation-failed");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"forum_ids\":",
        "{\"forum_ids\":[\"not-a-uuid\"]}",
        "{\"forum_ids\":[1]}"
    })
    void reorderMalformedOrWronglyTypedBodiesAreBadRequests(final String body) throws Exception {
        final UUID alpha = seedForum(cohortId, "Alpha", 0, false);
        memberAs("PROFESSOR");
        expectProblem(mvc.perform(json(put(reorderPath()), body)
                .with(IdentityRequests.asUser(userId, "PROFESSOR"))), 400, "bad-request");
        assertThat(orderOf(alpha)).isZero();
    }

    @Test
    void createWithoutDisplayOrderAppendsAfterTheLastForumArchivedOnesIncluded() throws Exception {
        seedForum(cohortId, "Alpha", 0, false);
        seedForum(cohortId, "Viejo", 3, true);
        seedForum(cohortId, "Gamma", 1, false);
        final UUID otherCohort = UUID.randomUUID();
        createCommunity(otherCohort);
        seedForum(otherCohort, "Foreign", 50, false);
        memberAs("PROFESSOR");

        create(titleBody("Nuevo"), "PROFESSOR")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.display_order").value(4));
        create(titleBody("Otro"), "PROFESSOR")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.display_order").value(5));

        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(jsonPath("$[3].title").value("Nuevo"))
                .andExpect(jsonPath("$[4].title").value("Otro"));
    }

    @Test
    void createWithExplicitDisplayOrderKeepsItEvenWhenForumsExist() throws Exception {
        seedForum(cohortId, "Alpha", 6, false);
        memberAs("PROFESSOR");
        create("{\"title\":\"Primero\",\"display_order\":0}", "PROFESSOR")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.display_order").value(0));
    }

    // ---- limits ----

    @Test
    void createRefusesTheFiftyFirstForumWithItsOwnProblemType() throws Exception {
        memberAs("PROFESSOR");
        seedForums(cohortId, ForumService.MAX_FORUMS_PER_COHORT, 0);

        expectProblem(create(titleBody("Sobra"), "PROFESSOR"), 409, "forum-limit-reached")
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("COMMUNITY_FORUM_LIMIT_REACHED"))
                .andExpect(jsonPath("$.params.max").value(ForumService.MAX_FORUMS_PER_COHORT))
                .andExpect(jsonPath("$.errors").isEmpty());
        assertThat(count()).isEqualTo(ForumService.MAX_FORUMS_PER_COHORT);
    }

    @Test
    void createAcceptsTheFiftiethForumAndRefusesTheNext() throws Exception {
        memberAs("PROFESSOR");
        seedForums(cohortId, ForumService.MAX_FORUMS_PER_COHORT - 1, 0);

        create(titleBody("Ultimo"), "PROFESSOR").andExpect(status().isCreated());
        expectProblem(create(titleBody("Sobra"), "PROFESSOR"), 409, "forum-limit-reached");

        assertThat(count()).isEqualTo(ForumService.MAX_FORUMS_PER_COHORT);
    }

    @Test
    void archivedForumsCountTowardsTheLimit() throws Exception {
        memberAs("PROFESSOR");
        seedForums(cohortId, ForumService.MAX_FORUMS_PER_COHORT, ForumService.MAX_FORUMS_PER_COHORT);

        expectProblem(create(titleBody("Sobra"), "PROFESSOR"), 409, "forum-limit-reached");

        assertThat(count()).isEqualTo(ForumService.MAX_FORUMS_PER_COHORT);
    }

    @Test
    void createWithExplicitDisplayOrderRespectsTheLimitToo() throws Exception {
        memberAs("PROFESSOR");
        seedForums(cohortId, ForumService.MAX_FORUMS_PER_COHORT, 0);

        expectProblem(create("{\"title\":\"Sobra\",\"display_order\":0}", "PROFESSOR"), 409,
                "forum-limit-reached");

        assertThat(count()).isEqualTo(ForumService.MAX_FORUMS_PER_COHORT);
    }

    @Test
    void deletingAForumFreesASlot() throws Exception {
        memberAs("PROFESSOR");
        final UUID doomed = seedForums(cohortId, ForumService.MAX_FORUMS_PER_COHORT, 0).get(0);
        expectProblem(create(titleBody("Sobra"), "PROFESSOR"), 409, "forum-limit-reached");

        delete(doomed, "PROFESSOR").andExpect(status().isNoContent());
        create(titleBody("Cabe"), "PROFESSOR").andExpect(status().isCreated());
        expectProblem(create(titleBody("Sobra otra vez"), "PROFESSOR"), 409, "forum-limit-reached");

        assertThat(count()).isEqualTo(ForumService.MAX_FORUMS_PER_COHORT);
    }

    @Test
    void theLimitIsPerCohort() throws Exception {
        memberAs("PROFESSOR");
        final UUID otherCohort = UUID.randomUUID();
        createCommunity(otherCohort);
        seedForums(otherCohort, ForumService.MAX_FORUMS_PER_COHORT, 0);

        create(titleBody("Propio"), "PROFESSOR").andExpect(status().isCreated());

        assertThat(count()).isEqualTo(ForumService.MAX_FORUMS_PER_COHORT + 1);
    }

    @Test
    void aCohortAtTheLimitStillListsAndReordersEveryForum() throws Exception {
        memberAs("PROFESSOR");
        final List<UUID> ids = seedForums(cohortId, ForumService.MAX_FORUMS_PER_COHORT, 10);

        mvc.perform(get(listPath()).with(IdentityRequests.asUser(userId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(ForumService.MAX_FORUMS_PER_COHORT));
        final List<UUID> reversed = new ArrayList<>(ids);
        Collections.reverse(reversed);
        reorder(reversed, "PROFESSOR").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(ForumService.MAX_FORUMS_PER_COHORT))
                .andExpect(jsonPath("$[0].id").value(reversed.get(0).toString()));
    }

    @Test
    void concurrentCreatesWithOneSlotLeftLetExactlyOneIn() throws Exception {
        memberAs("PROFESSOR");
        seedForums(cohortId, ForumService.MAX_FORUMS_PER_COHORT - 1, 0);
        final CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            final List<Future<Integer>> results = List.of("Uno", "Dos").stream()
                    .map(title -> executor.submit(() -> {
                        start.await(10, TimeUnit.SECONDS);
                        return create(titleBody(title), "PROFESSOR").andReturn().getResponse().getStatus();
                    })).toList();
            start.countDown();
            final List<Integer> statuses = new ArrayList<>();
            for (final Future<Integer> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        }

        assertThat(count()).isEqualTo(ForumService.MAX_FORUMS_PER_COHORT);
    }

    @Test
    void descriptionAcceptsFourHundredCharactersAndRejectsFourHundredAndOne() throws Exception {
        memberAs("PROFESSOR");
        create(descriptionBody("d".repeat(400)), "PROFESSOR").andExpect(status().isCreated());
        expectProblem(create(descriptionBody("d".repeat(401)), "PROFESSOR"), 422, "validation-failed")
                .andExpect(jsonPath("$.errors[0].field").value("description"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_TOO_LONG"))
                .andExpect(jsonPath("$.errors[0].params.max").value(400));
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void patchDescriptionAcceptsFourHundredCharactersAndRejectsFourHundredAndOne() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false, "Original");
        memberAs("PROFESSOR");

        expectProblem(update(forum, "{\"description\":\"" + "d".repeat(401) + "\"}", "PROFESSOR"), 422,
                "validation-failed").andExpect(jsonPath("$.errors[0].field").value("description"));
        assertThat(row(forum)).containsEntry("description", "Original");
        update(forum, "{\"description\":\"" + "d".repeat(400) + "\"}", "PROFESSOR").andExpect(status().isOk());
        assertThat((String) row(forum).get("description")).hasSize(400);
    }

    @Test
    void patchWithoutDescriptionKeepsWorkingOnAnExistingDescriptionLongerThanTheLimit() throws Exception {
        final String legacy = "d".repeat(500);
        final UUID forum = seedForum(cohortId, "General", 0, false, legacy);
        memberAs("PROFESSOR");

        update(forum, "{\"title\":\"Renamed\",\"is_archived\":true}", "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value(legacy));
        assertThat(row(forum)).containsEntry("title", "Renamed").containsEntry("description", legacy);
    }

    // ---- identity ----

    @Test
    void unauthenticatedAndServiceCallersAreRejected() throws Exception {
        final UUID forum = seedForum(cohortId, "General", 0, false);
        mvc.perform(get(listPath())).andExpect(status().isUnauthorized());
        mvc.perform(json(post(listPath()), titleBody("General"))).andExpect(status().isUnauthorized());
        mvc.perform(json(patch("/api/community/forums/{id}", forum), titleBody("Renamed")))
                .andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.delete("/api/community/forums/{id}", forum))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(put(reorderPath()), idsBody(List.of(forum)))).andExpect(status().isUnauthorized());
        expectProblem(mvc.perform(get(listPath()).with(IdentityRequests.asService("course-service"))),
                403, "access-denied");
        // Writes hit the read-only barrier first; a service has no organization, so the generic 404 (#245) wins.
        expectProblem(mvc.perform(json(post(listPath()), titleBody("General"))
                .with(IdentityRequests.asService("course-service"))), 404, "not-found");
        verifyNoInteractions(cohortMembershipPort);
        assertThat(count()).isEqualTo(1);
    }

    // ---- helpers ----

    private void memberAs(final String cohortRole) {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of(cohortRole));
    }

    private String listPath() {
        return "/api/community/cohorts/" + cohortId + "/forums";
    }

    private static String titleBody(final String title) {
        return "{\"title\":\"" + title + "\"}";
    }

    private static MockHttpServletRequestBuilder json(final MockHttpServletRequestBuilder request,
            final String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions create(final String body, final String globalRole) throws Exception {
        return mvc.perform(json(post(listPath()), body).with(IdentityRequests.asUser(userId, globalRole)));
    }

    private ResultActions update(final UUID forum, final String body, final String globalRole) throws Exception {
        return mvc.perform(json(patch("/api/community/forums/{id}", forum), body)
                .with(IdentityRequests.asUser(userId, globalRole)));
    }

    private String reorderPath() {
        return listPath() + "/order";
    }

    private static String idsBody(final List<UUID> forumIds) {
        final StringBuilder body = new StringBuilder("{\"forum_ids\":[");
        for (int index = 0; index < forumIds.size(); index++) {
            body.append(index == 0 ? "" : ",").append('"').append(forumIds.get(index)).append('"');
        }
        return body.append("]}").toString();
    }

    private ResultActions reorder(final List<UUID> forumIds, final String globalRole) throws Exception {
        return mvc.perform(json(put(reorderPath()), idsBody(forumIds))
                .with(IdentityRequests.asUser(userId, globalRole)));
    }

    private static String descriptionBody(final String description) {
        return "{\"title\":\"General\",\"description\":\"" + description + "\"}";
    }

    // Seeds forums with distinct titles and display orders; the last archivedCount of them are archived.
    private List<UUID> seedForums(final UUID cohort, final int total, final int archivedCount) {
        final List<UUID> ids = new ArrayList<>(total);
        for (int index = 0; index < total; index++) {
            ids.add(seedForum(cohort, "Foro " + index, index, index >= total - archivedCount));
        }
        return ids;
    }

    private int orderOf(final UUID forum) {
        return jdbc.queryForObject("SELECT display_order FROM forums WHERE id = ?", Integer.class, forum);
    }

    private ResultActions delete(final UUID forum, final String globalRole) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.delete("/api/community/forums/{id}", forum)
                .with(IdentityRequests.asUser(userId, globalRole)));
    }

    private static ResultActions expectProblem(final ResultActions result, final int httpStatus,
            final String slug) throws Exception {
        return result.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.type").value(PROBLEM + slug));
    }

    private void createCommunity(final UUID cohort) {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohort, UUID.randomUUID(), "Forum test community", TestOrganizations.ORGANIZATION_ID);
    }

    private void markReadOnly() {
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);
    }

    private UUID seedForum(final UUID cohort, final String title, final int order, final boolean archived) {
        return seedForum(UUID.randomUUID(), cohort, title, order, archived, null);
    }

    private UUID seedForum(final UUID cohort, final String title, final int order, final boolean archived,
            final String description) {
        return seedForum(UUID.randomUUID(), cohort, title, order, archived, description);
    }

    private UUID seedForum(final UUID forum, final UUID cohort, final String title, final int order,
            final boolean archived, final String description) {
        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_archived, "
                + "created_by_user_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
                forum, cohort, title, description, order, archived, userId);
        return forum;
    }

    private void seedPost(final UUID forum, final String status, final boolean deleted) {
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                + "content_markdown, status, is_deleted) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', ?, ?)",
                UUID.randomUUID(), cohortId, forum, userId, status, deleted);
    }

    private int postCount() {
        return jdbc.queryForObject("SELECT count(*) FROM posts", Integer.class);
    }

    private static UUID fixedId(final int sequence) {
        return UUID.fromString(String.format("00000000-0000-4000-8000-%012d", sequence));
    }

    private Map<String, Object> row(final UUID forum) {
        return jdbc.queryForMap("SELECT title, description, display_order, is_archived, created_by_user_id "
                + "FROM forums WHERE id = ?", forum);
    }

    // Forums still in use: a deleted forum keeps its row with deleted_at set.
    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM forums WHERE deleted_at IS NULL", Integer.class);
    }
}
