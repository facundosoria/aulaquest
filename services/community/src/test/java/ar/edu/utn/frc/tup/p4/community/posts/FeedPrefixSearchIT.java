package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.nio.charset.StandardCharsets;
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
 * Search-as-you-type on the feed (issue #113): the last word of {@code q} is a prefix, the
 * rest keeps the {@code websearch_to_tsquery} semantics, against the real Spanish full-text search.
 */
class FeedPrefixSearchIT extends AbstractIntegrationTest {

    private static final String TRANSACTIONS = "Transacciones en JPA";
    private static final String COMPILE = "Compilar el proyecto";
    private static final String COMPILATION = "Compilación lenta";
    private static final String BOOT = "Spring Boot arranque";
    private static final String EXCEPTION = "Excepción en el controlador";
    private static final String SECURITY = "Spring Security";
    private static final String HIDDEN = "Transacciones ocultas";
    private static final String QUERY = "q";

    private final UUID alice = UUID.randomUUID();
    private final UUID teacher = UUID.randomUUID();
    private UUID cohortId;
    private UUID forum;

    @BeforeEach
    void seedDataset() {
        cohortId = UUID.randomUUID();
        forum = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Prefix search community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forum, cohortId, "General", teacher);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        insertPost(TRANSACTIONS, "Cómo funciona la anotación Transactional", 60);
        insertPost(COMPILE, "Falla al compilar con Maven", 50);
        insertPost(COMPILATION, "El build tarda mucho", 40);
        insertPost(BOOT, "El contexto tarda en arrancar", 30);
        insertPost(EXCEPTION, "Me tira una excepción NullPointer en Spring", 20);
        insertPost(SECURITY, "Configurar filtros y roles", 10);
        final UUID hidden = insertPost(HIDDEN, "Contenido moderado sobre transacciones", 5);
        jdbc.update("UPDATE posts SET status = 'HIDDEN', author_user_id = ? WHERE id = ?", teacher, hidden);
    }

    // --- The point of the issue -------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"transac", "transacc", "transaccio", "transaccion", "transacciones", "Transacción",
        "TRANSAC"})
    void aPrefixOfAWordFindsPostsContainingIt(final String query) throws Exception {
        assertThat(titles(QUERY, query)).containsExactly(TRANSACTIONS);
    }

    @Test
    void aPrefixMatchesTitlesAndBodies() throws Exception {
        assertThat(titles(QUERY, "arranc")).containsExactly(BOOT);
        assertThat(titles(QUERY, "mav")).containsExactly(COMPILE);
        assertThat(titles(QUERY, "excepci")).containsExactly(EXCEPTION);
        assertThat(titles(QUERY, "compi")).containsExactlyInAnyOrder(COMPILE, COMPILATION);
    }

    @Test
    void hiddenPostsNeverAppearInTheSearchNotEvenForTeachers() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR"));
        assertThat(titles(student(), QUERY, "transac")).containsExactly(TRANSACTIONS);
        assertThat(titles(IdentityRequests.asUser(teacher, "PROFESSOR"), QUERY, "transac"))
                .containsExactly(TRANSACTIONS);
    }

    // --- Only the last word is a prefix; the rest keeps websearch semantics ------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "spring arra|Spring Boot arranque",
        "spring sec|Spring Security",
        "spring boot arr|Spring Boot arranque",
        "spring    sec|Spring Security",
        "excepcion contr|Excepción en el controlador"})
    void everyWordButTheLastOneMustStillMatchInFull(final String query, final String expected) throws Exception {
        assertThat(titles(QUERY, query)).containsExactly(expected);
    }

    @Test
    void earlierWordsAreNotPrefixes() throws Exception {
        assertThat(titles(QUERY, "spri arra")).isEmpty();
        assertThat(titles(QUERY, "spring")).containsExactlyInAnyOrder(BOOT, EXCEPTION, SECURITY);
        assertThat(titles(QUERY, "spring zzz")).isEmpty();
    }

    @Test
    void aQuotedPhraseKeepsItsMeaningAndOnlyAWordAfterItIsAPrefix() throws Exception {
        assertThat(titles(QUERY, "\"spring boot\"")).containsExactly(BOOT);
        assertThat(titles(QUERY, "\"spring boot\" arr")).containsExactly(BOOT);
        assertThat(titles(QUERY, "\"boot spring\"")).isEmpty();
        // Inside the quotes, or closing them, the word is not a prefix, as before.
        assertThat(titles(QUERY, "\"spring boo\"")).isEmpty();
        assertThat(titles(QUERY, "\"spring boo")).isEmpty();
        assertThat(titles(QUERY, "\"spring bo")).isEmpty();
    }

    @Test
    void excludedTermsStillExcludeAndAnExcludedLastWordIsNotAPrefix() throws Exception {
        assertThat(titles(QUERY, "spring -security")).containsExactlyInAnyOrder(BOOT, EXCEPTION);
        assertThat(titles(QUERY, "spring -security arr")).containsExactly(BOOT);
        assertThat(titles(QUERY, "spring -secu")).containsExactlyInAnyOrder(BOOT, EXCEPTION, SECURITY);
        assertThat(titles(QUERY, "spring -excepcion")).containsExactlyInAnyOrder(BOOT, SECURITY);
    }

    @Test
    void orStillWorksWithAPrefixAfterIt() throws Exception {
        assertThat(titles(QUERY, "security or transac")).containsExactlyInAnyOrder(SECURITY, TRANSACTIONS);
        assertThat(titles(QUERY, "transacciones or compi"))
                .containsExactlyInAnyOrder(TRANSACTIONS, COMPILE, COMPILATION);
    }

    @Test
    void aStopwordAsTheLastWordChangesNothing() throws Exception {
        assertThat(titles(QUERY, "spring de")).containsExactlyInAnyOrder(BOOT, EXCEPTION, SECURITY);
        assertThat(titles(QUERY, "de")).isEmpty();
    }

    // --- Never fewer results than before ----------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "transacciones|Transacciones en JPA",
        "compilar|Compilar el proyecto",
        "compila|Compilar el proyecto",
        "spring boot|Spring Boot arranque",
        "boot spring|Spring Boot arranque",
        "excepcion|Excepción en el controlador",
        "EXCEPCIÓN|Excepción en el controlador",
        "controladores|Excepción en el controlador"})
    void searchesThatAlreadyWorkedKeepTheirResults(final String query, final String expected) throws Exception {
        assertThat(titles(QUERY, query)).contains(expected);
    }

    @Test
    void aPostMatchingAsAWholeWordAndAsAPrefixIsReturnedOnce() throws Exception {
        assertThat(titles(QUERY, "spring")).doesNotHaveDuplicates();
        assertThat(titles(QUERY, "compil")).doesNotHaveDuplicates().hasSize(2);
    }

    // --- Ranking, count, pages and filters --------------------------------------------------

    @Test
    void relevanceStillOrdersPrefixResultsTitleBeforeBody() throws Exception {
        insertPost("Duda general", "Hablemos de transacciones distribuidas", 1);
        assertThat(titles(QUERY, "transac")).containsExactly(TRANSACTIONS, "Duda general");
    }

    @Test
    void countAndPagesUseTheSamePredicate() throws Exception {
        final String first = body(student(), QUERY, "compi", "size", "1", "page", "0");
        assertThat(JsonPath.<Integer>read(first, "$.total")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(first, "$.items[*].title")).hasSize(1);
        final String second = body(student(), QUERY, "compi", "size", "1", "page", "1");
        assertThat(JsonPath.<Integer>read(second, "$.total")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(second, "$.items[*].title")).hasSize(1);
        assertThat(JsonPath.<List<String>>read(body(student(), QUERY, "compi", "size", "1", "page", "2"),
                "$.items[*].title")).isEmpty();
    }

    @Test
    void thePrefixCombinesWithForumAndTabFilters() throws Exception {
        assertThat(titles(QUERY, "transac", "forum_id", forum.toString())).containsExactly(TRANSACTIONS);
        assertThat(titles(QUERY, "transac", "forum_id", UUID.randomUUID().toString())).isEmpty();
        assertThat(titles(QUERY, "transac", "tab", "unanswered")).containsExactly(TRANSACTIONS);
        assertThat(titles(QUERY, "transac", "tab", "featured")).isEmpty();
    }

    // --- Hostile input never reaches the tsquery parser --------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"&", "|", "!", ":*", "(", ")", "()", "'", "''", "\"", "-", "--", "<->", "<2>", "\\",
        "spring &", "spring |", "spring !", "spring :*", "spring (", "spring )", "spring '", "spring \"",
        "spring & arra", "spring | arra", "!arra", "arra:*", "arra:*:*", "ar&ra", "ar|ra", "ar!ra", "ar'ra", "ar(ra",
        "a:b", "a<->b", "spring <-> arra", "transac & !", "'; DROP TABLE posts; --", "%", "_"})
    void operatorsInTheQueryAreHarmless(final String query) throws Exception {
        mvc.perform(get(path()).param(QUERY, query).with(student())).andExpect(status().isOk());
    }

    @Test
    void operatorsAroundTheLastWordAreDroppedAndTheWordIsStillAPrefix() throws Exception {
        assertThat(titles(QUERY, "(transac")).containsExactly(TRANSACTIONS);
        assertThat(titles(QUERY, "transac)")).containsExactly(TRANSACTIONS);
        assertThat(titles(QUERY, "transac!")).containsExactly(TRANSACTIONS);
        assertThat(titles(QUERY, "spring sec?")).containsExactly(SECURITY);
        assertThat(titles(QUERY, "transac:*")).containsExactly(TRANSACTIONS);
        assertThat(titles(QUERY, "transac & !")).isEmpty();
    }

    // --- Helpers ----------------------------------------------------------------------------

    private String path() {
        return "/api/community/cohorts/" + cohortId + "/posts";
    }

    private RequestPostProcessor student() {
        return IdentityRequests.asUser(alice, "STUDENT");
    }

    private List<String> titles(final String... params) throws Exception {
        return titles(student(), params);
    }

    private List<String> titles(final RequestPostProcessor identity, final String... params) throws Exception {
        return JsonPath.read(body(identity, params), "$.items[*].title");
    }

    private String body(final RequestPostProcessor identity, final String... params) throws Exception {
        final MockHttpServletRequestBuilder request = get(path()).with(identity);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private UUID insertPost(final String title, final String body, final int minutesAgo) {
        final UUID post = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, now() - make_interval(mins => ?))",
                post, cohortId, forum, alice, title, body, minutesAgo);
        return post;
    }
}
