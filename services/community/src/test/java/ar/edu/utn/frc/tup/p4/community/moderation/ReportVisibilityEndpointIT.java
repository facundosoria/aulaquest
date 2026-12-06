package ar.edu.utn.frc.tup.p4.community.moderation;

import static ar.edu.utn.frc.tup.p4.community.support.IdentityRequests.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * A report never reveals content its viewer cannot read: the tray keeps an unreleased resolution
 * away from student moderators, and filing a report answers 404 on content the reporter cannot see.
 * Moderating takes reading, so a student moderator cannot act on an unreleased resolution either.
 */
class ReportVisibilityEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community";
    private static final String STUDENT = "STUDENT";
    private static final String SECRET = "Solucion secreta";
    private static final String TOTAL = "$.total";

    private final UUID cohortId = UUID.randomUUID();
    private final UUID forumId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID author = UUID.randomUUID();
    private final UUID reader = UUID.randomUUID();
    private final UUID moderator = UUID.randomUUID();
    private final UUID teacher = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final UUID answerId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();
    private final UUID noteId = UUID.randomUUID();

    @BeforeEach
    void seedCommunity() {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'C', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, author);
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", cohortId, moderator, teacher);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of(STUDENT));
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR"));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of());
        when(usersClient.usersByIds(anyList(), any())).thenReturn(List.of());
    }

    private void seedThread(final String postType, final UUID challenge) {
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, challenge_id, title, "
                + "content_markdown) VALUES (?, ?, ?, ?, ?, ?, 'Titulo', ?)",
                postId, cohortId, forumId, author, postType, challenge, SECRET);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, author, SECRET);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, ?)", commentId, cohortId, postId, answerId, author, SECRET);
        jdbc.update("INSERT INTO post_agent_notes (id, cohort_id, post_id, answer_id, comment_id, trigger_type, trigger_id, "
                + "requested_by_user_id, status, reply_markdown) VALUES (?, ?, ?, ?, ?, 'COMMENT', ?, ?, 'READY', ?)",
                noteId, cohortId, postId, answerId, commentId, commentId, author, SECRET);
    }

    private UUID seedReport(final String targetType, final UUID targetId) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, reason) "
                + "VALUES (?, ?, ?, ?, ?, 'SPAM')", id, cohortId, targetType, targetId, UUID.randomUUID());
        return id;
    }

    private void seedUnreleasedResolutionReports() {
        seedThread("CHALLENGE_RESOLUTION", challengeId);
        seedReport("POST", postId);
        seedReport("ANSWER", answerId);
        seedReport("COMMENT", commentId);
        seedReport("AGENT_NOTE", noteId);
    }

    private void release() {
        jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) VALUES (?, ?, now())",
                cohortId, challengeId);
    }

    private ResultActions tray(final UUID user, final String role, final String search) throws Exception {
        return mvc.perform(get(BASE + "/cohorts/{id}/reports", cohortId).param("search", search).with(asUser(user, role)))
                .andExpect(status().isOk());
    }

    private ResultActions resolve(final UUID report) throws Exception {
        return mvc.perform(patch(BASE + "/reports/{id}", report).with(asUser(moderator, STUDENT))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"DISMISSED\",\"resolution_notes\":\"Sin problema\"}"));
    }

    private ResultActions file(final UUID user, final String targetType, final UUID targetId) throws Exception {
        return mvc.perform(post(BASE + "/cohorts/{id}/reports", cohortId).with(asUser(user, STUDENT))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_type\":\"" + targetType + "\",\"target_id\":\"" + targetId + "\",\"reason\":\"SPAM\"}"));
    }

    private int reportsFiledOn(final UUID targetId) {
        return jdbc.queryForObject("SELECT count(*) FROM content_reports WHERE target_id = ?", Integer.class, targetId);
    }

    @Test
    void studentModeratorDoesNotSeeReportsOnAnUnreleasedResolution() throws Exception {
        seedUnreleasedResolutionReports();

        tray(moderator, STUDENT, "").andExpect(jsonPath(TOTAL).value(0)).andExpect(jsonPath("$.items").isEmpty());
        tray(moderator, STUDENT, "secreta").andExpect(jsonPath(TOTAL).value(0));
    }

    @Test
    void teacherSeesReportsOnAnUnreleasedResolution() throws Exception {
        seedUnreleasedResolutionReports();

        tray(teacher, STUDENT, "").andExpect(jsonPath(TOTAL).value(4));
        tray(teacher, STUDENT, "secreta").andExpect(jsonPath(TOTAL).value(4));
    }

    @Test
    void studentModeratorSeesThemOnceTheResolutionIsReleased() throws Exception {
        seedUnreleasedResolutionReports();
        release();

        tray(moderator, STUDENT, "").andExpect(jsonPath(TOTAL).value(4));
    }

    @Test
    void studentModeratorSeesReportsOnOtherContent() throws Exception {
        seedThread("QUESTION", null);
        seedReport("POST", postId);

        tray(moderator, STUDENT, "secreta").andExpect(jsonPath(TOTAL).value(1));
    }

    @Test
    void studentModeratorCannotResolveAReportOnAnUnreleasedResolution() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);
        final UUID report = seedReport("POST", postId);

        resolve(report).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, report))
                .isEqualTo("PENDING");
    }

    // The release is cached for a few minutes, so each test reads it once.
    @Test
    void studentModeratorResolvesTheReportOnceTheResolutionIsReleased() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);
        final UUID report = seedReport("POST", postId);
        release();

        resolve(report).andExpect(status().isOk());
    }

    private ResultActions moderate(final UUID user, final String route, final UUID target) throws Exception {
        return mvc.perform(post(BASE + route, target).with(asUser(user, STUDENT))
                .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"HIDE\",\"reason\":\"spam\"}"));
    }

    @Test
    void studentModeratorCannotModerateAnUnreleasedResolution() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);
        final UUID report = seedReport("POST", postId);

        moderate(moderator, "/posts/{id}/moderation", postId).andExpect(status().isNotFound());
        moderate(moderator, "/answers/{id}/moderation", answerId).andExpect(status().isNotFound());
        moderate(moderator, "/comments/{id}/moderation", commentId).andExpect(status().isNotFound());
        moderate(moderator, "/agent-notes/{id}/moderation", noteId).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/posts/{id}/moderation", postId).with(asUser(moderator, STUDENT))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CLOSE\",\"reason\":\"spam\",\"report_id\":\"" + report + "\"}"))
                .andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT is_hidden FROM post_answers WHERE id = ?", Boolean.class, answerId))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, report))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM moderation_audit_logs WHERE target_id IN (?, ?, ?, ?)",
                Integer.class, postId, answerId, commentId, noteId)).isZero();
    }

    @Test
    void staffOnlyActionsOnAnUnreleasedResolutionAreNotFoundForAStudentModerator() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);

        for (final String action : List.of("LOCK", "UNLOCK", "FEATURE")) {
            mvc.perform(post(BASE + "/posts/{id}/moderation", postId).with(asUser(moderator, STUDENT))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"action\":\"" + action + "\",\"reason\":\"spam\"}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void teacherModeratesAnUnreleasedResolution() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);

        moderate(teacher, "/answers/{id}/moderation", answerId).andExpect(status().isOk());
    }

    @Test
    void studentModeratorModeratesTheResolutionOnceItIsReleased() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);
        release();

        moderate(moderator, "/answers/{id}/moderation", answerId).andExpect(status().isOk());
    }

    @Test
    void studentModeratorStillModeratesOtherContent() throws Exception {
        seedThread("QUESTION", null);

        moderate(moderator, "/comments/{id}/moderation", commentId).andExpect(status().isOk());
    }

    @Test
    void reportingVisibleContentStillWorks() throws Exception {
        seedThread("QUESTION", null);

        file(reader, "POST", postId).andExpect(status().isCreated());
        file(reader, "ANSWER", answerId).andExpect(status().isCreated());
        file(reader, "COMMENT", commentId).andExpect(status().isCreated());
        file(reader, "AGENT_NOTE", noteId).andExpect(status().isCreated());
    }

    @Test
    void reportingAHiddenPostAnswers404UnlessTheReporterCanOpenIt() throws Exception {
        seedThread("QUESTION", null);
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", postId);

        file(reader, "POST", postId).andExpect(status().isNotFound());
        file(reader, "ANSWER", answerId).andExpect(status().isNotFound());
        file(reader, "COMMENT", commentId).andExpect(status().isNotFound());
        file(reader, "AGENT_NOTE", noteId).andExpect(status().isNotFound());
        file(author, "POST", postId).andExpect(status().isNotFound());
        assertThat(reportsFiledOn(postId)).isZero();

        file(moderator, "POST", postId).andExpect(status().isCreated());
    }

    @Test
    void reportingAnUnreleasedResolutionAnswers404UntilItsRelease() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);

        file(reader, "POST", postId).andExpect(status().isNotFound());
        file(moderator, "POST", postId).andExpect(status().isNotFound());
        assertThat(reportsFiledOn(postId)).isZero();

        file(author, "POST", postId).andExpect(status().isCreated());
    }

    @Test
    void reportingAReleasedResolutionWorks() throws Exception {
        seedThread("CHALLENGE_RESOLUTION", challengeId);
        release();

        file(reader, "POST", postId).andExpect(status().isCreated());
    }

    @Test
    void reportingHiddenContentAnswers404ToWhoeverCannotReadIt() throws Exception {
        seedThread("QUESTION", null);
        jdbc.update("UPDATE post_answers SET is_hidden = true WHERE id = ?", answerId);

        file(reader, "ANSWER", answerId).andExpect(status().isNotFound());
        file(reader, "COMMENT", commentId).andExpect(status().isNotFound());
        file(reader, "AGENT_NOTE", noteId).andExpect(status().isNotFound());
        file(author, "ANSWER", answerId).andExpect(status().isCreated());
        file(moderator, "COMMENT", commentId).andExpect(status().isCreated());
    }

    @Test
    void reportingWhatHangsFromADeletedAnswerAnswers404() throws Exception {
        seedThread("QUESTION", null);
        jdbc.update("UPDATE post_answers SET is_deleted = true WHERE id = ?", answerId);

        file(author, "COMMENT", commentId).andExpect(status().isNotFound());
        file(moderator, "AGENT_NOTE", noteId).andExpect(status().isNotFound());
    }
}
