package ar.edu.utn.frc.tup.p4.community.posts;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Hidden-content visibility of {@code GET /posts/{postId}} (HU-C6.2 security
 * rule) against PostgreSQL 16: content hidden by moderation is visible to its
 * author, the active student moderators and the teachers. For everybody else a
 * hidden post answers 404 and the hidden answers/comments carry no text. A
 * global PROFESSOR role does not replace the cohort membership (issue #20).
 */
class ThreadHiddenVisibilityEndpointIT extends AbstractIntegrationTest {

    private static final String HIDDEN_ANSWER = "Respuesta oculta de alice";
    private static final String HIDDEN_COMMENT = "Comentario oculto de bob";

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID carol = UUID.randomUUID();
    private final UUID teacher = UUID.randomUUID();

    private UUID cohortId;
    private UUID hiddenPostId;
    private UUID openPostId;

    @BeforeEach
    void seedCohortWithHiddenContent() {
        cohortId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Hidden thread", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", teacher);

        hiddenPostId = insertPost(forumId, bob);
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", hiddenPostId);

        openPostId = insertPost(forumId, bob);
        insertAnswer(openPostId, alice, HIDDEN_ANSWER);
        insertComment(openPostId, bob, HIDDEN_COMMENT);

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of());
        when(usersClient.usersByIds(anyList(), any())).thenReturn(List.of());
    }

    @Test
    void hiddenPostThreadIsNotFoundForOthersAndItsAuthorAndOpenForModeratorAndTeacher() throws Exception {
        mvc.perform(get(thread(hiddenPostId)).with(asUser(carol, "STUDENT")))
                .andExpect(status().isNotFound());

        // HU-C6.2-T15: the author no longer opens their hidden thread by its URL.
        mvc.perform(get(thread(hiddenPostId)).with(asUser(bob, "STUDENT")))
                .andExpect(status().isNotFound());

        assignModerator(alice);
        mvc.perform(get(thread(hiddenPostId)).with(asUser(alice, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HIDDEN"))
                .andExpect(jsonPath("$.content_markdown").value("Contenido moderado"));

        mvc.perform(get(thread(hiddenPostId)).with(asUser(teacher, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HIDDEN"));
    }

    @Test
    void hiddenAnswerAndCommentAreMaskedForOthersAndVisibleToAuthorModeratorAndTeacher() throws Exception {
        mvc.perform(get(thread(openPostId)).with(asUser(carol, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].is_hidden").value(true))
                .andExpect(jsonPath("$.answers[0].content_markdown").doesNotExist())
                .andExpect(jsonPath("$.comments[0].is_hidden").value(true))
                .andExpect(jsonPath("$.comments[0].content_text").doesNotExist());

        mvc.perform(get(thread(openPostId)).with(asUser(alice, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].content_markdown").value(HIDDEN_ANSWER))
                .andExpect(jsonPath("$.comments[0].content_text").doesNotExist());

        mvc.perform(get(thread(openPostId)).with(asUser(bob, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].content_markdown").doesNotExist())
                .andExpect(jsonPath("$.comments[0].content_text").value(HIDDEN_COMMENT));

        assignModerator(alice);
        mvc.perform(get(thread(openPostId)).with(asUser(alice, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].content_markdown").value(HIDDEN_ANSWER))
                .andExpect(jsonPath("$.comments[0].content_text").value(HIDDEN_COMMENT));

        mvc.perform(get(thread(openPostId)).with(asUser(teacher, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers[0].content_markdown").value(HIDDEN_ANSWER))
                .andExpect(jsonPath("$.comments[0].content_text").value(HIDDEN_COMMENT));
    }

    @Test
    void globalProfessorWithoutCohortMembershipGetsNotFound() throws Exception {
        final UUID outsider = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, outsider)).thenReturn(Optional.empty());

        mvc.perform(get(thread(openPostId)).with(asUser(outsider, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get(thread(hiddenPostId)).with(asUser(outsider, "PROFESSOR_READ_ONLY")))
                .andExpect(status().isNotFound());
    }

    private String thread(final UUID postId) {
        return "/api/community/posts/" + postId;
    }

    private static RequestPostProcessor asUser(final UUID userId, final String role) {
        return IdentityRequests.asUser(userId, role);
    }

    private UUID insertPost(final UUID forumId, final UUID author) {
        final UUID post = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, ?, ?)",
                post, cohortId, forumId, author, "Pregunta moderada", "Contenido moderado");
        return post;
    }

    private void insertAnswer(final UUID postId, final UUID author, final String content) {
        jdbc.update("INSERT INTO post_answers (post_id, author_user_id, content_markdown, is_hidden) "
                + "VALUES (?, ?, ?, true)", postId, author, content);
    }

    private void insertComment(final UUID postId, final UUID author, final String content) {
        jdbc.update("INSERT INTO post_comments (cohort_id, post_id, author_user_id, content_text, is_hidden) "
                + "VALUES (?, ?, ?, ?, true)", cohortId, postId, author, content);
    }

    private void assignModerator(final UUID student) {
        jdbc.update("INSERT INTO cohort_moderator_assignments "
                + "(cohort_id, student_user_id, assigned_by_user_id, expires_at) "
                + "VALUES (?, ?, ?, now() + interval '1 day')", cohortId, student, teacher);
    }
}
