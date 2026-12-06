package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

import java.util.ArrayList;
import java.util.List;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU58 (busqueda y orden server-side) backend tests, with real beans (H2) and MockMvc:
 * el termino {@code q} busca sobre el enunciado de la version vigente, el {@code sort}
 * ordena por la lista blanca de campos con desempate estable, y las entradas invalidas
 * dan 400 sin tocar la base.
 */
@SpringBootTest
class ItemListingSearchSortIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER = "d08b5dea-5ba1-56fe-84e8-cdc38a03b9d1";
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
    private EntityManagerFactory entityManagerFactory;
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

    // ---------- q: search on the current version's statement ----------

    @Test
    @DisplayName("q searches the current version's statement, not a previous version's")
    void q_searchesCurrentVersionStatement() throws Exception {
        final long itemId = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Original apple question");
        editItem(TEACHER, itemId, bodyFor(ItemType.MULTIPLE_CHOICE, "Updated banana question"));

        mockMvc.perform(asUser(get(BASE_URL).param("q", "banana"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].item_id").value((int) itemId))
                .andExpect(jsonPath("$.content[0].statement").value("Updated banana question"));

        mockMvc.perform(asUser(get(BASE_URL).param("q", "apple"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    @DisplayName("q is case-insensitive")
    void q_isCaseInsensitive() throws Exception {
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Encapsulation basics");

        mockMvc.perform(asUser(get(BASE_URL).param("q", "ENCAPSULATION"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1));
    }

    @Test
    @DisplayName("q treats % as a literal, not as a wildcard")
    void q_treatsPercentAsLiteral() throws Exception {
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "50% off today");
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "50 apples on sale");

        mockMvc.perform(asUser(get(BASE_URL).param("q", "50%"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].statement").value("50% off today"));
    }

    @Test
    @DisplayName("q treats _ as a literal, not as a single-char wildcard")
    void q_treatsUnderscoreAsLiteral() throws Exception {
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "snake_case naming");
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "snakeXcase naming");

        mockMvc.perform(asUser(get(BASE_URL).param("q", "snake_case"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].statement").value("snake_case naming"));
    }

    @Test
    @DisplayName("A blank q is ignored and the whole bank is returned")
    void blankQ_isIgnored() throws Exception {
        createItems(TEACHER, ItemType.MULTIPLE_CHOICE, 3);

        mockMvc.perform(asUser(get(BASE_URL).param("q", "   "), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(3));
    }

    @Test
    @DisplayName("q combined with type and pagination counts only the filtered items")
    void q_combinedWithTypeAndPagination() throws Exception {
        createItem(TEACHER, ItemType.TRUE_FALSE, "kotlin runs on the jvm");
        createItem(TEACHER, ItemType.TRUE_FALSE, "kotlin is null safe");
        createItem(TEACHER, ItemType.TRUE_FALSE, "kotlin has coroutines");
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "kotlin multiple choice");

        mockMvc.perform(asUser(get(BASE_URL)
                        .param("q", "kotlin").param("type", "TRUE_FALSE")
                        .param("size", "2").param("page", "0"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    @Test
    @DisplayName("A logically deleted item never appears, not even when searched for")
    void deletedItem_neverAppearsEvenWhenSearched() throws Exception {
        final long deleted = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "findme deleted question");
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "findme active question");
        deleteItem(TEACHER, deleted);

        mockMvc.perform(asUser(get(BASE_URL).param("q", "findme"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].statement").value("findme active question"));
    }

    // ---------- sort ----------

    @Test
    @DisplayName("sort by statement orders ascending and descending")
    void sortByStatement_ascAndDesc() throws Exception {
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Beta");
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Alpha");
        createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Gamma");

        assertThat(statements(get(BASE_URL).param("sort", "statement,asc")))
                .containsExactly("Alpha", "Beta", "Gamma");
        assertThat(statements(get(BASE_URL).param("sort", "statement,desc")))
                .containsExactly("Gamma", "Beta", "Alpha");
    }

    @Test
    @DisplayName("sort by item_id orders ascending and descending")
    void sortByItemId_ascAndDesc() throws Exception {
        final long first = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "one");
        final long second = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "two");
        final long third = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "three");

        assertThat(itemIds(get(BASE_URL).param("sort", "item_id,asc")))
                .containsExactly(first, second, third);
        assertThat(itemIds(get(BASE_URL).param("sort", "item_id,desc")))
                .containsExactly(third, second, first);
    }

    @Test
    @DisplayName("On a tie the secondary criterion is itemId descending, so pages are stable")
    void sort_tiebreakIsItemIdDescending() throws Exception {
        final long first = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Same statement");
        final long second = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Same statement");
        final long third = createItem(TEACHER, ItemType.MULTIPLE_CHOICE, "Same statement");

        // Primary (statement) ties for the three, so the itemId desc tiebreak decides the order.
        assertThat(itemIds(get(BASE_URL).param("sort", "statement,asc")))
                .containsExactly(third, second, first);
    }

    @Test
    @DisplayName("Every allowed sort field is accepted in both directions")
    void everyAllowedSortField_isAccepted() throws Exception {
        createItems(TEACHER, ItemType.MULTIPLE_CHOICE, 3);

        for (final String field : List.of("item_id", "statement", "type", "version_number", "updated_at")) {
            for (final String dir : List.of("asc", "desc")) {
                mockMvc.perform(asUser(get(BASE_URL).param("sort", field + "," + dir), TEACHER))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.total_elements").value(3));
            }
        }
    }

    // ---------- validation (400 without touching the bank) ----------

    @Test
    @DisplayName("An unknown sort field is rejected with 400")
    void unknownSortField_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("sort", "nope,asc"), TEACHER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("sort")));
    }

    @Test
    @DisplayName("A camelCase sort field (e.g. itemId) is rejected with 400")
    void camelCaseSortField_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("sort", "itemId,desc"), TEACHER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("sort")));
    }

    @Test
    @DisplayName("An invalid sort direction is rejected with 400")
    void invalidSortDirection_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("sort", "statement,sideways"), TEACHER))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A q longer than the maximum is rejected with 400")
    void tooLongQ_isRejected() throws Exception {
        mockMvc.perform(asUser(get(BASE_URL).param("q", "a".repeat(101)), TEACHER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("q")));
    }

    // ---------- acentos y consultas ----------

    @Test
    @DisplayName("q ignora acentos y mayusculas en los dos sentidos")
    void q_ignoresAccentsAndCase() throws Exception {
        final long accented = createItem(TEACHER, ItemType.TRUE_FALSE, "¿Es una opción válida?");
        final long plain = createItem(TEACHER, ItemType.TRUE_FALSE, "Es una OPCION de pinguino");
        createItem(TEACHER, ItemType.TRUE_FALSE, "Otra cosa");

        assertThat(itemIds(get(BASE_URL).param("q", "opcion"))).containsExactlyInAnyOrder(accented, plain);
        assertThat(itemIds(get(BASE_URL).param("q", "OPCIÓN"))).containsExactlyInAnyOrder(accented, plain);
        assertThat(itemIds(get(BASE_URL).param("q", "pingüino"))).containsExactly(plain);
    }

    @Test
    @DisplayName("La pagina sale en una sola consulta, con el total de versiones, sin importar cuantas versiones haya")
    void page_isOneQueryRegardlessOfVersions() throws Exception {
        for (int i = 0; i < 5; i++) {
            final long itemId = createItem(TEACHER, ItemType.TRUE_FALSE, "Pregunta " + i);
            editItem(TEACHER, itemId, bodyFor(ItemType.TRUE_FALSE, "Pregunta " + i + " v2"));
            editItem(TEACHER, itemId, bodyFor(ItemType.TRUE_FALSE, "Pregunta " + i + " v3"));
        }
        final Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        final JsonNode page = content(get(BASE_URL).param("size", "10"));

        assertThat(page).hasSize(5);
        page.forEach(row -> assertThat(row.get("total_versions").asInt()).isEqualTo(3));
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
        statistics.setStatisticsEnabled(false);
    }

    // ---------- helpers ----------

    private List<String> statements(final MockHttpServletRequestBuilder request) throws Exception {
        final List<String> values = new ArrayList<>();
        for (final JsonNode item : content(request)) {
            values.add(item.get("statement").asText());
        }
        return values;
    }

    private List<Long> itemIds(final MockHttpServletRequestBuilder request) throws Exception {
        final List<Long> values = new ArrayList<>();
        for (final JsonNode item : content(request)) {
            values.add(item.get("item_id").asLong());
        }
        return values;
    }

    private JsonNode content(final MockHttpServletRequestBuilder request) throws Exception {
        final String body = mockMvc.perform(asUser(request, TEACHER))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("content");
    }

    private void createItems(final String userId, final ItemType type, final int count) throws Exception {
        for (int i = 0; i < count; i++) {
            createItem(userId, type, "Question " + i);
        }
    }

    private long createItem(final String userId, final ItemType type, final String statement) throws Exception {
        final String body = mockMvc.perform(asUser(post(BASE_URL), userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyFor(type, statement)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("item_id").asLong();
    }

    private void editItem(final String userId, final long itemId, final String body) throws Exception {
        mockMvc.perform(asUser(put(BASE_URL + "/" + itemId), userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    private void deleteItem(final String userId, final long itemId) throws Exception {
        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), userId))
                .andExpect(status().isNoContent());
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
