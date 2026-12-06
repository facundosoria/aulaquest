package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

/**
 * The "help a classmate" block asks for {@code author_scope=students} (issue 257): questions are
 * published through the API, so the stored author role is what the feed filters on.
 */
class FeedAuthorScopeEndpointIT extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String STUDENT_QUESTION = "Pregunta de un alumno sin responder";
    private static final String PROFESSOR_QUESTION = "Pregunta de un docente sin responder";
    private static final String AUTHOR_SCOPE = "author_scope";
    private static final String TAB = "tab";

    private final UUID student = UUID.randomUUID();
    private final UUID professor = UUID.randomUUID();
    private UUID cohortId;
    private UUID forumId;

    @BeforeEach
    void seedCommunity() throws Exception {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Author scope endpoint community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", professor);
        when(cohortMembershipPort.findRole(cohortId, student)).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, professor)).thenReturn(Optional.of("PROFESSOR"));

        publish(student, "STUDENT", STUDENT_QUESTION);
        publish(professor, "PROFESSOR", PROFESSOR_QUESTION);
    }

    @Test
    void publishingStoresTheRoleOfTheAuthor() {
        assertThat(jdbc.queryForObject("SELECT author_role FROM posts WHERE title = ?", String.class,
                STUDENT_QUESTION)).isEqualTo("STUDENT");
        assertThat(jdbc.queryForObject("SELECT author_role FROM posts WHERE title = ?", String.class,
                PROFESSOR_QUESTION)).isEqualTo("PROFESSOR");
    }

    @Test
    void unansweredWithTheStudentsScopeListsOnlyTheStudentsQuestion() throws Exception {
        assertThat(titles(student, "STUDENT", TAB, "unanswered", AUTHOR_SCOPE, "students"))
                .containsExactly(STUDENT_QUESTION);
        assertThat(total(student, "STUDENT", TAB, "unanswered", AUTHOR_SCOPE, "students")).isEqualTo(1);
    }

    @Test
    void unansweredWithoutTheScopeListsBothQuestions() throws Exception {
        assertThat(titles(student, "STUDENT", TAB, "unanswered"))
                .containsExactlyInAnyOrder(STUDENT_QUESTION, PROFESSOR_QUESTION);
        assertThat(total(student, "STUDENT", TAB, "unanswered")).isEqualTo(2);
    }

    @Test
    void theStaffQuestionStaysInTheUnansweredTabOfTheFeed() throws Exception {
        assertThat(titles(professor, "PROFESSOR", TAB, "unanswered")).contains(PROFESSOR_QUESTION);
    }

    @Test
    void theScopeAppliesToEveryTab() throws Exception {
        assertThat(titles(student, "STUDENT", TAB, "recent", AUTHOR_SCOPE, "students"))
                .containsExactly(STUDENT_QUESTION);
    }

    @Test
    void anAnsweredStudentQuestionLeavesTheHelpBlockButStaysInAnsweredScope() throws Exception {
        jdbc.update("UPDATE posts SET answers_count = 1 WHERE title = ?", STUDENT_QUESTION);

        assertThat(titles(student, "STUDENT", TAB, "unanswered", AUTHOR_SCOPE, "students")).isEmpty();
        assertThat(titles(student, "STUDENT", TAB, "answered", AUTHOR_SCOPE, "students"))
                .containsExactly(STUDENT_QUESTION);
    }

    @Test
    void aPostWithoutStoredRoleIsKeptByTheStudentsScope() throws Exception {
        jdbc.update("UPDATE posts SET author_role = NULL WHERE title = ?", PROFESSOR_QUESTION);

        assertThat(titles(student, "STUDENT", TAB, "unanswered", AUTHOR_SCOPE, "students"))
                .containsExactlyInAnyOrder(STUDENT_QUESTION, PROFESSOR_QUESTION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"teachers", "all", "STUDENTS", "students,staff", ""})
    void anyOtherScopeIsRejectedWithTheSharedProblemContract(final String value) throws Exception {
        mvc.perform(get(feedPath()).param(AUTHOR_SCOPE, value).with(identity(student, "STUDENT"))
                        .with(IdentityRequests.withRequestId("author-scope-test")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.requestId").value("author-scope-test"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(AUTHOR_SCOPE)));
    }

    private void publish(final UUID author, final String role, final String title) throws Exception {
        mvc.perform(post("/api/community/forums/" + forumId + "/posts").with(identity(author, role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("title", title,
                                "content_markdown", "Sin respuestas todavia", "tags", List.of("java"),
                                "post_type", "QUESTION"))))
                .andExpect(status().isCreated());
    }

    private String feedPath() {
        return "/api/community/cohorts/" + cohortId + "/posts";
    }

    private RequestPostProcessor identity(final UUID user, final String role) {
        return IdentityRequests.asUser(user, role);
    }

    private List<String> titles(final UUID user, final String role, final String... params) throws Exception {
        return JsonPath.read(feed(user, role, params), "$.items[*].title");
    }

    private int total(final UUID user, final String role, final String... params) throws Exception {
        return JsonPath.read(feed(user, role, params), "$.total");
    }

    private String feed(final UUID user, final String role, final String... params) throws Exception {
        final var request = get(feedPath()).with(identity(user, role));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
