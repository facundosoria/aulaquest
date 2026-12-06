package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.ChallengeWindow;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Feed and search (HU-C2.3-T1, T2, T4) against PostgreSQL 16 and the real filters.
 *
 * <p>Base dataset, cohort-wide "recent" order for a student who authored none of
 * the hidden posts: EXCEPTION (30 min ago), BEANS (40), RECURSION (50), PINNED (60).
 * HIDDEN (bob, 10 min), DELETED (alice, 5 min) and FOREIGN (other cohort, 1 min)
 * must never reach her.
 */
class FeedEndpointIT extends AbstractIntegrationTest {

    private static final String EXCEPTION = "Excepción en el controlador";
    private static final String BEANS = "Spring beans lifecycle";
    private static final String RECURSION = "Recursion basics";
    private static final String PINNED = "Reglas del foro";
    private static final String HIDDEN = "Pregunta moderada";
    private static final String DELETED = "Pregunta borrada";
    private static final String FOREIGN = "Excepción en otra cohorte";
    private static final String RESOLUTION = "Mi resolución del desafío";
    private static final String STREAMS = "Duda sobre streams";

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID teacher = UUID.randomUUID();
    private UUID cohortId;
    private UUID forumA;
    private UUID forumB;
    private UUID beansId;
    private UUID exceptionId;

    @BeforeEach
    void seedDataset() {
        cohortId = UUID.randomUUID();
        forumA = createCommunity(cohortId, "General");
        forumB = insertForum(cohortId, "Spring");
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        final UUID recursion = insertPost(forumA, alice, RECURSION, "Como pienso un caso base", 50);
        set(recursion, "score", 5);
        tag(recursion, "java");

        beansId = insertPost(forumB, alice, BEANS, "Cuando se crea un bean singleton", 40);
        set(beansId, "score", 10);
        set(beansId, "answers_count", 2);
        tag(beansId, "spring");
        tag(beansId, "java");
        answer(beansId, true, false);
        answer(beansId, false, false);

        exceptionId = insertPost(forumB, alice, EXCEPTION,
                "Me tira una excepción NullPointer en un controlador de Spring", 30);
        set(exceptionId, "score", 1);
        set(exceptionId, "answers_count", 1);
        tag(exceptionId, "spring");
        answer(exceptionId, false, false);

        final UUID pinned = insertPost(forumA, teacher, PINNED, "Lean antes de preguntar", 60);
        set(pinned, "is_featured", true);

        final UUID hidden = insertPost(forumA, bob, HIDDEN, "Otra excepcion parecida", 10);
        set(hidden, "status", "HIDDEN");
        set(hidden, "score", 3);

        final UUID deleted = insertPost(forumA, alice, DELETED, "Una excepción que ya resolví", 5);
        set(deleted, "is_deleted", true);

        final UUID otherCohort = UUID.randomUUID();
        insertPostIn(otherCohort, createCommunity(otherCohort, "General"), alice, FOREIGN, "excepción", 1);
    }

    // --- HU-C2.3-T1: tabs, forum, tag, pagination -------------------------------------------

    @Test
    void recentIsTheDefaultTabNewestFirstAndExcludesHiddenDeletedAndOtherCohorts() throws Exception {
        mvc.perform(get(path()).with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(4));
        assertThat(titles(asStudent(alice))).containsExactly(EXCEPTION, BEANS, RECURSION, PINNED);
        assertThat(titles(asStudent(alice), "tab", "recent")).containsExactly(EXCEPTION, BEANS, RECURSION, PINNED);
    }

    @Test
    void popularOrdersByScoreThenByRecency() throws Exception {
        set(exceptionId, "score", 10);
        assertThat(titles(asStudent(alice), "tab", "popular")).containsExactly(EXCEPTION, BEANS, RECURSION, PINNED);
    }

    @Test
    void unansweredListsOnlyPostsWithoutAnswers() throws Exception {
        assertThat(titles(asStudent(alice), "tab", "unanswered")).containsExactly(RECURSION, PINNED);
    }

    @Test
    void answeredListsOnlyVisiblePostsWithAnswersWithCoherentTotalAndPages() throws Exception {
        final UUID hiddenAnswered = insertPost(forumB, bob, "Pregunta moderada respondida", "excepcion", 20);
        set(hiddenAnswered, "status", "HIDDEN");
        set(hiddenAnswered, "answers_count", 1);
        mvc.perform(get(path()).param("tab", "answered").param("size", "1").with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
        assertThat(titles(asStudent(alice), "tab", "answered")).containsExactly(EXCEPTION, BEANS);
        assertThat(titles(asStudent(alice), "tab", "answered", "size", "1", "page", "1")).containsExactly(BEANS);
    }

    @Test
    void answeredCombinesWithForumTagAndQuery() throws Exception {
        assertThat(titles(asStudent(alice), "tab", "answered", "forum_id", forumA.toString())).isEmpty();
        assertThat(titles(asStudent(alice), "tab", "answered", "forum_id", forumB.toString()))
                .containsExactly(EXCEPTION, BEANS);
        assertThat(titles(asStudent(alice), "tab", "answered", "tag", "java")).containsExactly(BEANS);
        assertThat(titles(asStudent(alice), "tab", "answered", "q", "excepcion")).containsExactly(EXCEPTION);
    }

    @Test
    void featuredListsOnlyFeaturedPosts() throws Exception {
        assertThat(titles(asStudent(alice), "tab", "featured")).containsExactly(PINNED);
    }

    @Test
    void featuredPostsComeFirstInsideAForumButNotAcrossTheCohort() throws Exception {
        assertThat(titles(asStudent(alice), "forum_id", forumA.toString())).containsExactly(PINNED, RECURSION);
        assertThat(titles(asStudent(alice), "forum_id", forumA.toString(), "tab", "popular"))
                .containsExactly(PINNED, RECURSION);
        assertThat(titles(asStudent(alice), "forum_id", forumB.toString())).containsExactly(EXCEPTION, BEANS);
        assertThat(titles(asStudent(alice))).endsWith(PINNED);
    }

    @Test
    void tagFilterUsesTheCanonicalTagName() throws Exception {
        assertThat(titles(asStudent(alice), "tag", "spring")).containsExactly(EXCEPTION, BEANS);
        assertThat(titles(asStudent(alice), "tag", " SPRÍNG ")).containsExactly(EXCEPTION, BEANS);
        assertThat(titles(asStudent(alice), "tag", "java")).containsExactly(BEANS, RECURSION);
        assertThat(titles(asStudent(alice), "tag", "python")).isEmpty();
        assertThat(titles(asStudent(alice), "tag", "spring", "tab", "popular")).containsExactly(BEANS, EXCEPTION);
    }

    @Test
    void multipleTagsMatchOnlyThePostsThatHaveAllOfThem() throws Exception {
        assertThat(titles(asStudent(alice), "tag", "java", "tag", "spring")).containsExactly(BEANS);
        assertThat(titles(asStudent(alice), "tag", "java", "tag", "python")).isEmpty();
    }

    @Test
    void repeatedTagsDifferingOnlyInCaseCountOnce() throws Exception {
        assertThat(titles(asStudent(alice), "tag", "Java", "tag", "java")).containsExactly(BEANS, RECURSION);
    }

    @Test
    void aTagWithACommaIsOneTagWhetherAloneOrNextToAnother() throws Exception {
        final UUID operators = insertPost(forumA, alice, "Operadores en C", "texto sobre operadores", 20);
        tag(operators, "c,c++");
        tag(operators, "java");

        assertThat(titles(asStudent(alice), "tag", "c,c++")).containsExactly("Operadores en C");
        assertThat(titles(asStudent(alice), "tag", "c,c++", "tag", "java")).containsExactly("Operadores en C");
    }

    @Test
    void multiTagFilterPaginatesAndCountsConsistently() throws Exception {
        mvc.perform(get(path()).param("tag", "java", "spring").param("size", "1").with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(path()).param("tag", "java").param("size", "1").param("page", "1").with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void fiveTagsAreAcceptedAndSixAreRejected() throws Exception {
        mvc.perform(get(path()).param("tag", "a", "b", "c", "d", "e").with(asStudent(alice)))
                .andExpect(status().isOk());
        mvc.perform(get(path()).param("tag", "a", "b", "c", "d", "e", "f").with(asStudent(alice)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    @Test
    void accentOnlyTagAmongValidOnesIsRejectedAndABlankOneIsIgnored() throws Exception {
        mvc.perform(get(path()).param("tag", "java", "\u0301").with(asStudent(alice)))
                .andExpect(status().isUnprocessableContent());
        assertThat(titles(asStudent(alice), "tag", "java", "tag", "  ")).containsExactly(BEANS, RECURSION);
    }

    @Test
    void paginationReturnsTheRequestedSliceAndTheTotal() throws Exception {
        assertThat(titles(asStudent(alice), "size", "3")).containsExactly(EXCEPTION, BEANS, RECURSION);
        assertThat(titles(asStudent(alice), "size", "3", "page", "1")).containsExactly(PINNED);
        mvc.perform(get(path()).param("size", "3").param("page", "2").with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(3))
                .andExpect(jsonPath("$.total").value(4));
        assertThat(titles(asStudent(alice), "tag", "java", "size", "1", "page", "1")).containsExactly(RECURSION);
    }

    @Test
    void feedIncludesMyVoteForEachPostAccordingToCurrentViewer() throws Exception {
        jdbc.update("INSERT INTO post_votes (post_id, user_id, vote_value) VALUES (?, ?, ?)", beansId, alice, 1);
        jdbc.update("INSERT INTO post_votes (post_id, user_id, vote_value) VALUES (?, ?, ?)", exceptionId, alice, -1);

        mvc.perform(get(path()).with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.title == '" + BEANS + "')].my_vote").value(contains(1)))
                .andExpect(jsonPath("$.items[?(@.title == '" + EXCEPTION + "')].my_vote").value(contains(-1)))
                .andExpect(jsonPath("$.items[?(@.title == '" + RECURSION + "')].my_vote").value(contains(0)));

        mvc.perform(get(path()).with(asStudent(bob)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.title == '" + BEANS + "')].my_vote").value(contains(0)))
                .andExpect(jsonPath("$.items[?(@.title == '" + EXCEPTION + "')].my_vote").value(contains(0)))
                .andExpect(jsonPath("$.items[?(@.title == '" + RECURSION + "')].my_vote").value(contains(0)));
    }

    @Test
    void itemsCarryTheListingContractInSnakeCase() throws Exception {
        answer(exceptionId, true, true);
        mvc.perform(get(path()).param("forum_id", forumB.toString()).with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].id").value(beansId.toString()))
                .andExpect(jsonPath("$.items[1].forum_id").value(forumB.toString()))
                .andExpect(jsonPath("$.items[1].post_type").value("QUESTION"))
                .andExpect(jsonPath("$.items[1].title").value(BEANS))
                .andExpect(jsonPath("$.items[1].status").value("OPEN"))
                .andExpect(jsonPath("$.items[1].author.user_id").value(alice.toString()))
                .andExpect(jsonPath("$.items[1].tags[*].name").value(contains("java", "spring")))
                .andExpect(jsonPath("$.items[1].tags[0].normalized_name").value("java"))
                .andExpect(jsonPath("$.items[1].tags[0].usage_count").isNumber())
                .andExpect(jsonPath("$.items[1].score").value(10))
                .andExpect(jsonPath("$.items[1].answers_count").value(2))
                .andExpect(jsonPath("$.items[1].is_featured").value(false))
                .andExpect(jsonPath("$.items[1].has_accepted_answer").value(true))
                .andExpect(jsonPath("$.items[1].created_at").isString())
                .andExpect(jsonPath("$.items[1].content_markdown").doesNotExist())
                .andExpect(jsonPath("$.items[0].title").value(EXCEPTION))
                .andExpect(jsonPath("$.items[0].has_accepted_answer").value(false));
    }

    @Test
    void itemsCarryTheirAttachmentsWithPreviewUrlsOnlyForImages() throws Exception {
        when(storagePort.presignGet(any(), eq(Duration.ofHours(1)), anyString())).thenAnswer(call ->
                new PresignedUrlDto("http://s3/" + call.getArgument(0) + "?sig", Instant.now().plusSeconds(3600)));
        final UUID chart = attach(beansId, "Chart.PNG", 2);
        final UUID spec = attach(beansId, "spec.pdf", 1);
        final UUID photo = attach(exceptionId, "trace.jpg", 1);

        mvc.perform(get(path()).param("forum_id", forumB.toString()).with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(exceptionId.toString()))
                .andExpect(jsonPath("$.items[0].attachments[*].id").value(contains(photo.toString())))
                .andExpect(jsonPath("$.items[0].attachments[0].preview_url").value("http://s3/key/" + photo + "?sig"))
                .andExpect(jsonPath("$.items[1].attachments[*].id").value(contains(chart.toString(), spec.toString())))
                .andExpect(jsonPath("$.items[1].attachments[0].filename").value("Chart.PNG"))
                .andExpect(jsonPath("$.items[1].attachments[0].file_size").value(10))
                .andExpect(jsonPath("$.items[1].attachments[0].preview_url").value("http://s3/key/" + chart + "?sig"))
                .andExpect(jsonPath("$.items[1].attachments[1].preview_url").value(nullValue()))
                .andExpect(jsonPath("$.items[1].attachments[1].content_type").doesNotExist());
        mvc.perform(get(path()).param("forum_id", forumA.toString()).with(asStudent(alice)))
                .andExpect(jsonPath("$.items[0].attachments").isArray())
                .andExpect(jsonPath("$.items[0].attachments").isEmpty());
    }

    // --- Visibility of hidden and deleted posts (T1, T4) ------------------------------------

    @Test
    void studentDoesNotSeeAnotherStudentsHiddenPost() throws Exception {
        assertThat(titles(asStudent(alice))).doesNotContain(HIDDEN);
        assertThat(titles(asStudent(alice), "tab", "popular")).doesNotContain(HIDDEN);
        assertThat(titles(asStudent(alice), "forum_id", forumA.toString())).doesNotContain(HIDDEN);
    }

    // HU-C6.2-T15: a hidden post leaves every listing, for every viewer; teachers and
    // student moderators open it only by its thread.
    @Test
    void authorDoesNotSeeTheirOwnHiddenPost() throws Exception {
        assertThat(titles(asStudent(bob))).containsExactly(EXCEPTION, BEANS, RECURSION, PINNED);
        mvc.perform(get(path()).with(asStudent(bob)))
                .andExpect(jsonPath("$.total").value(4));
    }

    @Test
    void deletedPostsAreExcludedEvenForTheirAuthorAndForTeachers() throws Exception {
        assertThat(titles(asStudent(alice))).doesNotContain(DELETED);
        assertThat(titles(IdentityRequests.asUser(teacher, "ADMIN"))).doesNotContain(DELETED);
        assertThat(titles(IdentityRequests.asUser(teacher, "ADMIN"), "q", "resolví")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    void cohortTeachersDoNotGetHiddenPostsInRecentOrPopular(final String role) throws Exception {
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of(role));
        assertThat(titles(IdentityRequests.asUser(teacher, "PROFESSOR")))
                .containsExactly(EXCEPTION, BEANS, RECURSION, PINNED);
        assertThat(titles(IdentityRequests.asUser(teacher, "PROFESSOR"), "tab", "popular")).doesNotContain(HIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    void globalAdminAndGestorBypassMembershipButDoNotGetHiddenPosts(final String role) throws Exception {
        assertThat(titles(IdentityRequests.asUser(teacher, role))).doesNotContain(HIDDEN, DELETED, FOREIGN);
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    void currentStudentModeratorsDoNotGetHiddenPostsInAnyTab() throws Exception {
        assignModerator(cohortId, alice, null, false);
        assertThat(titles(asStudent(alice))).containsExactly(EXCEPTION, BEANS, RECURSION, PINNED);
        for (final String tab : List.of("popular", "unanswered", "answered", "featured")) {
            assertThat(titles(asStudent(alice), "tab", tab)).doesNotContain(HIDDEN);
        }
    }

    // --- HU-C2.3-T2: Spanish full-text search -----------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"excepcion", "EXCEPCIÓN", "Excepción", "excepciones"})
    void spanishSearchIgnoresAccentsAndCase(final String query) throws Exception {
        assertThat(titles(asStudent(alice), "q", query)).containsExactly(EXCEPTION);
    }

    @Test
    void searchOrdersByRelevanceBeforeRecency() throws Exception {
        insertPost(forumA, alice, STREAMS, "Aparece una excepción al compilar", 1);
        assertThat(titles(asStudent(alice))).startsWith(STREAMS);
        assertThat(titles(asStudent(alice), "q", "excepcion")).containsExactly(EXCEPTION, STREAMS);
        assertThat(titles(asStudent(alice), "q", "spring")).containsExactly(BEANS, EXCEPTION);
    }

    @Test
    void insideAForumFeaturedPostsStayFirstWhileSearching() throws Exception {
        set(exceptionId, "is_featured", true);
        assertThat(titles(asStudent(alice), "q", "spring", "forum_id", forumB.toString()))
                .containsExactly(EXCEPTION, BEANS);
        assertThat(titles(asStudent(alice), "q", "spring")).containsExactly(BEANS, EXCEPTION);
    }

    @Test
    void searchCombinesWithForumTagAndTab() throws Exception {
        assertThat(titles(asStudent(alice), "q", "spring", "forum_id", forumB.toString()))
                .containsExactly(BEANS, EXCEPTION);
        assertThat(titles(asStudent(alice), "q", "spring", "tag", "java")).containsExactly(BEANS);
        assertThat(titles(asStudent(alice), "q", "excepcion", "forum_id", forumB.toString())).containsExactly(EXCEPTION);
        assertThat(titles(asStudent(alice), "q", "excepcion", "forum_id", forumA.toString())).isEmpty();
        assertThat(titles(asStudent(alice), "q", "spring", "tab", "unanswered")).isEmpty();
    }

    @Test
    void searchNeverReturnsHiddenPostsNotEvenToTeachers() throws Exception {
        assertThat(titles(asStudent(alice), "q", "excepcion")).containsExactly(EXCEPTION);
        assertThat(titles(asStudent(alice), "q", "parecida")).isEmpty();
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR"));
        assertThat(titles(IdentityRequests.asUser(teacher, "PROFESSOR"), "q", "excepcion"))
                .containsExactly(EXCEPTION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\u00a0\t"})
    void blankQueryMeansNoTextFilter(final String query) throws Exception {
        assertThat(titles(asStudent(alice), "q", query)).containsExactly(EXCEPTION, BEANS, RECURSION, PINNED);
    }

    // --- Resolutions: same rule as the thread (PostVisibilityService) -----------------------

    @Test
    void resolutionsAreVisibleOnlyOnceTheirChallengeIsReleased() throws Exception {
        final UUID challenge = UUID.randomUUID();
        final UUID resolution = insertPost(forumB, bob, RESOLUTION, "Así lo resolví", 2);
        set(resolution, "post_type", "CHALLENGE_RESOLUTION");
        set(resolution, "challenge_id", challenge);
        // D18: finishing her own attempt, or the release of another challenge, reveals nothing.
        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, closed_at, source_event_type, organization_id) "
                + "VALUES (?, ?, ?, now(), 'CHALLENGE_COMPLETED', ?)", alice, challenge, cohortId, TestOrganizations.ORGANIZATION_ID);
        release(UUID.randomUUID());
        assertThat(titles(asStudent(alice), "tab", "resolutions")).isEmpty();
        release(challenge);
        assertThat(titles(asStudent(alice), "tab", "resolutions")).containsExactly(RESOLUTION);
        assertThat(titles(asStudent(alice))).contains(RESOLUTION);
    }

    @Test
    void theResolutionsTabCountsTheLockedOnesAndEstimatesWhenTheyUnlock() throws Exception {
        final UUID challenge = UUID.randomUUID();
        final UUID resolution = insertPost(forumB, bob, RESOLUTION, "Así lo resolví", 2);
        set(resolution, "post_type", "CHALLENGE_RESOLUTION");
        set(resolution, "challenge_id", challenge);
        final Instant until = Instant.now().plus(Duration.ofDays(2)).truncatedTo(ChronoUnit.SECONDS);
        when(roadmapClient.findWindow(cohortId, challenge, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(Optional.of(new ChallengeWindow(
                        challenge, cohortId, null, OffsetDateTime.ofInstant(until, ZoneOffset.UTC))));

        final String locked = feedBody(asStudent(alice), "tab", "resolutions");
        assertThat(JsonPath.<Integer>read(locked, "$.locked_count")).isEqualTo(1);
        assertThat(Instant.parse(JsonPath.read(locked, "$.unlocks_at"))).isEqualTo(until);
        // Outside the resolutions tab the response carries neither field; the author has nothing locked.
        assertThat(feedBody(asStudent(alice))).doesNotContain("locked_count", "unlocks_at");
        assertThat(JsonPath.<Integer>read(feedBody(asStudent(bob), "tab", "resolutions"), "$.locked_count"))
                .isZero();
    }

    @Test
    void resolutionsAreVisibleToEveryoneOnceTheCohortIsReadOnly() throws Exception {
        final UUID resolution = insertPost(forumB, bob, RESOLUTION, "Así lo resolví", 2);
        set(resolution, "post_type", "CHALLENGE_RESOLUTION");
        set(resolution, "challenge_id", UUID.randomUUID());
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);
        assertThat(titles(asStudent(alice), "tab", "resolutions")).containsExactly(RESOLUTION);
    }

    @Test
    void resolutionsAreVisibleOnlyToTheirAuthorAndTeachersOtherwise() throws Exception {
        final UUID resolution = insertPost(forumB, bob, RESOLUTION, "Así lo resolví", 2);
        set(resolution, "post_type", "CHALLENGE_RESOLUTION");
        set(resolution, "challenge_id", UUID.randomUUID());
        assertThat(titles(asStudent(alice), "tab", "resolutions")).isEmpty();
        assertThat(titles(asStudent(alice))).doesNotContain(RESOLUTION);
        assertThat(titles(asStudent(bob), "tab", "resolutions")).containsExactly(RESOLUTION);
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR_READ_ONLY"));
        assertThat(titles(IdentityRequests.asUser(teacher, "PROFESSOR"), "tab", "resolutions"))
                .containsExactly(RESOLUTION);
    }

    // --- Authorization and parameters -------------------------------------------------------

    @Test
    void nonMembersAndUnrecognizedRolesAreDenied() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, alice)).thenReturn(Optional.empty());
        mvc.perform(get(path()).with(asStudent(alice)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        when(cohortMembershipPort.findRole(cohortId, alice)).thenReturn(Optional.of("UNKNOWN"));
        mvc.perform(get(path()).with(asStudent(alice))).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR", "PROFESSOR_READ_ONLY"})
    void globalTeacherRolesDoNotBypassCohortMembership(final String role) throws Exception {
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.empty());
        mvc.perform(get(path()).with(IdentityRequests.asUser(teacher, role)))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedAndServiceCallersCannotReadTheFeed() throws Exception {
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        mvc.perform(get(path()).with(IdentityRequests.asService("course-service")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(cohortMembershipPort);
    }

    @ParameterizedTest
    @CsvSource({"tab, hot", "tab, RECENT", "tab, ''", "page, -1", "size, 0", "size, 51",
            "page, abc", "forum_id, not-a-uuid"})
    void invalidParametersAreRejectedWithTheSharedProblemContract(final String name, final String value)
            throws Exception {
        mvc.perform(get(path()).param(name, value)
                        .with(asStudent(alice)).with(IdentityRequests.withRequestId("feed-params-test")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.requestId").value("feed-params-test"));
    }

    @Test
    void overlongTextAndTagAndAccentOnlyTagAreRejected() throws Exception {
        for (final String[] param : List.of(new String[] {"q", "x".repeat(201)},
                new String[] {"tag", "x".repeat(51)}, new String[] {"tag", "\u0301"})) {
            mvc.perform(get(path()).param(param[0], param[1]).with(asStudent(alice)))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
        }
    }

    @Test
    void boundaryValuesAreAccepted() throws Exception {
        assertThat(titles(asStudent(alice), "size", "50")).hasSize(4);
        assertThat(titles(asStudent(alice), "q", "x".repeat(200))).isEmpty();
        assertThat(titles(asStudent(alice), "tag", "x".repeat(50))).isEmpty();
        mvc.perform(get(path()).param("page", String.valueOf(Integer.MAX_VALUE)).with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.total").value(4));
    }

    @Test
    void feedOfCohortWithoutCommunityRowProvisionsItForAMemberAndReturnsAnEmptyPage() throws Exception {
        final UUID fresh = UUID.randomUUID();
        when(courseClient.getCohort(eq(fresh), any()))
                .thenReturn(new CourseClient.CourseCohort(UUID.randomUUID(), null, "ACTIVE", TestOrganizations.ORGANIZATION_ID));

        mvc.perform(get("/api/community/cohorts/{id}/posts", fresh).with(asStudent(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.total").value(0));

        assertThat(jdbc.queryForList("SELECT name FROM cohort_communities WHERE cohort_id = ?",
                String.class, fresh)).containsExactly("Comunidad de la cohorte");
    }

    @Test
    void feedOfCohortWithoutCommunityRowByANonMemberIsForbiddenAndProvisionsNothing() throws Exception {
        final UUID fresh = UUID.randomUUID();
        when(cohortMembershipPort.findRole(fresh, alice)).thenReturn(Optional.empty());

        mvc.perform(get("/api/community/cohorts/{id}/posts", fresh).with(asStudent(alice)))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM cohort_communities WHERE cohort_id = ?",
                Integer.class, fresh)).isZero();
        verifyNoInteractions(courseClient);
    }

    @Test
    void feedOfCohortUnknownToCourseIsNotFoundForAnAuthorizedCaller() throws Exception {
        final UUID missing = UUID.randomUUID();
        doThrow(CommunityException.notFound("La cohorte " + missing + " no existe"))
                .when(courseClient).getCohort(eq(missing), any());

        mvc.perform(get("/api/community/cohorts/{id}/posts", missing)
                        .with(IdentityRequests.asUser(teacher, "ADMIN")))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cohort_communities WHERE cohort_id = ?",
                Integer.class, missing)).isZero();
    }

    // --- Teacher seal in the item (is_teacher_validated) ------------------------------------

    @Test
    void aPostSealedByATeacherShowsTheSealInTheCohortFeedAndInItsForumFeed() throws Exception {
        sealByTeacher(beansId);

        assertThat(sealOf(feedBody(asStudent(alice)), beansId)).containsExactly(true);
        assertThat(sealOf(feedBody(asStudent(alice), "forum_id", forumB.toString()), beansId)).containsExactly(true);
    }

    @Test
    void anUnsealedPostShowsFalseAndGoesBackToFalseWhenTheTeacherRemovesTheSeal() throws Exception {
        assertThat(sealOf(feedBody(asStudent(alice)), beansId)).containsExactly(false);

        sealByTeacher(beansId);
        assertThat(sealOf(feedBody(asStudent(alice)), beansId)).containsExactly(true);

        mvc.perform(delete("/api/community/posts/{postId}/validation", beansId).with(asTeacher()))
                .andExpect(status().isOk());
        assertThat(sealOf(feedBody(asStudent(alice)), beansId)).containsExactly(false);
        assertThat(sealOf(feedBody(asStudent(alice), "forum_id", forumB.toString()), beansId)).containsExactly(false);
    }

    @Test
    void aSealedChallengeResolutionShowsTheSealInTheResolutionsTab() throws Exception {
        final UUID challenge = UUID.randomUUID();
        final UUID resolution = insertPost(forumB, bob, RESOLUTION, "Así lo resolví", 2);
        set(resolution, "post_type", "CHALLENGE_RESOLUTION");
        set(resolution, "challenge_id", challenge);
        release(challenge);
        assertThat(sealOf(feedBody(asStudent(alice), "tab", "resolutions"), resolution)).containsExactly(false);

        sealByTeacher(resolution);

        assertThat(sealOf(feedBody(asStudent(alice), "tab", "resolutions"), resolution)).containsExactly(true);
    }

    // --- Helpers ----------------------------------------------------------------------------

    private String path() {
        return "/api/community/cohorts/" + cohortId + "/posts";
    }

    private RequestPostProcessor asTeacher() {
        return IdentityRequests.asUser(teacher, "PROFESSOR");
    }

    // Uses the real endpoint, so the seal is whatever a teacher can actually set.
    private void sealByTeacher(final UUID post) throws Exception {
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR"));
        mvc.perform(post("/api/community/posts/{postId}/validation", post).with(asTeacher()))
                .andExpect(status().isOk());
    }

    private static List<Boolean> sealOf(final String feedJson, final UUID post) {
        return JsonPath.read(feedJson, "$.items[?(@.id=='" + post + "')].is_teacher_validated");
    }

    private static RequestPostProcessor asStudent(final UUID userId) {
        return IdentityRequests.asUser(userId, "STUDENT");
    }

    private List<String> titles(final RequestPostProcessor identity, final String... params) throws Exception {
        return JsonPath.read(feedBody(identity, params), "$.items[*].title");
    }

    private String feedBody(final RequestPostProcessor identity, final String... params) throws Exception {
        final MockHttpServletRequestBuilder request = get(path()).with(identity);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    // What ChallengeReleaseService records once Roadmap and Engine agree; the SQL only reads it.
    private void release(final UUID challenge) {
        jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) VALUES (?, ?, now())",
                cohortId, challenge);
    }

    private UUID createCommunity(final UUID cohort, final String forumTitle) {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohort, UUID.randomUUID(), "Feed test community", TestOrganizations.ORGANIZATION_ID);
        return insertForum(cohort, forumTitle);
    }

    private UUID insertForum(final UUID cohort, final String title) {
        final UUID forum = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forum, cohort, title, teacher);
        return forum;
    }

    private UUID insertPost(final UUID forum, final UUID author, final String title, final String body,
            final int minutesAgo) {
        return insertPostIn(cohortId, forum, author, title, body, minutesAgo);
    }

    private UUID insertPostIn(final UUID cohort, final UUID forum, final UUID author, final String title,
            final String body, final int minutesAgo) {
        final UUID post = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, now() - make_interval(mins => ?))",
                post, cohort, forum, author, title, body, minutesAgo);
        return post;
    }

    private void set(final UUID post, final String column, final Object value) {
        jdbc.update("UPDATE posts SET " + column + " = ? WHERE id = ?", value, post);
    }

    private void tag(final UUID post, final String name) {
        jdbc.update("INSERT INTO tags (cohort_id, name, normalized_name, created_by_user_id) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT (cohort_id, normalized_name) DO NOTHING", cohortId, name, name, alice);
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) "
                + "SELECT ?, id FROM tags WHERE cohort_id = ? AND normalized_name = ?", post, cohortId, name);
        jdbc.update("UPDATE tags SET usage_count = usage_count + 1 WHERE cohort_id = ? AND normalized_name = ?",
                cohortId, name);
    }

    private UUID attach(final UUID post, final String filename, final int minutesAgo) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO post_attachments (id, post_id, filename, file_size, content_type, s3_object_key, "
                + "uploaded_by_user_id, created_at) VALUES (?, ?, ?, 10, 'application/octet-stream', ?, ?, ?)",
                id, post, filename, "key/" + id, alice, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(minutesAgo));
        return id;
    }

    private void answer(final UUID post, final boolean accepted, final boolean deleted) {
        jdbc.update("INSERT INTO post_answers (post_id, author_user_id, content_markdown, is_accepted, is_deleted) "
                + "VALUES (?, ?, ?, ?, ?)", post, bob, "An answer", accepted, deleted);
    }

    private void assignModerator(final UUID cohort, final UUID student, final String expiresIn,
            final boolean revoked) {
        jdbc.update("INSERT INTO cohort_moderator_assignments "
                + "(cohort_id, student_user_id, assigned_by_user_id, expires_at, revoked_at) "
                + "VALUES (?, ?, ?, now() + CAST(? AS interval), CASE WHEN ? THEN now() END)",
                cohort, student, teacher, expiresIn, revoked);
    }
}
