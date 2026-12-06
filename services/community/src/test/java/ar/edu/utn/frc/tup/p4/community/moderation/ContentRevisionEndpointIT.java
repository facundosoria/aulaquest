package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * Version history of edited content against PostgreSQL 16: every edit of a post
 * keeps what it said before, the history is read newest first by those who may
 * view the audit, and an edit that changes nothing leaves no trace.
 */
class ContentRevisionEndpointIT extends AbstractIntegrationTest {

    private final UUID author = UUID.randomUUID();
    private final UUID teacher = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private UUID cohortId;

    @BeforeEach
    void seedPost() {
        cohortId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Revision community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", teacher);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, author, "Original title of the post", "Original body");
        when(cohortMembershipPort.findRole(cohortId, author)).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR"));
    }

    @Test
    void everyEditOfThePostIsKeptAndReadNewestFirst() throws Exception {
        edit("{\"title\":\"Second title of the post\",\"content_markdown\":\"Second body\"}");
        edit("{\"content_markdown\":\"Third body\"}");
        edit("{\"content_markdown\":\"Third body\"}");

        mvc.perform(get(path()).param("target_type", "POST").param("target_id", postId.toString())
                        .with(IdentityRequests.asUser(teacher, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].previous_title").value("Second title of the post"))
                .andExpect(jsonPath("$.items[0].previous_content").value("Second body"))
                .andExpect(jsonPath("$.items[0].editor_user_id").value(author.toString()))
                .andExpect(jsonPath("$.items[1].previous_title").value("Original title of the post"))
                .andExpect(jsonPath("$.items[1].previous_content").value("Original body"))
                .andExpect(jsonPath("$.items[1].target_type").value("POST"));
    }

    @Test
    void onlyThoseWhoViewTheAuditReadItAndTheFiltersAreRequired() throws Exception {
        mvc.perform(get(path()).param("target_type", "POST").param("target_id", postId.toString())
                        .with(IdentityRequests.asUser(author, "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/community/cohorts/{id}/content-revisions", UUID.randomUUID())
                        .param("target_type", "POST").param("target_id", postId.toString())
                        .with(IdentityRequests.asUser(teacher, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get(path()).param("target_type", "POST")
                        .with(IdentityRequests.asUser(teacher, "PROFESSOR")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
        mvc.perform(get(path()).param("target_type", "TAG").param("target_id", postId.toString())
                        .with(IdentityRequests.asUser(teacher, "PROFESSOR")))
                .andExpect(status().isUnprocessableContent());
    }

    private void edit(final String body) throws Exception {
        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(author, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    private String path() {
        return "/api/community/cohorts/" + cohortId + "/content-revisions";
    }
}
