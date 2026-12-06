package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashSet;
import java.util.Set;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU58 backend tests over the paginated listing, with real beans (H2) and MockMvc:
 * server-side pagination and totals (CA1), the type filter combined with pagination,
 * per-teacher isolation (CA4) and the page/size validation.
 */
@SpringBootTest
class ItemListingPaginationIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";

    /** Un curso distinto del de las preguntas del profesor que consulta. */
    private static final UUID OTHER_COURSE = UUID.fromString("00000000-0000-0000-0000-000000000222");
    private static final String TEACHER_ONE = "f8a6ab46-d61c-59d2-b6b1-03d12a28eb28";
    private static final String TEACHER_TWO = "16991840-4260-5203-94ab-c23b90b595f1";
    private static final String ROLE = "PROFESSOR";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ItemAuditRepository itemAuditRepository;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .defaultRequest(get("/").param("cohortId", COURSE.toString()))
                .apply(springSecurity())
                .build();
        this.jdbc.update("DELETE FROM teoricos.item_audit");
        this.jdbc.update("DELETE FROM teoricos.item_versions");
        this.jdbc.update("DELETE FROM teoricos.items");
    }

    // ---------- pagination + totals (CA1) ----------

    @Test
    @DisplayName("CA1 - the first page returns the requested size and the totals across all pages")
    void firstPage_returnsRequestedSizeAndTotals() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 25);

        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.total_elements").value(25))
                .andExpect(jsonPath("$.total_pages").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10));
    }

    @Test
    @DisplayName("CA1 - the last page returns only the remaining items")
    void lastPage_returnsOnlyTheRemainder() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 25);

        mockMvc.perform(asUser(get(BASE_URL).param("page", "2").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.total_elements").value(25))
                .andExpect(jsonPath("$.total_pages").value(3))
                .andExpect(jsonPath("$.page").value(2));
    }

    @Test
    @DisplayName("CA3 - a teacher without questions gets an empty page with zero totals")
    void teacherWithoutQuestions_getsEmptyPage() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.total_elements").value(0))
                .andExpect(jsonPath("$.total_pages").value(0));
    }

    // ---------- filter combined with pagination ----------

    @Test
    @DisplayName("Filter by type is combined with pagination and the totals reflect only that type")
    void typeFilter_combinesWithPaginationAndRecalculatesTotals() throws Exception {
        createItems(TEACHER_ONE, ItemType.TRUE_FALSE, 12);
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 5);

        mockMvc.perform(asUser(get(BASE_URL)
                        .param("type", "TRUE_FALSE").param("page", "0").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.total_elements").value(12))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.content[*].type", everyItem(is("TRUE_FALSE"))));

        mockMvc.perform(asUser(get(BASE_URL)
                        .param("type", "TRUE_FALSE").param("page", "1").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.total_elements").value(12));
    }

    // ---------- per-teacher isolation (CA4) ----------

    @Test
    @DisplayName("CA4 - the page only contains the items of the course asked for")
    void page_onlyContainsOwnItems() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 3);
        createItems(TEACHER_TWO, OTHER_COURSE, ItemType.MULTIPLE_CHOICE, 4);

        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.content[*].author_id", everyItem(is(TEACHER_ONE))));
    }

    @Test
    @DisplayName("CA4 - the page never leaks the items of another course, not even on a full page")
    void page_neverLeaksAnotherTeachersItems() throws Exception {
        createItems(TEACHER_TWO, OTHER_COURSE, ItemType.MULTIPLE_CHOICE, 5);

        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.total_elements").value(0));
    }

    // ---------- edge cases (pagination hardening) ----------

    @Test
    @DisplayName("CA4 - a logically deleted item leaves the page and the totals")
    void deletedItem_leavesPageAndTotals() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 2);
        final long toDelete = createItem(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, "To be deleted");

        deleteItem(TEACHER_ONE, toDelete);

        // Created 3, deleted 1: the page and the totals must reflect only the 2 active ones.
        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.total_elements").value(2));
    }

    @Test
    @DisplayName("A page beyond the last one is empty but keeps the real totals")
    void pageBeyondLast_isEmptyWithRealTotals() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 25);

        mockMvc.perform(asUser(get(BASE_URL).param("page", "5").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.total_elements").value(25))
                .andExpect(jsonPath("$.total_pages").value(3));
    }

    @Test
    @DisplayName("Without page and size params the listing uses the defaults (page 0, size 10)")
    void withoutParams_usesDefaults() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 15);

        mockMvc.perform(asUser(get(BASE_URL), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.total_elements").value(15))
                .andExpect(jsonPath("$.total_pages").value(2));
    }

    @Test
    @DisplayName("The size boundaries 1 and 50 are inclusive and accepted")
    void sizeBoundaries_areInclusive() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 3);

        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "1"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.total_pages").value(3));

        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "50"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    @DisplayName("The filter looks at the current version's type after an edit changed it")
    void filter_usesCurrentVersionTypeAfterEdit() throws Exception {
        final long itemId = createItem(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, "Starts as multiple choice");
        editItem(TEACHER_ONE, itemId, bodyFor(ItemType.TRUE_FALSE, "Now a true/false question"));

        mockMvc.perform(asUser(get(BASE_URL).param("type", "TRUE_FALSE"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].type").value("TRUE_FALSE"));

        mockMvc.perform(asUser(get(BASE_URL).param("type", "MULTIPLE_CHOICE"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    @DisplayName("Consecutive pages do not overlap and together cover every item")
    void consecutivePages_doNotOverlap() throws Exception {
        createItems(TEACHER_ONE, ItemType.MULTIPLE_CHOICE, 15);

        final Set<Long> ids = new HashSet<>();
        ids.addAll(pageItemIds(TEACHER_ONE, 0, 10));
        ids.addAll(pageItemIds(TEACHER_ONE, 1, 10));

        // 10 + 5 distinct ids: if any repeated across pages the set would be smaller.
        assertThat(ids).hasSize(15);
    }

    // ---------- validation of page and size ----------

    @Test
    @DisplayName("A size above the maximum is rejected with 400")
    void sizeAboveMaximum_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "51"), TEACHER_ONE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("A size below one is rejected with 400")
    void sizeBelowOne_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("page", "0").param("size", "0"), TEACHER_ONE))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A negative page is rejected with 400")
    void negativePage_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("page", "-1").param("size", "10"), TEACHER_ONE))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A type outside the enum is rejected with 400")
    void unknownType_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("type", "NOT_A_TYPE"), TEACHER_ONE))
                .andExpect(status().isBadRequest());
    }

    // ---------- helpers ----------

    private void createItems(final String userId, final ItemType type, final int count) throws Exception {
        createItems(userId, COURSE, type, count);
    }

    private void createItems(final String userId, final UUID course, final ItemType type, final int count)
            throws Exception {
        for (int i = 0; i < count; i++) {
            createItem(userId, course, type, "Question " + i);
        }
    }

    private long createItem(final String userId, final ItemType type, final String statement) throws Exception {
        return createItem(userId, COURSE, type, statement);
    }

    private long createItem(final String userId, final UUID course, final ItemType type, final String statement)
            throws Exception {
        final String body = mockMvc.perform(asUser(post(BASE_URL).param("cohortId", course.toString()), userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyFor(type, statement)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("item_id").asLong();
    }

    private void editItem(final String userId, final long itemId, final String body) throws Exception {
        mockMvc.perform(asUser(put(BASE_URL + "/" + itemId), userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed(body)))
                .andExpect(status().isOk());
    }

    private void deleteItem(final String userId, final long itemId) throws Exception {
        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), userId))
                .andExpect(status().isNoContent());
    }

    private Set<Long> pageItemIds(final String userId, final int page, final int size) throws Exception {
        final String body = mockMvc.perform(asUser(get(BASE_URL)
                        .param("page", String.valueOf(page)).param("size", String.valueOf(size)), userId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        final Set<Long> ids = new HashSet<>();
        for (final JsonNode item : objectMapper.readTree(body).get("content")) {
            ids.add(item.get("item_id").asLong());
        }
        return ids;
    }

    private String bodyFor(final ItemType type, final String statement) {
        return switch (type) {
            case MULTIPLE_CHOICE -> """
                    { "type": "MULTIPLE_CHOICE", "statement": "%s",
                      "payload": { "options": ["a", "b"] }, "criterion": { "correct_index": 0 } }
                    """.formatted(statement);
            case TRUE_FALSE -> """
                    { "type": "TRUE_FALSE", "statement": "%s",
                      "payload": {}, "criterion": { "correct_value": true } }
                    """.formatted(statement);
            default -> throw new IllegalArgumentException("No body helper for type " + type);
        };
    }

    private MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder builder, final String userId) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, ROLE);
    }
}
