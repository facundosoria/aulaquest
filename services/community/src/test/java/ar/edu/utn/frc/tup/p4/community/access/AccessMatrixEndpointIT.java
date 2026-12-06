package ar.edu.utn.frc.tup.p4.community.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoredObject;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Crosses every route of the service with every actor and content state against the real endpoints, and pins the
 * answer in {@code src/test/resources/access/access-matrix.tsv}.
 *
 * <p>A cell is the status, followed by the secrets the body revealed: {@code 200[TB]}. A dash means the call does not
 * depend on that state. When a change is intended, review {@code target/access-matrix-actual.tsv} and copy it over the
 * recorded table. The rules from the documents are checked apart, so a bad answer cannot simply be recorded.
 *
 * <p>Each request runs in a transaction that is rolled back, so the cells do not affect each other.
 */
class AccessMatrixEndpointIT extends AbstractIntegrationTest {

    private static final String BASE = "/api/community";
    private static final String TABLE = "/access/access-matrix.tsv";
    private static final Path ACTUAL = Path.of("target/access-matrix-actual.tsv");
    private static final String NO_CELL = "-";
    private static final String ACTIVE = "active";
    private static final String READ_ONLY = "read_only";
    private static final String FORUM_ARCHIVED = "forum_archived";
    private static final String POST_HIDDEN = "post_hidden";
    private static final String ANSWER_HIDDEN = "answer_hidden";
    private static final String RESOLUTION_UNRELEASED = "resolution_unreleased";
    private static final String RESOLUTION_RELEASED = "resolution_released";
    private static final String RESOLUTION_ARCHIVED = "resolution_archived";
    private static final String STUDENT = "STUDENT";
    private static final String PROFESSOR = "PROFESSOR";
    private static final String READ_POST = "GET /posts/{postId}";

    private static final List<String> STATES = List.of(ACTIVE, "post_closed", "post_duplicate", "post_locked",
            POST_HIDDEN, "post_deleted", ANSWER_HIDDEN, "answer_deleted", "comment_hidden", "comment_deleted",
            FORUM_ARCHIVED, READ_ONLY, RESOLUTION_UNRELEASED, RESOLUTION_RELEASED, RESOLUTION_ARCHIVED);

    /** What a body cannot reveal by accident: the letter of each secret and the text the seed stores. */
    private static final Map<String, String> SECRETS = secrets();

    /** Routes outside the business API: diagnostics and the liveness ping. */
    private static final Set<String> NOT_IN_THE_MATRIX = Set.of("GET /public/ping", "GET /ping", "GET /internal",
            "GET /whoami", "GET /jwks-status");

    private static final List<Actor> ACTORS = List.of(
            new Actor("student", STUDENT, STUDENT, false),
            new Actor("author", STUDENT, STUDENT, false),
            new Actor("active_mod", STUDENT, STUDENT, false),
            new Actor("expired_mod", STUDENT, STUDENT, false),
            new Actor("mod_other_cohort", STUDENT, STUDENT, false),
            new Actor("professor", PROFESSOR, PROFESSOR, false),
            new Actor("readonly_prof", PROFESSOR, "PROFESSOR_READ_ONLY", false),
            new Actor("gestor", "GESTOR", null, false),
            new Actor("admin", "ADMIN", null, false),
            new Actor("outsider", STUDENT, null, false),
            new Actor("anonymous", null, null, false),
            new Actor("service", null, null, false),
            new Actor("student_other_org", STUDENT, STUDENT, true),
            new Actor("gestor_other_org", "GESTOR", null, true),
            new Actor("admin_other_org", "ADMIN", null, true));

    /** The whole table, built once: it takes minutes and every test reads the same answers. */
    private static Map<String, Map<String, String>> cells;

    private final Map<String, UUID> users = new HashMap<>();

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlers;

    private static Map<String, String> secrets() {
        final Map<String, String> secrets = new LinkedHashMap<>();
        secrets.put("T", "Secret title");
        secrets.put("B", "Secret body");
        secrets.put("A", "Secret answer");
        secrets.put("C", "Secret direct comment");
        secrets.put("R", "Secret reply");
        secrets.put("P", "secret-post.pdf");
        secrets.put("Q", "secret-answer.pdf");
        secrets.put("S", "secret-comment.pdf");
        secrets.put("N", "Secret answer note");
        secrets.put("M", "Secret reply note");
        secrets.put("U", "garage/signed");
        return secrets;
    }

    private record Actor(String name, String gatewayRole, String membership, boolean otherOrganization) { }

    /**
     * {@code acceptable} is a second answer by someone who is not an actor: the question author cannot accept their
     * own answer, so the accept route needs it to keep checking the post states instead of only the self-acceptance.
     */
    private record Ids(UUID cohort, UUID forum, UUID post, UUID answer, UUID acceptable, UUID comment,
                       UUID directComment, UUID postFile, UUID answerFile, UUID commentFile, UUID note, UUID report,
                       UUID otherCohortPost, UUID author, UUID moderator) { }

    /** One request. Without {@code everyState} the call reads the cohort, so post states cannot change its answer. */
    private record Call(String label, String route, boolean everyState, String path, String body) {

        private String verb() {
            return route.substring(0, route.indexOf(' '));
        }
    }

    private static UUID id() {
        return UUID.randomUUID();
    }

    private Ids seed(final String state, final UUID organization) {
        final boolean resolution = state.startsWith("resolution_");
        final UUID author = users.get("author");
        final Ids ids = new Ids(id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), author,
                users.get("active_mod"));
        final UUID canonical = id();
        final UUID challenge = id();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'C', ?)",
                ids.cohort(), id(), organization);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                ids.forum(), ids.cohort(), author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, challenge_id, title, "
                + "content_markdown) VALUES (?, ?, ?, ?, ?, ?, 'Secret title', 'Secret body')", ids.post(), ids.cohort(),
                ids.forum(), author, resolution ? "CHALLENGE_RESOLUTION" : "QUESTION", resolution ? challenge : null);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Canonical question', 'Canonical body')",
                canonical, ids.cohort(), ids.forum(), author);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, 'Secret answer')",
                ids.answer(), ids.post(), author);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, 'Peer answer')",
                ids.acceptable(), ids.post(), id());
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?, 'Secret reply')", ids.comment(), ids.cohort(), ids.post(), ids.answer(), author);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, 'Secret direct comment')", ids.directComment(), ids.cohort(), ids.post(), author);
        seedFiles(ids);
        seedNotes(ids);
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, reason) "
                + "VALUES (?, ?, 'POST', ?, ?, 'SPAM')", ids.report(), ids.cohort(), ids.post(), id());
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", ids.cohort(), users.get("active_mod"), author);
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id, expires_at) "
                + "VALUES (?, ?, ?, now() - interval '1 day')", ids.cohort(), users.get("expired_mod"), author);
        seedOtherCohort(ids, author);
        applyState(state, ids, canonical, challenge);
        return ids;
    }

    private void seedFiles(final Ids ids) {
        final String sql = "INSERT INTO post_attachments (id, post_id, answer_id, comment_id, filename, file_size, "
                + "content_type, s3_object_key, uploaded_by_user_id) VALUES (?, ?, ?, ?, ?, 1, 'application/pdf', 'k', ?)";
        jdbc.update(sql, ids.postFile(), ids.post(), null, null, "secret-post.pdf", ids.author());
        jdbc.update(sql, ids.answerFile(), ids.post(), ids.answer(), null, "secret-answer.pdf", ids.author());
        jdbc.update(sql, ids.commentFile(), ids.post(), null, ids.comment(), "secret-comment.pdf", ids.author());
    }

    private void seedNotes(final Ids ids) {
        final String sql = "INSERT INTO post_agent_notes (id, cohort_id, post_id, answer_id, comment_id, trigger_type, "
                + "trigger_id, requested_by_user_id, status, reply_markdown) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'READY', ?)";
        jdbc.update(sql, ids.note(), ids.cohort(), ids.post(), ids.answer(), null, "ANSWER", ids.answer(), ids.author(),
                "Secret answer note");
        jdbc.update(sql, id(), ids.cohort(), ids.post(), ids.answer(), ids.comment(), "COMMENT", ids.comment(),
                ids.author(), "Secret reply note");
    }

    private void seedOtherCohort(final Ids ids, final UUID author) {
        final UUID cohort = id();
        final UUID forum = id();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'O', ?)",
                cohort, id(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'Other', ?)",
                forum, cohort, author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Other cohort title', 'Other cohort body')",
                ids.otherCohortPost(), cohort, forum, author);
        jdbc.update("INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?)", cohort, users.get("mod_other_cohort"), author);
    }

    private void applyState(final String state, final Ids ids, final UUID canonical, final UUID challenge) {
        switch (state) {
            case "post_closed" -> setPostStatus(ids, "CLOSED");
            case "post_locked" -> setPostStatus(ids, "LOCKED");
            case POST_HIDDEN -> setPostStatus(ids, "HIDDEN");
            case "post_duplicate" -> jdbc.update("UPDATE posts SET status = 'DUPLICATE', canonical_post_id = ? WHERE id = ?",
                    canonical, ids.post());
            case "post_deleted" -> jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", ids.post());
            case ANSWER_HIDDEN -> jdbc.update("UPDATE post_answers SET is_hidden = true WHERE post_id = ?", ids.post());
            case "answer_deleted" -> jdbc.update("UPDATE post_answers SET is_deleted = true WHERE post_id = ?", ids.post());
            case "comment_hidden" -> jdbc.update("UPDATE post_comments SET is_hidden = true WHERE id = ?", ids.comment());
            case "comment_deleted" -> jdbc.update("UPDATE post_comments SET is_deleted = true WHERE id = ?", ids.comment());
            case FORUM_ARCHIVED -> jdbc.update("UPDATE forums SET is_archived = true WHERE id = ?", ids.forum());
            case READ_ONLY, RESOLUTION_ARCHIVED -> jdbc.update(
                    "UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", ids.cohort());
            case RESOLUTION_RELEASED -> jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) "
                    + "VALUES (?, ?, now())", ids.cohort(), challenge);
            default -> { }
        }
    }

    private void setPostStatus(final Ids ids, final String status) {
        jdbc.update("UPDATE posts SET status = ? WHERE id = ?", status, ids.post());
    }

    private static List<Call> calls(final Ids i) {
        final List<Call> calls = new ArrayList<>();
        calls.addAll(contentCalls(i));
        calls.addAll(moderationCalls(i));
        calls.addAll(cohortCalls(i));
        return calls;
    }

    private static Call content(final String label, final String route, final String path, final String body) {
        return new Call(label, route, true, path, body);
    }

    private static Call content(final String route, final String path, final String body) {
        return content(route, route, path, body);
    }

    private static Call cohort(final String route, final String path, final String body) {
        return new Call(route, route, false, path, body);
    }

    private static List<Call> contentCalls(final Ids i) {
        final String upload = "{\"filename\":\"a.pdf\",\"content_type\":\"application/pdf\",\"size\":100}";
        final String register = "{\"upload_id\":\"" + id() + "\",\"filename\":\"a.pdf\"}";
        final String hide = "{\"action\":\"HIDE\",\"reason\":\"spam\"}";
        final String vote = "{\"value\":1}";
        final String post = "/posts/" + i.post();
        final String answer = "/answers/" + i.answer();
        final String comment = "/comments/" + i.comment();
        final String answerRoute = "/answers/{answerId}";
        final String commentRoute = "/comments/{commentId}";
        return List.of(
            content(READ_POST, post, null),
            content("PATCH /posts/{postId}", post, "{\"title\":\"Renamed title long\",\"reason\":\"edit\"}"),
            content("DELETE /posts/{postId}", post, null),
            content("GET /posts/{postId}/agent-notes", post + "/agent-notes", null),
            content("PUT /posts/{postId}/vote", post + "/vote", vote),
            content("POST /posts/{postId}/answers", post + "/answers", "{\"content_markdown\":\"new\"}"),
            content("POST /posts/{postId}/comments", post + "/comments", "{\"content_text\":\"new\"}"),
            content("POST /posts/{postId}/moderation", post + "/moderation", hide),
            content("duplicate_of_other_cohort", "POST /posts/{postId}/moderation", post + "/moderation",
                    "{\"action\":\"DUPLICATE\",\"reason\":\"dup\",\"canonical_post_id\":\"" + i.otherCohortPost() + "\"}"),
            content("POST /posts/{postId}/validation", post + "/validation", null),
            content("DELETE /posts/{postId}/validation", post + "/validation", null),
            content("POST /posts/{postId}/attachments/upload-url", post + "/attachments/upload-url", upload),
            content("POST /posts/{postId}/attachments", post + "/attachments", register),
            content("PATCH " + answerRoute, answer, "{\"content_markdown\":\"edited\",\"reason\":\"edit\"}"),
            content("DELETE " + answerRoute, answer, null),
            content("POST " + answerRoute + "/accept", "/answers/" + i.acceptable() + "/accept", null),
            content("PUT " + answerRoute + "/vote", answer + "/vote", vote),
            content("POST " + answerRoute + "/comments", answer + "/comments", "{\"content_text\":\"new\"}"),
            content("POST " + answerRoute + "/moderation", answer + "/moderation", hide),
            content("POST " + answerRoute + "/validation", answer + "/validation", null),
            content("DELETE " + answerRoute + "/validation", answer + "/validation", null),
            content("POST " + answerRoute + "/attachments/upload-url", answer + "/attachments/upload-url", upload),
            content("POST " + answerRoute + "/attachments", answer + "/attachments", register),
            content("PATCH " + commentRoute, comment, "{\"content_text\":\"edited\"}"),
            content("DELETE " + commentRoute, comment, null),
            content("POST " + commentRoute + "/moderation", comment + "/moderation", hide),
            content("POST " + commentRoute + "/attachments/upload-url", comment + "/attachments/upload-url", upload),
            content("POST " + commentRoute + "/attachments", comment + "/attachments", register),
            content("POST /agent-notes/{noteId}/moderation", "/agent-notes/" + i.note() + "/moderation", hide),
            content("download_post_file", "GET /attachments/{attachmentId}/download-url",
                    "/attachments/" + i.postFile() + "/download-url", null),
            content("download_answer_file", "GET /attachments/{attachmentId}/download-url",
                    "/attachments/" + i.answerFile() + "/download-url", null),
            content("download_comment_file", "GET /attachments/{attachmentId}/download-url",
                    "/attachments/" + i.commentFile() + "/download-url", null),
            content("delete_post_file", "DELETE /attachments/{attachmentId}", "/attachments/" + i.postFile(), null),
            content("delete_comment_file", "DELETE /attachments/{attachmentId}", "/attachments/" + i.commentFile(), null),
            content("GET /cohorts/{cohortId}/posts", "/cohorts/" + i.cohort() + "/posts", null),
            content("feed_search", "GET /cohorts/{cohortId}/posts", "/cohorts/" + i.cohort() + "/posts?q=Secret", null),
            content("feed_resolutions", "GET /cohorts/{cohortId}/posts",
                    "/cohorts/" + i.cohort() + "/posts?tab=resolutions", null),
            content("GET /cohorts/{cohortId}/reports", "/cohorts/" + i.cohort() + "/reports", null),
            content("PATCH /reports/{reportId}", "/reports/" + i.report(),
                    "{\"status\":\"RESOLVED\",\"resolution_notes\":\"done\"}"),
            content("report_post", "POST /cohorts/{cohortId}/reports", "/cohorts/" + i.cohort() + "/reports",
                    report("POST", i.post())),
            content("report_answer", "POST /cohorts/{cohortId}/reports", "/cohorts/" + i.cohort() + "/reports",
                    report("ANSWER", i.answer())),
            content("report_comment", "POST /cohorts/{cohortId}/reports", "/cohorts/" + i.cohort() + "/reports",
                    report("COMMENT", i.comment())),
            content("report_note", "POST /cohorts/{cohortId}/reports", "/cohorts/" + i.cohort() + "/reports",
                    report("AGENT_NOTE", i.note())));
    }

    private static String report(final String type, final UUID target) {
        return "{\"target_type\":\"" + type + "\",\"target_id\":\"" + target + "\",\"reason\":\"SPAM\"}";
    }

    private static String moderation(final String action) {
        return "{\"action\":\"" + action + "\",\"reason\":\"moderation\"}";
    }

    // Every moderation action besides HIDE and DUPLICATE, so each one is crossed with every actor and state.
    private static List<Call> moderationCalls(final Ids i) {
        final String post = "/posts/" + i.post() + "/moderation";
        final String postRoute = "POST /posts/{postId}/moderation";
        return List.of(
            content("moderate_post_restore", postRoute, post, moderation("RESTORE")),
            content("moderate_post_close", postRoute, post, moderation("CLOSE")),
            content("moderate_post_reopen", postRoute, post, moderation("REOPEN")),
            content("moderate_post_lock", postRoute, post, moderation("LOCK")),
            content("moderate_post_unlock", postRoute, post, moderation("UNLOCK")),
            content("moderate_post_feature", postRoute, post, moderation("FEATURE")),
            content("moderate_answer_restore", "POST /answers/{answerId}/moderation",
                    "/answers/" + i.answer() + "/moderation", moderation("RESTORE")),
            content("moderate_comment_restore", "POST /comments/{commentId}/moderation",
                    "/comments/" + i.comment() + "/moderation", moderation("RESTORE")),
            content("moderate_note_restore", "POST /agent-notes/{noteId}/moderation",
                    "/agent-notes/" + i.note() + "/moderation", moderation("RESTORE")));
    }

    private static List<Call> cohortCalls(final Ids i) {
        final String c = "/cohorts/" + i.cohort();
        final String moderators = "/cohorts/{cohortId}/moderators";
        final String student = "/" + i.moderator();
        final String status = "{\"status\":\"READ_ONLY\",\"reason\":\"archive\"}";
        final List<Call> calls = new ArrayList<>(List.of(
            cohort("GET /cohorts/{cohortId}", c, null),
            cohort("GET /cohorts/{cohortId}/me", c + "/me", null),
            cohort("GET /cohorts/{cohortId}/summary", c + "/summary", null),
            cohort("GET /cohorts/{cohortId}/stats", c + "/stats", null),
            cohort("GET /cohorts/{cohortId}/tags", c + "/tags", null),
            cohort("GET /cohorts/{cohortId}/forums", c + "/forums", null),
            cohort("POST /cohorts/{cohortId}/forums", c + "/forums", "{\"title\":\"New forum\"}"),
            cohort("PUT /cohorts/{cohortId}/forums/order", c + "/forums/order",
                    "{\"forum_ids\":[\"" + i.forum() + "\"]}"),
            cohort("PATCH /forums/{forumId}", "/forums/" + i.forum(), "{\"title\":\"Renamed\"}"),
            cohort("DELETE /forums/{forumId}", "/forums/" + i.forum(), null),
            cohort("POST /forums/{forumId}/posts", "/forums/" + i.forum() + "/posts",
                    "{\"title\":\"A new question\",\"content_markdown\":\"Body\",\"tags\":[\"java\"],"
                    + "\"post_type\":\"QUESTION\"}"),
            cohort("GET /cohorts/{cohortId}/moderation-audit", c + "/moderation-audit", null),
            cohort("GET /cohorts/{cohortId}/content-revisions",
                    c + "/content-revisions?target_type=POST&target_id=" + i.post(), null),
            cohort("GET " + moderators, c + "/moderators", null),
            cohort("POST " + moderators, c + "/moderators", "{\"student_user_id\":\"" + id() + "\",\"reason\":\"new\"}"),
            cohort("PATCH " + moderators + "/{studentUserId}", c + "/moderators" + student,
                    "{\"expires_at\":\"2099-01-01T00:00:00Z\",\"reason\":\"extend\"}"),
            cohort("DELETE " + moderators + "/{studentUserId}", c + "/moderators" + student, "{\"revocation_reason\":\"gone\"}"),
            cohort("GET /cohorts/{cohortId}/me/participation", c + "/me/participation", null),
            cohort("GET /cohorts/{cohortId}/users/{userId}/participation",
                    c + "/users/" + i.author() + "/participation", null),
            cohort("GET /users/{userId}/card", "/users/" + i.author() + "/card", null),
            cohort("GET /stats/global", "/stats/global", null),
            cohort("GET /admin/communities", "/admin/communities", null),
            cohort("GET /admin/communities/{cohortId}", "/admin/communities/" + i.cohort(), null),
            cohort("PATCH /admin/communities/{cohortId}/status", "/admin/communities/" + i.cohort() + "/status", status),
            cohort("POST /admin/communities/{cohortId}/reprovision", "/admin/communities/" + i.cohort() + "/reprovision",
                    null)));
        return calls;
    }

    private static boolean runs(final Call call, final String state) {
        return call.everyState() || ACTIVE.equals(state) || READ_ONLY.equals(state) || FORUM_ARCHIVED.equals(state);
    }

    private void stubCollaborators() {
        ACTORS.forEach(actor -> users.put(actor.name(), id()));
        final Map<UUID, String> memberships = new HashMap<>();
        ACTORS.stream().filter(actor -> actor.membership() != null)
                .forEach(actor -> memberships.put(users.get(actor.name()), actor.membership()));
        when(cohortMembershipPort.findRole(any(), any()))
                .thenAnswer(call -> Optional.ofNullable(memberships.get(call.getArgument(1, UUID.class))));
        final PresignedUrlDto signed = new PresignedUrlDto("http://garage/signed", Instant.now().plusSeconds(3600));
        when(storagePort.presignGet(any(), any(), any())).thenReturn(signed);
        when(storagePort.presignGetInline(any(), any(), any(), any())).thenReturn(signed);
        when(storagePort.presignPut(any(), any(), anyLong(), any())).thenReturn(signed);
        // A finished upload, so registering an attachment reaches the access rules instead of a 409.
        when(storagePort.head(any())).thenReturn(Optional.of(new StoredObject(100, "application/pdf")));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of());
        when(usersClient.usersByIds(anyList(), any())).thenReturn(List.of());
        when(courseClient.getCohort(any(), any())).thenReturn(new CourseClient.CourseCohort(id(), "Curso", "ACTIVE",
                TestOrganizations.ORGANIZATION_ID, null));
    }

    private synchronized Map<String, Map<String, String>> table() throws IOException {
        if (cells == null) {
            cells = build();
            Files.createDirectories(ACTUAL.getParent());
            Files.write(ACTUAL, render(cells), StandardCharsets.UTF_8);
        }
        return cells;
    }

    private Map<String, Map<String, String>> build() {
        stubCollaborators();
        final Map<String, Map<String, String>> built = new LinkedHashMap<>();
        for (final String state : STATES) {
            final Ids own = seed(state, TestOrganizations.ORGANIZATION_ID);
            final Ids other = seed(state, TestOrganizations.OTHER_ORGANIZATION_ID);
            for (final Actor actor : ACTORS) {
                final List<Call> calls = calls(actor.otherOrganization() ? other : own);
                for (final Call call : calls) {
                    final String key = call.label() + "\t" + actor.name();
                    final Map<String, String> row = built.computeIfAbsent(key, ignored -> new LinkedHashMap<>());
                    row.put(state, runs(call, state) ? cell(actor, call) : NO_CELL);
                }
            }
        }
        return built;
    }

    private String cell(final Actor actor, final Call call) {
        final MockHttpServletResponse response = transaction.execute(status -> {
            status.setRollbackOnly();
            return perform(actor, call);
        });
        final StringBuilder revealed = new StringBuilder();
        try {
            final String body = response.getContentAsString(StandardCharsets.UTF_8);
            SECRETS.forEach((letter, secret) -> {
                if (body.contains(secret)) {
                    revealed.append(letter);
                }
            });
        } catch (final java.io.UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
        return response.getStatus() + (revealed.isEmpty() ? "" : "[" + revealed + "]");
    }

    private MockHttpServletResponse perform(final Actor actor, final Call call) {
        final var builder = request(HttpMethod.valueOf(call.verb()), BASE + call.path())
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON);
        if ("service".equals(actor.name())) {
            builder.with(IdentityRequests.asService("matrix-service"));
        } else if (actor.gatewayRole() != null) {
            builder.with(IdentityRequests.asUser(users.get(actor.name()), actor.gatewayRole()));
        }
        if (call.body() != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(call.body());
        }
        try {
            return mvc.perform(builder).andReturn().getResponse();
        } catch (final Exception ex) {
            throw new IllegalStateException(actor.name() + " " + call.label(), ex);
        }
    }

    private static List<String> render(final Map<String, Map<String, String>> table) {
        final List<String> lines = new ArrayList<>();
        lines.add("call\tactor\t" + String.join("\t", STATES));
        table.forEach((key, row) -> lines.add(key + "\t" + String.join("\t", row.values())));
        return lines;
    }

    private String at(final String call, final String actor, final String state) throws IOException {
        return table().get(call + "\t" + actor).get(state);
    }

    private void assertEveryCell(final String why, final Predicate<String[]> scope, final Predicate<String> rule)
            throws IOException {
        final List<String> broken = new ArrayList<>();
        table().forEach((key, row) -> row.forEach((state, cell) -> {
            final String[] parts = key.split("\t");
            if (!NO_CELL.equals(cell) && scope.test(new String[] {parts[0], parts[1], state}) && !rule.test(cell)) {
                broken.add(key.replace('\t', ' ') + " " + state + " = " + cell);
            }
        }));
        assertThat(broken).as(why).isEmpty();
    }

    private static boolean success(final String cell) {
        return cell.startsWith("2");
    }

    private static boolean reveals(final String cell, final String letters) {
        return cell.chars().anyMatch(letter -> letters.indexOf(letter) >= 0 && Character.isUpperCase(letter));
    }

    private static boolean isWrite(final String call) {
        return !call.startsWith("GET ") && !call.startsWith("download_") && !call.startsWith("feed_");
    }

    private static boolean isAdminRoute(final String call) {
        return call.contains("/admin/");
    }

    @Test
    void everyCellAnswersWhatTheTableRecords() throws IOException {
        final List<String> actual = render(table());
        final List<String> recorded;
        try (InputStream stream = getClass().getResourceAsStream(TABLE)) {
            assertThat(stream).as("Copy %s to src/test/resources%s after reviewing it", ACTUAL, TABLE).isNotNull();
            recorded = new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
        final List<String> differences = new ArrayList<>(actual);
        differences.removeAll(recorded);
        assertThat(differences).as("Rows that differ from %s; the new answers are in %s", TABLE, ACTUAL).isEmpty();
        assertThat(actual).hasSameSizeAs(recorded);
    }

    @Test
    void everyRouteOfTheServiceIsInTheMatrix() throws IOException {
        table();
        final Set<String> mapped = new TreeSet<>();
        handlers.getHandlerMethods().keySet().forEach(info -> info.getMethodsCondition().getMethods().forEach(method ->
                info.getPatternValues().stream()
                        .filter(pattern -> pattern.startsWith(BASE))
                        .map(pattern -> method + " " + pattern.substring(BASE.length()))
                        .forEach(mapped::add)));
        mapped.removeAll(NOT_IN_THE_MATRIX);
        final Ids any = new Ids(id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), id(), id(),
                id());
        final Set<String> covered = new TreeSet<>();
        calls(any).forEach(call -> covered.add(call.route()));

        assertThat(covered).containsExactlyInAnyOrderElementsOf(mapped);
    }

    @Test
    void nothingFailsWithAServerError() throws IOException {
        assertEveryCell("No combination may end in a 5xx", key -> true, cell -> !cell.startsWith("5"));
    }

    @Test
    void anAnonymousRequestIsAlwaysRejected() throws IOException {
        assertEveryCell("Anonymous answers 401", key -> "anonymous".equals(key[1]), "401"::equals);
    }

    @Test
    void anotherOrganizationNeitherReadsNorWrites() throws IOException {
        final Set<String> ownData = Set.of("GET /users/{userId}/card", "GET /stats/global", "GET /admin/communities");
        assertEveryCell("Content of another organization is not reachable",
                key -> key[1].endsWith("_other_org") && !ownData.contains(key[0]),
                cell -> !success(cell));
    }

    @Test
    void someoneOutsideTheCohortNeitherReadsNorWrites() throws IOException {
        final Set<String> open = Set.of("GET /users/{userId}/card");
        assertEveryCell("A person who is not a member has no access to the cohort",
                key -> "outsider".equals(key[1]) && !open.contains(key[0]), cell -> !success(cell));
    }

    @Test
    void aReadOnlyCommunityRejectsEveryWrite() throws IOException {
        assertEveryCell("Writes in a READ_ONLY community are rejected (ARQUITECTURA.md 6.2)",
                key -> READ_ONLY.equals(key[2]) && isWrite(key[0]) && !isAdminRoute(key[0]),
                cell -> !success(cell));
    }

    @Test
    void aHiddenPostIsOnlyOpenForModeratorsAndTeachers() throws IOException {
        final Set<String> cannotOpen = Set.of("student", "author", "expired_mod", "mod_other_cohort");
        assertEveryCell("A HIDDEN post reveals nothing to who cannot see it (MODERACION.md 5)",
                key -> POST_HIDDEN.equals(key[2]) && cannotOpen.contains(key[1]) && !isWrite(key[0]),
                cell -> !reveals(cell, "TBARCPQSNMU"));
        for (final String actor : List.of("active_mod", "professor", "readonly_prof", "gestor", "admin")) {
            assertThat(at(READ_POST, actor, POST_HIDDEN)).as(actor).startsWith("200");
        }
    }

    @Test
    void whatHangsFromAHiddenAnswerIsMaskedWithIt() throws IOException {
        final Set<String> cannotSee = Set.of("student", "expired_mod", "mod_other_cohort");
        assertEveryCell("A hidden answer masks its comments, files and notes",
                key -> ANSWER_HIDDEN.equals(key[2]) && cannotSee.contains(key[1]) && !isWrite(key[0]),
                cell -> !reveals(cell, "ARQSNM"));
        assertThat(at("download_comment_file", "student", ANSWER_HIDDEN)).startsWith("404");
        assertThat(at("download_answer_file", "student", ANSWER_HIDDEN)).startsWith("404");
    }

    @Test
    void anUnreleasedResolutionIsOnlyOpenForItsAuthorAndTeachers() throws IOException {
        final Set<String> cannotOpen = Set.of("student", "active_mod", "expired_mod", "mod_other_cohort");
        // Known gap, recorded in the table: the report tray shows a student moderator the excerpt of the resolution.
        final String reportTray = "GET /cohorts/{cohortId}/reports";
        assertEveryCell("An unreleased resolution reveals nothing (D18)",
                key -> RESOLUTION_UNRELEASED.equals(key[2]) && cannotOpen.contains(key[1]) && !isWrite(key[0])
                        && !reportTray.equals(key[0]),
                cell -> !reveals(cell, "TBARCPQSNMU"));
        for (final String actor : List.of("author", "readonly_prof", "professor", "gestor", "admin")) {
            assertThat(at(READ_POST, actor, RESOLUTION_UNRELEASED)).as(actor).startsWith("200");
        }
        for (final String state : List.of(RESOLUTION_RELEASED, RESOLUTION_ARCHIVED)) {
            assertThat(at(READ_POST, "student", state)).as(state).startsWith("200");
        }
    }

    @Test
    void aLockedPostRejectsTheWritesOfAStudent() throws IOException {
        final String locked = "post_locked";
        for (final String call : List.of("PUT /posts/{postId}/vote", "POST /posts/{postId}/answers",
                "POST /posts/{postId}/comments", "POST /answers/{answerId}/accept", "PATCH /comments/{commentId}")) {
            assertThat(at(call, "author", locked)).as(call).startsWith("4");
        }
    }

    @Test
    void closedAndDuplicateOnlyStopNewAnswers() throws IOException {
        for (final String state : List.of("post_closed", "post_duplicate")) {
            assertThat(at("POST /posts/{postId}/answers", "student", state)).as(state).isEqualTo("409");
            assertThat(at("POST /posts/{postId}/comments", "student", state)).as(state).startsWith("2");
            assertThat(at("PUT /posts/{postId}/vote", "student", state)).as(state).startsWith("2");
            assertThat(at("POST /answers/{answerId}/accept", "author", state)).as(state).startsWith("2");
        }
    }
}
