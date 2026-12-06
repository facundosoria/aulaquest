package ar.edu.utn.frc.tup.p4.community.posts;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.integration.users.MiniProfileByIdRow;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserByIdResponse;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.ResourceAccessException;

/**
 * Author names in {@code GET /posts/{postId}} (HU-C5.1-T1) against PostgreSQL 16:
 * the post, its comment, both answers and the answer's comment are named with
 * one users-service call, and a users-service failure never breaks the thread.
 */
class ThreadAuthorNamesIT extends AbstractIntegrationTest {

    private final UUID asker = UUID.randomUUID();
    private final UUID postCommenter = UUID.randomUUID();
    private final UUID firstAnswerer = UUID.randomUUID();
    private final UUID secondAnswerer = UUID.randomUUID();
    private final UUID answerCommenter = UUID.randomUUID();
    private final Map<UUID, String> names = Map.of(asker, "Ana López", postCommenter, "Beto Díaz",
            firstAnswerer, "Carla Gómez", secondAnswerer, "Dante Ruiz", answerCommenter, "Eva Sosa");
    private final List<Boolean> transactionOpenDuringLookup = new ArrayList<>();
    private UUID postId;

    @BeforeEach
    void seedAThreadByFiveAuthors() {
        final UUID cohortId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        postId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Thread names", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", asker);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, ?, ?)", postId, cohortId, forumId, asker, "NullPointerException", "Detalle");
        final UUID firstAnswer = answer(firstAnswerer);
        answer(secondAnswerer);
        comment(cohortId, null, postCommenter);
        comment(cohortId, firstAnswer, answerCommenter);
        comment(cohortId, firstAnswer, asker);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenAnswer(call -> {
            transactionOpenDuringLookup.add(TransactionSynchronizationManager.isActualTransactionActive());
            return foundRows(call.getArgument(0));
        });
        when(usersClient.usersByIds(anyList(), any())).thenAnswer(call -> activeRows(call.getArgument(0)));
    }

    @Test
    void thePostAnswersAndAllCommentsAreNamedWithOneCall() throws Exception {
        final String body = thread();

        assertThat(authorsAt(body, "$.author")).containsExactly(Map.entry(asker, "Ana López"));
        assertThat(authorsAt(body, "$.comments[*].author")).containsExactly(Map.entry(postCommenter, "Beto Díaz"));
        assertThat(authorsAt(body, "$.answers[*].author")).containsOnly(
                Map.entry(firstAnswerer, "Carla Gómez"), Map.entry(secondAnswerer, "Dante Ruiz"));
        assertThat(authorsAt(body, "$.answers[*].comments[*].author")).containsOnly(
                Map.entry(answerCommenter, "Eva Sosa"), Map.entry(asker, "Ana López"));
        assertThat(JsonPath.<List<String>>read(body, "$.answers[*].author_user_id"))
                .containsOnly(firstAnswerer.toString(), secondAnswerer.toString());
        verify(usersClient, times(1)).miniProfilesByIds(argThat(ids -> Set.copyOf(ids).equals(names.keySet())
                && ids.size() == names.size()), any());
        verify(usersClient, never()).usersByIds(anyList(), any());
        assertThat(transactionOpenDuringLookup).as("users-service is called outside any transaction")
                .containsExactly(false);
    }

    @Test
    void everyAuthorOfTheThreadCarriesItsAvatar() throws Exception {
        final String body = thread();

        final List<Map<String, String>> authors = JsonPath.read(body, "$..author");
        assertThat(authors).hasSize(names.size() + 1).allSatisfy(author -> assertThat(author.get("avatar_url"))
                .isEqualTo(avatarOf(UUID.fromString(author.get("user_id")))));
    }

    @Test
    void usersDownDoesNotBreakTheThread() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenThrow(new ResourceAccessException("Read timed out"));
        when(usersClient.usersByIds(anyList(), any())).thenThrow(new ResourceAccessException("Read timed out"));

        final String body = thread();

        assertThat(JsonPath.<List<String>>read(body, "$..author.display_name"))
                .hasSize(names.size() + 1).containsOnly("Usuario");
    }

    @Test
    void createAnswerReturnsAuthorProfileAndDegradesGracefullyWhenUsersFails() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(asker, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta con autor esperado\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author.user_id").value(asker.toString()))
                .andExpect(jsonPath("$.author.display_name").value("Ana López"))
                .andExpect(jsonPath("$.author.avatar_url").value(avatarOf(asker)));

        when(usersClient.miniProfilesByIds(anyList(), any())).thenThrow(new ResourceAccessException("Service unreachable"));
        when(usersClient.usersByIds(anyList(), any())).thenThrow(new ResourceAccessException("Service unreachable"));

        final UUID uncachedUser = UUID.randomUUID();
        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(uncachedUser, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta cuando users falla\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author.user_id").value(uncachedUser.toString()))
                .andExpect(jsonPath("$.author.display_name").value("Usuario"));
    }

    private String thread() throws Exception {
        return mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(UUID.randomUUID(), "STUDENT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static Set<Map.Entry<UUID, String>> authorsAt(final String body, final String path) {
        final Object read = JsonPath.read(body, path);
        final List<Map<String, String>> authors = read instanceof List<?> list
                ? list.stream().map(ThreadAuthorNamesIT::author).toList()
                : List.of(author(read));
        return authors.stream()
                .map(author -> Map.entry(UUID.fromString(author.get("user_id")), author.get("display_name")))
                .collect(Collectors.toSet());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> author(final Object node) {
        return (Map<String, String>) node;
    }

    private List<MiniProfileByIdRow> foundRows(final List<UUID> ids) {
        return ids.stream().map(id -> {
            final String[] parts = names.get(id).split(" ");
            return new MiniProfileByIdRow(id, true, parts[0], parts[1], null, avatarOf(id));
        }).toList();
    }

    private static String avatarOf(final UUID id) {
        return "https://garage.test/avatars/" + id + "?sig=1";
    }

    private List<UserByIdResponse> activeRows(final List<UUID> ids) {
        return ids.stream().map(id -> {
            final String[] parts = names.get(id).split(" ");
            return new UserByIdResponse(id, true, parts[0], parts[1], "ACTIVE");
        }).toList();
    }

    private UUID answer(final UUID author) {
        final UUID answer = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answer, postId, author, "Usá Objects.requireNonNull");
        return answer;
    }

    private void comment(final UUID cohortId, final UUID answerId, final UUID author) {
        jdbc.update("INSERT INTO post_comments (cohort_id, post_id, answer_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?)", cohortId, postId, answerId, author, "Comentario");
    }
}
