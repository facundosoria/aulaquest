package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * ADMIN and GESTOR skip the cohort membership lookup, but only inside their organization: content of another
 * organization answers 404 and leaves no trace, also where the authorship is checked afterwards.
 */
class CrossOrganizationPostAccessEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community";

    private final UUID caller = UUID.randomUUID();
    private final UUID author = UUID.randomUUID();
    /** Writes the answer, so the question author can accept it without hitting the self-acceptance guard. */
    private final UUID answerer = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID attachmentId = UUID.randomUUID();
    private final UUID answerId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();

    private void seed(final UUID organizationId) {
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'Org', ?)",
                cohortId, UUID.randomUUID(), organizationId);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', 'OPEN')",
                postId, cohortId, forumId, author);
        jdbc.update("INSERT INTO post_attachments (id, post_id, filename, file_size, content_type, s3_object_key, "
                + "uploaded_by_user_id) VALUES (?, ?, 'tp1.pdf', 1, 'application/pdf', 'attachments/k', ?)",
                attachmentId, postId, author);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, 'Respuesta')",
                answerId, postId, answerer);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, 'Comentario')", commentId, cohortId, postId, answerId, author);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR", "STUDENT"})
    void writingOnContentOfAnotherOrganizationAnswersNotFoundWhereTheAuthorIsCheckedFirst(final String role)
            throws Exception {
        seed(TestOrganizations.OTHER_ORGANIZATION_ID);
        final String upload = "{\"filename\":\"tp1.pdf\",\"content_type\":\"application/pdf\",\"size\":100}";
        final String register = "{\"upload_id\":\"" + UUID.randomUUID() + "\",\"filename\":\"tp1.pdf\"}";

        send(post(BASE + "/answers/{id}/accept", answerId), role).andExpect(status().isNotFound());
        sendJson(patch(BASE + "/comments/{id}", commentId), "{\"content_text\":\"Editado\"}", role)
                .andExpect(status().isNotFound());
        send(delete(BASE + "/comments/{id}", commentId), role).andExpect(status().isNotFound());
        sendJson(post(BASE + "/posts/{id}/attachments/upload-url", postId), upload, role)
                .andExpect(status().isNotFound());
        sendJson(post(BASE + "/posts/{id}/attachments", postId), register, role).andExpect(status().isNotFound());
        sendJson(post(BASE + "/answers/{id}/attachments/upload-url", answerId), upload, role)
                .andExpect(status().isNotFound());
        sendJson(post(BASE + "/comments/{id}/attachments/upload-url", commentId), upload, role)
                .andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT content_text FROM post_comments WHERE id = ? AND is_deleted = false",
                String.class, commentId)).isEqualTo("Comentario");
        assertThat(jdbc.queryForObject("SELECT is_accepted FROM post_answers WHERE id = ?", Boolean.class, answerId))
                .isFalse();
        verify(storagePort, never()).presignPut(any(), any(), anyLong(), any());
    }

    @Test
    void theAuthorKeepsWritingOnTheirContentInTheirOwnOrganization() throws Exception {
        seed(TestOrganizations.ORGANIZATION_ID);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        mvc.perform(post(BASE + "/answers/{id}/accept", answerId)
                        .with(IdentityRequests.asUser(author, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isOk());
        mvc.perform(patch(BASE + "/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(author, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Editado\"}")
                        .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isOk());
        mvc.perform(delete(BASE + "/comments/{id}", commentId)
                        .with(IdentityRequests.asUser(author, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isNoContent());
    }

    @Test
    void updatingTheStatusOfACommunityRespectsTheOrganization() throws Exception {
        seed(TestOrganizations.OTHER_ORGANIZATION_ID);
        final String body = "{\"status\":\"READ_ONLY\",\"reason\":\"Fin de ciclo\"}";

        sendJson(patch(BASE + "/admin/communities/{id}/status", cohortId), body, "ADMIN")
                .andExpect(status().isNotFound());
        assertThat(communityStatus()).isEqualTo("ACTIVE");

        jdbc.update("UPDATE cohort_communities SET organization_id = ? WHERE cohort_id = ?",
                TestOrganizations.ORGANIZATION_ID, cohortId);
        sendJson(patch(BASE + "/admin/communities/{id}/status", cohortId), body, "ADMIN")
                .andExpect(status().isOk());
        assertThat(communityStatus()).isEqualTo("READ_ONLY");
    }

    private String communityStatus() {
        return jdbc.queryForObject("SELECT status FROM cohort_communities WHERE cohort_id = ?", String.class, cohortId);
    }

    private ResultActions sendJson(final MockHttpServletRequestBuilder request, final String body, final String role)
            throws Exception {
        return send(request.contentType(MediaType.APPLICATION_JSON).content(body), role);
    }

    @Test
    void anIdOfAnotherOrganizationAnswersTheSameErrorAsAMissingId() throws Exception {
        seed(TestOrganizations.OTHER_ORGANIZATION_ID);

        for (final UUID id : new UUID[] {postId, UUID.randomUUID()}) {
            send(get(BASE + "/posts/{id}", id), "ADMIN")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.detail").value("Resource not found"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void readingAPostOfAnotherOrganizationAnswersNotFoundAndLeavesNoTrace(final String role) throws Exception {
        seed(TestOrganizations.OTHER_ORGANIZATION_ID);

        send(get(BASE + "/posts/{id}", postId), role).andExpect(status().isNotFound());
        send(get(BASE + "/posts/{id}/agent-notes", postId), role).andExpect(status().isNotFound());
        send(get(BASE + "/attachments/{id}/download-url", attachmentId), role).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT views_count FROM posts WHERE id = ?", Integer.class, postId)).isZero();
        verify(storagePort, never()).presignGet(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void deletingAnAttachmentOfAnotherOrganizationAnswersNotFoundAndKeepsIt(final String role) throws Exception {
        seed(TestOrganizations.OTHER_ORGANIZATION_ID);

        send(delete(BASE + "/attachments/{id}", attachmentId), role).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM post_attachments WHERE id = ?", Integer.class, attachmentId))
                .isOne();
        verify(storagePort, never()).delete(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void readingAPostOfTheirOwnOrganizationStillSkipsTheMembershipLookup(final String role) throws Exception {
        seed(TestOrganizations.ORGANIZATION_ID);
        when(storagePort.presignGet(any(), any(), any()))
                .thenReturn(new PresignedUrlDto("http://garage/get", Instant.now().plusSeconds(60)));

        send(get(BASE + "/posts/{id}", postId), role)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Titulo"));
        send(get(BASE + "/posts/{id}/agent-notes", postId), role).andExpect(status().isOk());
        send(get(BASE + "/attachments/{id}/download-url", attachmentId), role)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("http://garage/get"));

        verify(cohortMembershipPort, never()).findRole(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void deletingTheirOwnAttachmentInTheirOwnOrganizationStillWorks(final String role) throws Exception {
        seed(TestOrganizations.ORGANIZATION_ID);

        send(delete(BASE + "/attachments/{id}", attachmentId), author, role).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM post_attachments WHERE id = ?", Integer.class, attachmentId))
                .isZero();
        verify(storagePort).delete("attachments/k");
        verify(cohortMembershipPort, never()).findRole(any(), any());
    }

    private ResultActions send(final MockHttpServletRequestBuilder request, final String role) throws Exception {
        return send(request, caller, role);
    }

    private ResultActions send(final MockHttpServletRequestBuilder request, final UUID user, final String role)
            throws Exception {
        return mvc.perform(request
                .with(IdentityRequests.asUser(user, role))
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON));
    }
}
