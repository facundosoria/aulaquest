package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.integration.users.MiniProfileByIdRow;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.ResourceAccessException;

/**
 * GET /cohorts/{id}/moderation-audit against PostgreSQL 16: order, pagination,
 * raw JSON details, filters and who may read the history.
 *
 * <p>Dataset of the cohort, newest first: EDIT_TITLE by B on an answer (10 min ago),
 * RESTORE_CONTENT by A (20) and HIDE_CONTENT by A (30). Another cohort has one more
 * entry that must never show.
 */
class ModerationAuditListEndpointIT extends AbstractIntegrationTest {

    private static final String DETAILS = "{\"before\":\"OPEN\",\"after\":\"HIDDEN\"}";

    private final UUID teacher = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID moderatorA = UUID.randomUUID();
    private final UUID moderatorB = UUID.randomUUID();
    private UUID cohortId;

    @BeforeEach
    void seedHistory() {
        cohortId = UUID.randomUUID();
        createCommunity(cohortId);
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR"));
        when(cohortMembershipPort.findRole(cohortId, student)).thenReturn(Optional.of("STUDENT"));

        audit(cohortId, moderatorA, "HIDE_CONTENT", "POST", 30);
        audit(cohortId, moderatorA, "RESTORE_CONTENT", "POST", 20);
        audit(cohortId, moderatorB, "EDIT_TITLE", "ANSWER", 10);
        final UUID otherCohort = UUID.randomUUID();
        createCommunity(otherCohort);
        audit(otherCohort, moderatorA, "HIDE_CONTENT", "POST", 5);
    }

    @Test
    void listsNewestFirstPaginatesAndEmitsDetailsAsJson() throws Exception {
        mvc.perform(get(path()).param("size", "2").with(asTeacher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].action").value("EDIT_TITLE"))
                .andExpect(jsonPath("$.items[0].moderator_user_id").value(moderatorB.toString()))
                .andExpect(jsonPath("$.items[0].target_type").value("ANSWER"))
                .andExpect(jsonPath("$.items[1].action").value("RESTORE_CONTENT"));

        mvc.perform(get(path()).param("size", "2").param("page", "1").with(asTeacher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].action").value("HIDE_CONTENT"))
                .andExpect(jsonPath("$.items[0].reason").value("test reason"))
                .andExpect(jsonPath("$.items[0].details.before").value("OPEN"))
                .andExpect(jsonPath("$.items[0].details.after").value("HIDDEN"));
    }

    @Test
    void filtersByActionTargetModeratorAndDate() throws Exception {
        mvc.perform(get(path()).param("moderator_user_id", moderatorA.toString()).with(asTeacher()))
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(get(path()).param("action", "EDIT_TITLE").with(asTeacher()))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(path()).param("target_type", "POST").with(asTeacher()))
                .andExpect(jsonPath("$.total").value(2));
        final String since = Instant.now().minus(Duration.ofMinutes(15)).toString();
        mvc.perform(get(path()).param("from", since).with(asTeacher()))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(path()).param("to", since).with(asTeacher()))
                .andExpect(jsonPath("$.total").value(2));
    }

    @ParameterizedTest
    @CsvSource({"PROFESSOR, 200", "PROFESSOR_READ_ONLY, 200", "GESTOR, 200", "STUDENT, 403"})
    void onlyRolesWithTheViewAuditPermissionCanRead(final String role, final int expected) throws Exception {
        final UUID caller = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, caller)).thenReturn(Optional.of(role));
        mvc.perform(get(path()).with(IdentityRequests.asUser(caller, role)))
                .andExpect(status().is(expected));
    }

    @Test
    void nonMembersServicesAndAnonymousCallersCannotRead() throws Exception {
        mvc.perform(get(path()).with(IdentityRequests.asUser(UUID.randomUUID(), "PROFESSOR")))
                .andExpect(status().isForbidden());
        mvc.perform(get(path()).with(IdentityRequests.asService("course-service")))
                .andExpect(status().isForbidden());
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
    }

    @Test
    void namesTheModeratorOfEachEntryWithOneLookupForThePage() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of(
                new MiniProfileByIdRow(moderatorA, true, "Ana", "Moderadora", null, null),
                new MiniProfileByIdRow(moderatorB, true, "Bruno", "Docente", null, null)));

        mvc.perform(get(path()).with(asTeacher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].moderator_user_id").value(moderatorB.toString()))
                .andExpect(jsonPath("$.items[0].moderator_display_name").value("Bruno Docente"))
                .andExpect(jsonPath("$.items[1].moderator_display_name").value("Ana Moderadora"))
                .andExpect(jsonPath("$.items[2].moderator_display_name").value("Ana Moderadora"));
    }

    @Test
    void usersDownStillListsTheHistoryWithTheFallbackName() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenThrow(new ResourceAccessException("Connection refused"));
        when(usersClient.usersByIds(anyList(), any())).thenThrow(new ResourceAccessException("Connection refused"));

        mvc.perform(get(path()).with(asTeacher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[0].moderator_display_name").value(UserDisplayNames.FALLBACK));
    }

    @Test
    void searchesTheModeratorTheActionWordsAndTheDateAndPagesTheMatches() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of(
                new MiniProfileByIdRow(moderatorA, true, "Ana", "Moderadora", null, null),
                new MiniProfileByIdRow(moderatorB, true, "Bruno", "Docente", null, null)));

        mvc.perform(get(path()).param("search", "ana").with(asTeacher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].action").value("RESTORE_CONTENT"));
        mvc.perform(get(path()).param("search", "editar titulo").with(asTeacher()))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].action").value("EDIT_TITLE"));
        mvc.perform(get(path()).param("search", "ana").param("size", "1").param("page", "1").with(asTeacher()))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].action").value("HIDE_CONTENT"));
        mvc.perform(get(path()).param("search", "nadie coincide").with(asTeacher()))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void missingCommunityIsNotFoundAndBadParametersAreRejected() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/moderation-audit", UUID.randomUUID()).with(asTeacher()))
                .andExpect(status().isNotFound());
        for (final String[] bad : new String[][] {{"size", "0"}, {"size", "51"}, {"page", "-1"},
                {"target_type", "TAG"}, {"action", "hide content"}, {"moderator_user_id", "not-a-uuid"}}) {
            mvc.perform(get(path()).param(bad[0], bad[1]).with(asTeacher()))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
        }
    }

    private String path() {
        return "/api/community/cohorts/" + cohortId + "/moderation-audit";
    }

    private RequestPostProcessor asTeacher() {
        return IdentityRequests.asUser(teacher, "PROFESSOR");
    }

    private void createCommunity(final UUID cohort) {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohort, UUID.randomUUID(), "Audit list community", TestOrganizations.ORGANIZATION_ID);
    }

    private void audit(final UUID cohort, final UUID moderator, final String action, final String targetType,
            final int minutesAgo) {
        jdbc.update("INSERT INTO moderation_audit_logs (id, cohort_id, moderator_user_id, moderator_system_role, "
                        + "is_cohort_moderator_delegation, action, target_type, target_id, reason, details, created_at) "
                        + "VALUES (?, ?, ?, 'PROFESSOR', false, ?, ?, ?, 'test reason', CAST(? AS jsonb), "
                        + "now() - make_interval(mins => ?))",
                UUID.randomUUID(), cohort, moderator, action, targetType, UUID.randomUUID(), DETAILS, minutesAgo);
    }
}
