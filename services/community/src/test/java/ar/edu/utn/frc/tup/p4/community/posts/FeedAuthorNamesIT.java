package ar.edu.utn.frc.tup.p4.community.posts;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.integration.users.MiniProfileByIdRow;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserByIdResponse;
import ar.edu.utn.frc.tup.p4.community.integration.users.UsersClient;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.ResourceAccessException;

/**
 * Author names and avatars in the feed (HU-C5.1-T1, HU-C5.2-T1) against
 * PostgreSQL 16: one batch per page, reused from the cache, and a users-service
 * failure that never breaks the listing. users-service is the mocked {@link UsersClient}; its HTTP
 * contract is covered by {@code UsersClientTest}.
 */
class FeedAuthorNamesIT extends AbstractIntegrationTest {

    private static final int POSTS = 20;

    private final UUID viewer = UUID.randomUUID();
    private final List<UUID> authors = IntStream.range(0, 8).mapToObj(i -> UUID.randomUUID()).toList();
    private final List<Boolean> transactionOpenDuringLookup = new ArrayList<>();
    private UUID cohortId;

    @BeforeEach
    void seedTwentyPostsByEightAuthors() {
        cohortId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Author names", TestOrganizations.ORGANIZATION_ID);
        final UUID forum = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forum, cohortId, "General", viewer);
        for (int i = 0; i < POSTS; i++) {
            jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, "
                    + "created_at) VALUES (?, ?, ?, ?, ?, ?, now() - make_interval(mins => ?))",
                    UUID.randomUUID(), cohortId, forum, authors.get(i % authors.size()), "Post " + i, "Body", i);
        }
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(usersClient.miniProfilesByIds(anyList(), any())).thenAnswer(call -> {
            transactionOpenDuringLookup.add(TransactionSynchronizationManager.isActualTransactionActive());
            return foundRows(call.getArgument(0));
        });
        when(usersClient.usersByIds(anyList(), any())).thenAnswer(call -> activeRows(call.getArgument(0)));
    }

    @Test
    void aPageOfTwentyPostsByEightAuthorsResolvesEveryNameInOneCall() throws Exception {
        mvc.perform(get(path()).with(asViewer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(POSTS))
                .andExpect(jsonPath("$.items[0].author.user_id").value(authors.get(0).toString()))
                .andExpect(jsonPath("$.items[0].author.display_name").value("Autor 0"))
                .andExpect(jsonPath("$.items[0].author.avatar_url").value(avatarOf(authors.get(0))))
                .andExpect(jsonPath("$.items[9].author.user_id").value(authors.get(1).toString()))
                .andExpect(jsonPath("$.items[9].author.display_name").value("Autor 1"))
                .andExpect(jsonPath("$.items[9].author.avatar_url").value(avatarOf(authors.get(1))));

        verify(usersClient, times(1)).miniProfilesByIds(argThat(ids -> ids.size() == authors.size()
                && new HashSet<>(ids).containsAll(authors)), any());
        verify(usersClient, never()).usersByIds(anyList(), any());

        assertThat(transactionOpenDuringLookup).as("users-service is called outside any transaction")
                .containsExactly(false);
    }

    @Test
    void theNextPageWithinTheTtlReusesTheCachedNames() throws Exception {
        displayNames();
        assertThat(displayNames()).hasSize(POSTS).doesNotContain("Usuario");

        verify(usersClient, times(1)).miniProfilesByIds(anyList(), any());
    }

    @Test
    void usersDownDoesNotBreakTheFeed() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenThrow(new ResourceAccessException("Connection refused"));
        when(usersClient.usersByIds(anyList(), any())).thenThrow(new ResourceAccessException("Connection refused"));

        mvc.perform(get(path()).with(asViewer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(POSTS))
                .andExpect(jsonPath("$.items[0].author.user_id").value(authors.get(0).toString()));
        assertThat(displayNames()).hasSize(POSTS).containsOnly("Usuario");
    }

    @Test
    void withoutTheBatchTheFeedKeepsTheNamesWithoutAvatars() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenThrow(new ResourceAccessException("403 Forbidden"));

        mvc.perform(get(path()).with(asViewer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].author.display_name").value("Autor 0"))
                .andExpect(jsonPath("$.items[0].author.avatar_url").value(nullValue()));
        verify(usersClient, times(1)).usersByIds(anyList(), any());
    }

    @Test
    void unknownAndDeactivatedAuthorsGetPlaceholders() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenAnswer(call -> call.<List<UUID>>getArgument(0).stream()
                .map(id -> new MiniProfileByIdRow(id, false, null, null, null, null)).toList());
        when(usersClient.usersByIds(anyList(), any())).thenAnswer(call -> {
            final List<UUID> ids = call.getArgument(0);
            return ids.stream().map(id -> id.equals(authors.get(0))
                    ? new UserByIdResponse(id, false, null, null, null)
                    : new UserByIdResponse(id, true, "Bea", "Ruiz", "DEACTIVATED")).toList();
        });

        mvc.perform(get(path()).with(asViewer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].author.display_name").value("Usuario desconocido"))
                .andExpect(jsonPath("$.items[1].author.display_name").value("Usuario desactivado"));
    }

    private List<String> displayNames() throws Exception {
        final String body = mvc.perform(get(path()).with(asViewer())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.items[*].author.display_name");
    }

    private List<MiniProfileByIdRow> foundRows(final List<UUID> ids) {
        return ids.stream().map(id -> new MiniProfileByIdRow(id, true, "Autor", String.valueOf(authors.indexOf(id)),
                null, avatarOf(id))).toList();
    }

    private static String avatarOf(final UUID id) {
        return "https://garage.test/avatars/" + id + "?sig=1";
    }

    private List<UserByIdResponse> activeRows(final List<UUID> ids) {
        return ids.stream().map(id -> new UserByIdResponse(id, true, "Autor", String.valueOf(authors.indexOf(id)),
                "ACTIVE")).toList();
    }

    private String path() {
        return "/api/community/cohorts/" + cohortId + "/posts";
    }

    private RequestPostProcessor asViewer() {
        return IdentityRequests.asUser(viewer, "STUDENT");
    }
}
