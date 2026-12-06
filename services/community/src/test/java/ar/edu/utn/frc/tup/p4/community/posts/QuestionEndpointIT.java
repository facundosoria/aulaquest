package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** Exercises question creation through HTTP against the real PostgreSQL schema. */
class QuestionEndpointIT extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final UUID userId = UUID.randomUUID();
    private UUID cohortId;
    private UUID forumId;

    @BeforeEach
    void seedForum() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Question test community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "Existing forum", UUID.randomUUID());
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("STUDENT"));
    }

    @Test
    void validQuestionReturnsCreatedPostAndPersistsCanonicalTags() throws Exception {
        final Map<String, Object> body = validRequest();
        body.put("tags", List.of(" Spring ", "SPRÍNG", "spring"));
        final String response = publish(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.forum_id").value(forumId.toString()))
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(userId.toString()))
                .andExpect(jsonPath("$.post_type").value("QUESTION"))
                .andExpect(jsonPath("$.title").value("How does Spring work?"))
                .andExpect(jsonPath("$.content_markdown").value("A **Markdown** question"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.score").value(0))
                .andExpect(jsonPath("$.answers_count").value(0))
                .andExpect(jsonPath("$.created_at").isString())
                .andExpect(jsonPath("$.tags.length()").value(1))
                .andExpect(jsonPath("$.tags[0].name").value("spring"))
                .andExpect(jsonPath("$.tags[0].normalized_name").value("spring"))
                .andExpect(jsonPath("$.tags[0].usage_count").value(1))
                .andReturn().getResponse().getContentAsString();
        final UUID postId = UUID.fromString(JSON.readTree(response).get("id").asString());
        assertThat(jdbc.queryForMap("SELECT title, content_markdown, status, author_user_id FROM posts WHERE id = ?",
                postId)).containsEntry("title", "How does Spring work?")
                .containsEntry("content_markdown", "A **Markdown** question")
                .containsEntry("status", "OPEN").containsEntry("author_user_id", userId);
        assertThat(count("post_tags")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT search_vector IS NOT NULL FROM posts WHERE id = ?",
                Boolean.class, postId)).isTrue();
    }

    @Test
    void publishQuestionWithEmptyTagsReturns201AndZeroTags() throws Exception {
        final Map<String, Object> body = validRequest();
        body.put("tags", List.of());
        publish(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.tags.length()").value(0));
        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("post_tags")).isZero();
    }

    @Test
    void publishQuestionWithNullTagsReturns201AndZeroTags() throws Exception {
        final Map<String, Object> body = validRequest();
        body.put("tags", null);
        publish(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.tags.length()").value(0));
        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("post_tags")).isZero();
    }

    @Test
    void publishQuestionWithOmittedTagsReturns201AndZeroTags() throws Exception {
        final Map<String, Object> body = validRequest();
        body.remove("tags");
        publish(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.tags.length()").value(0));
        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("post_tags")).isZero();
    }

    @Test
    void publishedQuestionIsReadableWithCanonicalTags() throws Exception {
        final Map<String, Object> body = validRequest();
        body.put("tags", List.of(" Spring ", "SPRÍNG", "Java"));
        final String response = publish(body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final String postId = JSON.readTree(response).get("id").asString();

        final String thread = mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId))
                .andExpect(jsonPath("$.forum_id").value(forumId.toString()))
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.title").value("How does Spring work?"))
                .andExpect(jsonPath("$.content_markdown").value("A **Markdown** question"))
                .andExpect(jsonPath("$.tags.length()").value(2))
                .andExpect(jsonPath("$.tags[0].name").value("java"))
                .andExpect(jsonPath("$.tags[1].name").value("spring"))
                .andExpect(jsonPath("$.tags[1].normalized_name").value("spring"))
                .andExpect(jsonPath("$.tags[1].usage_count").value(1))
                .andReturn().getResponse().getContentAsString();
        final String springTagId = JSON.readTree(thread).get("tags").get(1).get("id").asString();

        mvc.perform(get("/api/community/cohorts/{cohortId}/tags", cohortId).param("q", " SPRÍNG ")
                        .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(springTagId))
                .andExpect(jsonPath("$[0].name").value("spring"))
                .andExpect(jsonPath("$[0].normalized_name").value("spring"))
                .andExpect(jsonPath("$[0].usage_count").value(1));
    }

    @ParameterizedTest(name = "rejects invalid {0}: {2}")
    @MethodSource("invalidRequests")
    void validationReturns422WithJsonFieldNames(final String field, final Object invalid,
            final String label) throws Exception {
        final Map<String, Object> body = validRequest();
        body.put(field, invalid);
        final String errorField = field.equals("tags") && invalid instanceof List<?> list
                && !list.isEmpty() && list.size() <= 5 ? "tags[0]" : field;
        publish(body).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.requestId").value("question-test"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(errorField)));
        assertNoPublication();
    }

    static Stream<Arguments> invalidRequests() {
        return Stream.of(
                Arguments.of("title", null, "missing title"),
                Arguments.of("title", " ".repeat(10), "blank title"),
                Arguments.of("title", "\u00a0".repeat(10), "Unicode blank title"),
                Arguments.of("title", "x".repeat(9), "short title"),
                Arguments.of("title", "x".repeat(256), "long title"),
                Arguments.of("title", "Spring\u0000question", "NUL in title"),
                Arguments.of("content_markdown", null, "missing body"),
                Arguments.of("content_markdown", " \t\n ", "blank body"),
                Arguments.of("content_markdown", "\u00a0\u2003", "Unicode blank body"),
                Arguments.of("content_markdown", "x".repeat(30001), "long body"),
                Arguments.of("content_markdown", "Spring\u0000question", "NUL in body"),
                Arguments.of("tags", List.of("a", "b", "c", "d", "e", "f"), "too many tags"),
                Arguments.of("tags", List.of("spring", "spring", "spring", "spring", "spring", "spring"),
                        "raw count before deduplication"),
                Arguments.of("tags", java.util.Arrays.asList((String) null), "null tag"),
                Arguments.of("tags", List.of(" \u00a0 "), "blank tag"),
                Arguments.of("tags", List.of("\u0301"), "normalized empty tag"),
                Arguments.of("tags", List.of("x".repeat(51)), "long raw tag"),
                Arguments.of("tags", List.of("가".repeat(26)), "long normalized tag"),
                Arguments.of("tags", List.of("Spring\u0000boot"), "NUL in tag"),
                Arguments.of("post_type", null, "missing type"),
                Arguments.of("post_type", "ANNOUNCEMENT", "unsupported post type"),
                Arguments.of("post_type", "question", "wrong type"));
    }

    @ParameterizedTest
    @ValueSource(ints = {10, 255})
    void acceptsTitleBoundaries(final int length) throws Exception {
        final Map<String, Object> body = validRequest();
        body.put("title", "x".repeat(length));
        publish(body).andExpect(status().isCreated());
        assertThat(count("posts")).isEqualTo(1);
    }

    @Test
    void acceptsMaximumBodyFiveTagsAndFiftyUnicodeCharactersPerTag() throws Exception {
        final Map<String, Object> body = validRequest();
        body.put("content_markdown", "x".repeat(30000));
        body.put("tags", List.of("x".repeat(50), "😀".repeat(50), "a", "b", "c"));
        publish(body).andExpect(status().isCreated()).andExpect(jsonPath("$.tags.length()").value(5));
        assertThat(count("post_tags")).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    void cohortRolesWithCreatePermissionCanPublish(final String role) throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of(role));
        publish(validRequest()).andExpect(status().isCreated());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalStaffCanPublishWithoutMembership(final String role) throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.empty());
        mvc.perform(post(path()).with(IdentityRequests.asUser(userId, role))
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(validRequest())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.author_user_id").value(userId.toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR", "PROFESSOR_READ_ONLY"})
    void nonmembersCannotPublishEvenWithGlobalProfessorRole(final String role) throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.empty());
        mvc.perform(post(path()).with(IdentityRequests.asUser(userId, role))
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(validRequest())))
                .andExpect(status().isForbidden());
        assertNoPublication();
    }

    @Test
    void unknownMembershipRoleFailsClosed() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("UNKNOWN"));
        publish(validRequest()).andExpect(status().isForbidden());
        assertNoPublication();
    }

    @Test
    void archivedForumReturnsConflict() throws Exception {
        jdbc.update("UPDATE forums SET is_archived = true WHERE id = ?", forumId);
        publish(validRequest()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/forum-archived"));
        assertNoPublication();
    }

    @Test
    void communityReadOnlyReturnsItsSpecificConflict() throws Exception {
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);
        publish(validRequest()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
        assertNoPublication();
    }

    @Test
    void rechecksArchivalAfterRemoteMembershipLookup() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenAnswer(ignored -> {
            jdbc.update("UPDATE forums SET is_archived = true WHERE id = ?", forumId);
            return Optional.of("STUDENT");
        });
        publish(validRequest()).andExpect(status().isConflict());
        assertNoPublication();
    }

    @Test
    void missingForumAfterAuthorizationIsStillNotFound() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenAnswer(ignored -> {
            jdbc.update("DELETE FROM forums WHERE id = ?", forumId);
            return Optional.of("STUDENT");
        });
        publish(validRequest()).andExpect(status().isNotFound());
        assertNoPublication();
    }

    @Test
    void missingForumReturnsNotFound() throws Exception {
        forumId = UUID.randomUUID();
        publish(validRequest()).andExpect(status().isNotFound());
        assertNoPublication();
    }

    @Test
    void identityAndCohortComeFromGatewayAndForumInsteadOfRequestBody() throws Exception {
        final Map<String, Object> body = validRequest();
        body.put("author_user_id", UUID.randomUUID().toString());
        body.put("cohort_id", UUID.randomUUID().toString());
        body.put("forum_id", UUID.randomUUID().toString());
        body.put("status", "LOCKED");
        body.put("score", 999);
        publish(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.author_user_id").value(userId.toString()))
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.forum_id").value(forumId.toString()))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.score").value(0));
    }

    @Test
    void anonymousAndServiceCallersCannotPublish() throws Exception {
        final String body = JSON.writeValueAsString(validRequest());
        mvc.perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path()).with(IdentityRequests.asService("course-service"))
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        assertNoPublication();
    }

    @Test
    void preservesMarkdownForSafeRenderingByTheFrontend() throws Exception {
        final String markdown = "```java\nSystem.out.println(1);\n```\n<script>alert('x')</script>";
        final Map<String, Object> body = validRequest();
        body.put("content_markdown", markdown);
        publish(body).andExpect(status().isCreated()).andExpect(jsonPath("$.content_markdown").value(markdown));
        assertThat(jdbc.queryForObject("SELECT content_markdown FROM posts", String.class)).isEqualTo(markdown);
    }

    @Test
    void lateDatabaseFailureRollsBackPostNewTagsAndExistingTagIncrement() throws Exception {
        publish(validRequest()).andExpect(status().isCreated());
        jdbc.execute("""
                CREATE FUNCTION fail_question_tag() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.normalized_name = 'zz-fail' THEN
                        RAISE EXCEPTION 'Simulated tag storage failure';
                    END IF;
                    RETURN NEW;
                END $$
                """);
        try {
            jdbc.execute("CREATE TRIGGER fail_question_tag BEFORE INSERT ON tags "
                    + "FOR EACH ROW EXECUTE FUNCTION fail_question_tag()");
            final Map<String, Object> body = validRequest();
            body.put("tags", List.of("spring", "zz-fail"));
            publish(body).andExpect(status().isInternalServerError());
            assertThat(count("posts")).isEqualTo(1);
            assertThat(count("tags")).isEqualTo(1);
            assertThat(count("post_tags")).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT usage_count FROM tags", Integer.class)).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS fail_question_tag ON tags");
            jdbc.execute("DROP FUNCTION fail_question_tag()");
        }
    }

    @Test
    void concurrentHttpPublicationsReuseTheSameTag() throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            final List<java.util.concurrent.Future<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                tasks.add(executor.submit(() -> {
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent start timed out");
                    }
                    return publish(validRequest()).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (final var task : tasks) {
                assertThat(task.get(20, TimeUnit.SECONDS)).isEqualTo(201);
            }
        }
        assertThat(count("posts")).isEqualTo(2);
        assertThat(count("tags")).isEqualTo(1);
        assertThat(count("post_tags")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT usage_count FROM tags", Integer.class)).isEqualTo(2);
    }

    private ResultActions publish(final Map<String, Object> body) throws Exception {
        return mvc.perform(post(path()).with(IdentityRequests.asUser(userId, "STUDENT"))
                .with(IdentityRequests.withRequestId("question-test"))
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    private String path() {
        return "/api/community/forums/" + forumId + "/posts";
    }

    private static Map<String, Object> validRequest() {
        final Map<String, Object> body = new HashMap<>();
        body.put("title", "How does Spring work?");
        body.put("content_markdown", "A **Markdown** question");
        body.put("tags", List.of("Spring"));
        body.put("post_type", "QUESTION");
        return body;
    }

    private int count(final String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private void assertNoPublication() {
        assertThat(count("posts")).isZero();
        assertThat(count("tags")).isZero();
        assertThat(count("post_tags")).isZero();
    }
}
