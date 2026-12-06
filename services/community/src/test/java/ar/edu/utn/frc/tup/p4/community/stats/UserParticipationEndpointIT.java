package ar.edu.utn.frc.tup.p4.community.stats;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * GET /cohorts/{id}/users/{userId}/participation and /me/participation on PostgreSQL: they count only
 * visible content of that cohort authored by that user, staff read anyone and a student only themselves.
 */
class UserParticipationEndpointIT extends AbstractIntegrationTest {

    private static final String OTHER_PATH = "/api/community/cohorts/{id}/users/{userId}/participation";
    private static final String ME_PATH = "/api/community/cohorts/{id}/me/participation";

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID otherCohortId;
    private UUID otherForumId;
    private UUID author;
    private UUID professor;
    private UUID student;
    private UUID stranger;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        otherCohortId = UUID.randomUUID();
        otherForumId = UUID.randomUUID();
        author = UUID.randomUUID();
        professor = UUID.randomUUID();
        student = UUID.randomUUID();
        stranger = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(professor))).thenReturn(Optional.of("PROFESSOR"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(stranger))).thenReturn(Optional.empty());
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(),
                "Participation Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", author);
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), otherCohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(),
                "Other Cohort", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                otherForumId, otherCohortId, "Other Forum", author);
    }

    private UUID post(final UUID cohort, final UUID forum, final UUID by, final String status,
                      final boolean deleted, final String type) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, status, "
                        + "is_deleted, post_type) VALUES (?, ?, ?, ?, 'Titulo', 'Cuerpo', ?, ?, ?)",
                id, cohort, forum, by, status, deleted, type);
        return id;
    }

    private UUID question(final UUID by) {
        return post(cohortId, forumId, by, "OPEN", false, "QUESTION");
    }

    private void answer(final UUID postId, final UUID by, final boolean accepted, final boolean validated,
                        final boolean hidden, final boolean deleted) {
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted) VALUES (?, ?, ?, 'Respuesta', ?, ?, ?, ?)",
                UUID.randomUUID(), postId, by, accepted, validated, hidden, deleted);
    }

    private void seedAuthorActivity() {
        final UUID anyQuestion = question(UUID.randomUUID());
        question(author);
        question(author);
        post(cohortId, forumId, author, "OPEN", false, "CHALLENGE_RESOLUTION");
        post(cohortId, forumId, author, "HIDDEN", false, "QUESTION");
        post(cohortId, forumId, author, "OPEN", true, "QUESTION");
        post(otherCohortId, otherForumId, author, "OPEN", false, "QUESTION");
        answer(anyQuestion, author, true, true, false, false);
        answer(question(UUID.randomUUID()), author, false, true, false, false);
        answer(question(UUID.randomUUID()), author, false, false, false, false);
        answer(question(UUID.randomUUID()), author, true, true, true, false);
        answer(question(UUID.randomUUID()), author, true, true, false, true);
        answer(post(cohortId, forumId, UUID.randomUUID(), "HIDDEN", false, "QUESTION"),
                author, true, true, false, false);
        answer(post(otherCohortId, otherForumId, UUID.randomUUID(), "OPEN", false, "QUESTION"),
                author, true, true, false, false);
    }

    @Test
    @DisplayName("El docente lee la participacion de un alumno: solo cuenta lo visible de esa cohorte")
    void staffReadsAUserParticipation() throws Exception {
        seedAuthorActivity();

        mvc.perform(get(OTHER_PATH, cohortId, author).with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.user_id").value(author.toString()))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.generated_at").exists())
                .andExpect(jsonPath("$.questions_count").value(2))
                .andExpect(jsonPath("$.answers_count").value(3))
                .andExpect(jsonPath("$.answers_accepted").value(1))
                .andExpect(jsonPath("$.answers_teacher_validated").value(2));
    }

    @Test
    @DisplayName("Un usuario sin actividad devuelve ceros reales con status OK")
    void noActivityReturnsRealZeros() throws Exception {
        mvc.perform(get(OTHER_PATH, cohortId, UUID.randomUUID())
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.questions_count").value(0))
                .andExpect(jsonPath("$.answers_count").value(0))
                .andExpect(jsonPath("$.answers_accepted").value(0))
                .andExpect(jsonPath("$.answers_teacher_validated").value(0));
    }

    @Test
    @DisplayName("Un alumno lee la propia participacion por /me y por /users/{su id}")
    void studentReadsOwnParticipation() throws Exception {
        question(student);
        question(student);

        mvc.perform(get(ME_PATH, cohortId).with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").value(student.toString()))
                .andExpect(jsonPath("$.questions_count").value(2));
        mvc.perform(get(OTHER_PATH, cohortId, student).with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions_count").value(2));
    }

    @Test
    @DisplayName("Un alumno no lee la participacion de otro usuario")
    void studentCannotReadAnotherUser() throws Exception {
        mvc.perform(get(OTHER_PATH, cohortId, author).with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Quien no es miembro recibe 403 en /me")
    void nonMemberIsDenied() throws Exception {
        mvc.perform(get(ME_PATH, cohortId).with(IdentityRequests.asUser(stranger, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Una cohorte sin comunidad responde 404")
    void unknownCohortIsNotFound() throws Exception {
        mvc.perform(get(ME_PATH, UUID.randomUUID()).with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isNotFound());
        mvc.perform(get(OTHER_PATH, UUID.randomUUID(), author)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isNotFound());
    }
}
