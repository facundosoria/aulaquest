package ar.edu.utn.frc.tup.p4.community.forums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.forums.services.TagService;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Tests the complete tag contract against PostgreSQL and the real HTTP filters. */
class TagEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private TagService service;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID userId = UUID.randomUUID();
    private UUID cohortId;
    private UUID forumId;
    private TransactionTemplate transaction;

    @BeforeEach
    void seedCommunity() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        transaction = new TransactionTemplate(transactionManager);
        createCommunity(cohortId, forumId);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
    }

    @Test
    void normalizesAndReusesTagsWithoutCountingDuplicateInputsOrRetries() {
        final UUID first = publish(cohortId, forumId, List.of(" Spring ", "SPRÍNG", "spring"));
        transaction.executeWithoutResult(ignored -> service.assignToPost(first, List.of("spring")));
        publish(cohortId, forumId, List.of("spring"));

        assertThat(count("tags")).isEqualTo(1);
        assertThat(count("post_tags")).isEqualTo(2);
        assertThat(jdbc.queryForMap("SELECT name, normalized_name, usage_count, created_by_user_id FROM tags"))
                .containsEntry("name", "spring").containsEntry("normalized_name", "spring")
                .containsEntry("usage_count", 2).containsEntry("created_by_user_id", userId);
    }

    @Test
    void keepsTagsIsolatedBetweenCohorts() {
        final UUID otherCohort = UUID.randomUUID();
        final UUID otherForum = UUID.randomUUID();
        createCommunity(otherCohort, otherForum);
        publish(cohortId, forumId, List.of("Spring"));
        publish(otherCohort, otherForum, List.of("Spring"));
        assertThat(count("tags")).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT usage_count FROM tags", Integer.class)).containsOnly(1);
    }

    @Test
    void concurrentPostsAcquireOneNewTagAndBothCommit() throws Exception {
        concurrentlyPublish(List.of(" Spring "), List.of("SPRÍNG"));
        assertThat(count("posts")).isEqualTo(2);
        assertThat(count("tags")).isEqualTo(1);
        assertThat(count("post_tags")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT usage_count FROM tags", Integer.class)).isEqualTo(2);
    }

    @Test
    void concurrentPostsWithReversedTagOrderDoNotDeadlock() throws Exception {
        concurrentlyPublish(List.of("Spring", "Java"), List.of("Java", "Spring"));
        assertThat(count("tags")).isEqualTo(2);
        assertThat(count("post_tags")).isEqualTo(4);
        assertThat(jdbc.queryForList("SELECT usage_count FROM tags", Integer.class)).containsOnly(2);
    }

    @Test
    void rollbackRemovesPostNewTagAndCounterIncrement() {
        publish(cohortId, forumId, List.of("Spring"));
        assertThatThrownBy(() -> transaction.executeWithoutResult(ignored -> {
            final UUID post = insertPost(cohortId, forumId);
            service.assignToPost(post, List.of("Spring", "Java"));
            throw new IllegalStateException("Simulated post creation failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("tags")).isEqualTo(1);
        assertThat(count("post_tags")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT usage_count FROM tags", Integer.class)).isEqualTo(1);
    }

    @Test
    void requiresThePostCreationTransaction() {
        assertThatThrownBy(() -> service.assignToPost(UUID.randomUUID(), List.of("Spring")))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(count("tags")).isZero();
    }

    @Test
    void missingPostIsNotFoundAndDoesNotCreateTags() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(ignored ->
                service.assignToPost(UUID.randomUUID(), List.of("Spring"))))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> assertThat(((CommunityException) error).getStatus().value()).isEqualTo(404));
        assertThat(count("tags")).isZero();
    }

    @Test
    void rejectsInvalidTagListsWithoutPersistingAnything() {
        final List<List<String>> invalid = Arrays.asList(
                List.of("a", "b", "c", "d", "e", "f"), Arrays.asList("Spring", null),
                List.of(" \u00a0 "), List.of("\u0301"), List.of("x".repeat(51)));
        for (final List<String> names : invalid) {
            assertThatThrownBy(() -> publish(cohortId, forumId, names))
                    .isInstanceOf(CommunityException.class)
                    .satisfies(error -> assertThat(((CommunityException) error).getStatus().value()).isEqualTo(422));
        }
        assertThat(count("posts")).isZero();
        assertThat(count("tags")).isZero();
        assertThat(count("post_tags")).isZero();
    }

    @Test
    void acceptsFiveTagsAndFiftyCharacterNames() {
        publish(cohortId, forumId, List.of("x".repeat(50), "a", "b", "c", "d"));
        assertThat(count("post_tags")).isEqualTo(5);
    }

    @Test
    void publishWithoutTagsPersistsPostWithoutTags() {
        final UUID first = publish(cohortId, forumId, List.of());
        final UUID second = publish(cohortId, forumId, null);

        assertThat(count("posts")).isEqualTo(2);
        assertThat(count("tags")).isZero();
        assertThat(count("post_tags")).isZero();
        assertThat(service.findPostTags(first)).isEmpty();
        assertThat(service.findPostTags(second)).isEmpty();
    }

    @Test
    void readOnlyCommunityRejectsAssignmentButAllowsAutocomplete() throws Exception {
        publish(cohortId, forumId, List.of("Spring"));
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);
        assertThatThrownBy(() -> publish(cohortId, forumId, List.of("Java")))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> assertThat(((CommunityException) error).getType())
                        .isEqualTo("community-read-only"));
        assertThat(count("posts")).isEqualTo(1);
        mvc.perform(get(path()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("spring"));
    }

    @Test
    void autocompleteNormalizesPrefixAndReturnsStableSnakeCaseFields() throws Exception {
        final UUID id = seedTag(cohortId, "spring-boot", 7);
        seedTag(cohortId, "spring-data", 2);
        seedTag(cohortId, "java-spring", 20);
        mvc.perform(get(path()).param("q", " SPRÍNG b ")
                        .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].name").value("spring-boot"))
                .andExpect(jsonPath("$[0].normalized_name").value("spring-boot"))
                .andExpect(jsonPath("$[0].usage_count").value(7));
    }

    @Test
    void autocompleteLimitsToTwentyOrdersByUsageAndThenNameAndIsolatesCohorts() throws Exception {
        for (int i = 0; i < 25; i++) {
            seedTag(cohortId, String.format("tag-%02d", i), i < 2 ? 100 : i);
        }
        final UUID otherCohort = UUID.randomUUID();
        createCommunity(otherCohort, UUID.randomUUID());
        seedTag(otherCohort, "foreign-tag", 999);
        mvc.perform(get(path()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(20))
                .andExpect(jsonPath("$[0].name").value("tag-00"))
                .andExpect(jsonPath("$[1].name").value("tag-01"))
                .andExpect(jsonPath("$[2].usage_count").value(24))
                .andExpect(jsonPath("$[19].usage_count").value(7));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " \u00a0 \t "})
    void blankQueryReturnsPopularTags(final String query) throws Exception {
        seedTag(cohortId, "spring", 1);
        mvc.perform(get(path()).param("q", query).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"%", "_", "!", "C++", "C#"})
    void queryTreatsSqlWildcardsAndProgrammingPunctuationLiterally(final String query) throws Exception {
        seedTag(cohortId, query.toLowerCase(java.util.Locale.ROOT) + "example", 1);
        seedTag(cohortId, "something-else", 100);
        mvc.perform(get(path()).param("q", query).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void unmatchedQueryReturnsEmptyArray() throws Exception {
        seedTag(cohortId, "spring", 1);
        mvc.perform(get(path()).param("q", "java").with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void rejectsOverlongAndAccentOnlyQueriesWithSharedProblemContract() throws Exception {
        for (final String query : List.of("x".repeat(51), "\u0301")) {
            mvc.perform(get(path()).param("q", query)
                            .with(IdentityRequests.asUser(userId, "STUDENT"))
                            .with(IdentityRequests.withRequestId("tag-query-test")))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                    .andExpect(jsonPath("$.requestId").value("tag-query-test"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    void recognizedCohortMembersCanRead(final String role) throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of(role));
        mvc.perform(get(path()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR", "PROFESSOR_READ_ONLY"})
    void globalTeacherRolesDoNotBypassCohortMembership(final String role) throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.empty());
        mvc.perform(get(path()).with(IdentityRequests.asUser(userId, role)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    void unrecognizedMembershipIsDenied() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("UNKNOWN"));
        mvc.perform(get(path()).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void authorizedGlobalRolesBypassRemoteMembership(final String role) throws Exception {
        mvc.perform(get(path()).with(IdentityRequests.asUser(userId, role)))
                .andExpect(status().isOk());
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    void missingCommunityIsProvisionedForAnAuthorizedMemberAndReturnsNoSuggestions() throws Exception {
        final UUID fresh = UUID.randomUUID();
        when(courseClient.getCohort(eq(fresh), any()))
                .thenReturn(new CourseClient.CourseCohort(UUID.randomUUID(), null, "ACTIVE", TestOrganizations.ORGANIZATION_ID));

        mvc.perform(get("/api/community/cohorts/{id}/tags", fresh)
                        .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        assertThat(jdbc.queryForList("SELECT name FROM cohort_communities WHERE cohort_id = ?",
                String.class, fresh)).containsExactly("Comunidad de la cohorte");
    }

    @Test
    void missingCommunityOfANonMemberIsForbiddenAndProvisionsNothing() throws Exception {
        final UUID fresh = UUID.randomUUID();
        when(cohortMembershipPort.findRole(fresh, userId)).thenReturn(Optional.empty());

        mvc.perform(get("/api/community/cohorts/{id}/tags", fresh)
                        .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM cohort_communities WHERE cohort_id = ?",
                Integer.class, fresh)).isZero();
        verifyNoInteractions(courseClient);
    }

    @Test
    void cohortUnknownToCourseReturnsNotFoundForAuthorizedCaller() throws Exception {
        final UUID missing = UUID.randomUUID();
        doThrow(CommunityException.notFound("La cohorte " + missing + " no existe"))
                .when(courseClient).getCohort(eq(missing), any());

        mvc.perform(get("/api/community/cohorts/{id}/tags", missing)
                        .with(IdentityRequests.asUser(userId, "ADMIN")))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedAndServiceCallersCannotReadTags() throws Exception {
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        mvc.perform(get(path()).with(IdentityRequests.asService("course-service")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(cohortMembershipPort);
    }

    private String path() {
        return "/api/community/cohorts/" + cohortId + "/tags";
    }

    private void createCommunity(final UUID cohort, final UUID forum) {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohort, UUID.randomUUID(), "Tag test community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forum, cohort, "General", userId);
    }

    private UUID insertPost(final UUID cohort, final UUID forum) {
        final UUID post = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                        + "VALUES (?, ?, ?, ?, ?, ?)", post, cohort, forum, userId, "A test question", "Some content");
        return post;
    }

    private UUID publish(final UUID cohort, final UUID forum, final List<String> names) {
        return transaction.execute(ignored -> {
            final UUID post = insertPost(cohort, forum);
            service.assignToPost(post, names);
            return post;
        });
    }

    private UUID seedTag(final UUID cohort, final String name, final int usage) {
        final UUID tag = UUID.randomUUID();
        jdbc.update("INSERT INTO tags (id, cohort_id, name, normalized_name, usage_count, created_by_user_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?)", tag, cohort, name, name, usage, userId);
        return tag;
    }

    private int count(final String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private void concurrentlyPublish(final List<String> first, final List<String> second) throws Exception {
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            final var tasks = List.of(first, second).stream().map(names -> executor.submit(() -> {
                transaction.executeWithoutResult(ignored -> {
                    final UUID post = insertPost(cohortId, forumId);
                    ready.countDown();
                    try {
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Concurrent test start timed out");
                        }
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(error);
                    }
                    service.assignToPost(post, names);
                });
            })).toList();
            try {
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                start.countDown();
            }
            for (final var task : tasks) {
                task.get(20, TimeUnit.SECONDS);
            }
        }
    }
}
