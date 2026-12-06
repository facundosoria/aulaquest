package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * HU59 backend tests over the item maintenance endpoints, with real beans (H2), so
 * deserialization, validation, key normalization and persistence are exercised end to
 * end — a mocked service would skip exactly what these tasks must prove.
 *
 * <p>Two sections:</p>
 * <ul>
 *   <li>#3024 - contract with snake_case bodies, as the front interceptor sends them:
 *       canonical type and statement fields with snake_case payload/criterion keys
 *       normalized to snake_case before hitting the JSONB column (#3019).</li>
 *   <li>#3025 - a valid create persists item and version for each of the four types.</li>
 * </ul>
 */
@SpringBootTest
class ItemMaintenanceContractIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER = "e0c90761-177a-5460-9cd8-397cbcd105a4";
    private static final String ROLE = "PROFESSOR";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ItemVersionRepository itemVersionRepository;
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

    // ---------- #3024: contract with snake_case bodies (as the front interceptor sends) ----------

    @Test
    @DisplayName("#3024 - a MULTIPLE_CHOICE body in snake_case is accepted and guardado con claves snake_case")
    void multipleChoiceInSnakeCase_isAcceptedAndPersistedAsSnakeCase() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "Which keyword marks a constant in Java?",
                  "payload": { "options": ["final", "static", "abstract"] },
                  "criterion": { "correct_index": 0 }
                }
                """;

        JsonNode response = created(body);

        assertThat(response.get("type").asText()).isEqualTo("MULTIPLE_CHOICE");
        ItemVersionEntity version = storedVersion(response);
        assertThat(version.getType()).isEqualTo(ItemType.MULTIPLE_CHOICE);
        assertThat(version.getCriterion()).contains("correct_index").doesNotContain("correctIndex");
    }

    @Test
    @DisplayName("#3024 - a TRUE_FALSE body in snake_case guarda correct_value en snake_case")
    void trueFalseInSnakeCase_isPersistedAsSnakeCase() throws Exception {
        String body = """
                {
                  "type": "TRUE_FALSE",
                  "statement": "Java strings are immutable.",
                  "payload": {},
                  "criterion": { "correct_value": true }
                }
                """;

        ItemVersionEntity version = storedVersion(created(body));

        assertThat(version.getType()).isEqualTo(ItemType.TRUE_FALSE);
        assertThat(version.getCriterion()).contains("correct_value").doesNotContain("correctValue");
    }

    @Test
    @DisplayName("#3024 - a NUMERIC body in snake_case guarda expected_value en snake_case")
    void numericInSnakeCase_isPersistedAsSnakeCase() throws Exception {
        String body = """
                {
                  "type": "NUMERIC",
                  "statement": "Value of pi to two decimals?",
                  "payload": {},
                  "criterion": { "expected_value": 3.14, "tolerance": 0.01 }
                }
                """;

        ItemVersionEntity version = storedVersion(created(body));

        assertThat(version.getType()).isEqualTo(ItemType.NUMERIC);
        assertThat(version.getCriterion()).contains("expected_value").doesNotContain("expectedValue");
    }

    @Test
    @DisplayName("#3024 - nested snake_case keys inside arrays are normalized recursively (MISSING_WORD gaps)")
    void nestedSnakeCaseInsideArrays_isNormalizedRecursively() throws Exception {
        String body = """
                {
                  "type": "MISSING_WORD",
                  "statement": "Complete the sentence.",
                  "payload": {
                    "text": "Java runs on the ___.",
                    "gaps": [ { "options": ["JVM", "CLR"] } ]
                  },
                  "criterion": {
                    "gaps": [ { "correct_index": 0 } ]
                  }
                }
                """;

        ItemVersionEntity version = storedVersion(created(body));

        assertThat(version.getType()).isEqualTo(ItemType.MISSING_WORD);
        assertThat(version.getCriterion()).contains("correct_index").doesNotContain("correctIndex");
    }

    @Test
    @DisplayName("#3024 - a body with camelCase criterion is accepted")
    void bodyWithCamelCaseCriterion_isAccepted() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "Mixed key styles in a single body.",
                  "payload": { "options": ["a", "b"] },
                  "criterion": { "correctIndex": 1 }
                }
                """;

        JsonNode response = created(body);

        assertThat(response.get("type").asText()).isEqualTo("MULTIPLE_CHOICE");
        assertThat(storedVersion(response).getCriterion()).contains("correct_index").doesNotContain("correctIndex");
        assertThat(response.path("criterion").path("correct_index").asInt()).isEqualTo(1);
        assertThat(response.path("criterion").has("correctIndex")).isFalse();
    }

    @Test
    @DisplayName("#3024 - unknown root properties in the body are ignored, not rejected")
    void unknownRootProperties_areIgnored() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "Body with an extra unexpected field.",
                  "payload": { "options": ["a", "b"] },
                  "criterion": { "correct_index": 0 },
                  "unexpected_field": "should be ignored",
                  "another_one": 123
                }
                """;

        // No exception: @JsonIgnoreProperties(ignoreUnknown = true) on ItemRequestDto (HU59).
        created(body);

        assertThat(itemRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("#3024 - a semantically invalid snake_case body is validated and rejected with its i18n key")
    void invalidSnakeCaseBody_isValidatedAndRejected() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "correct_index out of range.",
                  "payload": { "options": ["a", "b"] },
                  "criterion": { "correct_index": 5 }
                }
                """;

        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("criterion.correct_index")))
                .andExpect(jsonPath("$.message").value(containsString("item.criterion.multiple_choice.correct_index_out_of_range")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("Plan B / #3024 - un PUT con criterion camelCase crea una version guardada y devuelta en snake_case")
    void editInSnakeCase_createsNewVersionKeepingItemIdAndStoresSnakeCase() throws Exception {
        String createBody = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "Original statement.",
                  "payload": { "options": ["a", "b"] },
                  "criterion": { "correctIndex": 0 }
                }
                """;
        long itemId = created(createBody).get("item_id").asLong();

        String editBody = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "Edited statement sent in snake_case.",
                  "payload": { "options": ["a", "b", "c"] },
                  "criterion": { "correctIndex": 2 }
                }
                """;
        ResultActions result = mockMvc.perform(asTeacher(put(BASE_URL + "/" + itemId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed(editBody)))
                .andExpect(status().isOk());
        JsonNode edited = objectMapper.readTree(result.andReturn().getResponse().getContentAsString());

        assertThat(edited.get("item_id").asLong()).isEqualTo(itemId);
        assertThat(edited.get("version_number").asInt()).isEqualTo(2);
        assertThat(edited.get("total_versions").asInt()).isEqualTo(2);
        assertThat(storedVersion(edited).getCriterion()).contains("correct_index").doesNotContain("correctIndex");
        assertThat(edited.path("criterion").path("correct_index").asInt()).isEqualTo(2);
        assertThat(edited.path("criterion").has("correctIndex")).isFalse();
    }

    @Test
    @DisplayName("#3024 - normalization keeps the values, it does not only rewrite the keys")
    void normalizationPreservesValues() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "The stored value must survive normalization.",
                  "payload": { "options": ["a", "b", "c"] },
                  "criterion": { "correct_index": 2 }
                }
                """;

        ItemVersionEntity version = storedVersion(created(body));
        JsonNode storedCriterion = objectMapper.readTree(version.getCriterion());

        assertThat(storedCriterion.get("correct_index").asInt()).isEqualTo(2);
    }

    // ---------- HU7289: rechazo de alias antiguos de statement y type con 400 ----------

    @Test
    @DisplayName("HU7289 - a body with legacy alias 'item_type' is rejected with 400")
    void createWithLegacyItemTypeAlias_isRejectedWith400() throws Exception {
        String body = """
                {
                  "item_type": "MULTIPLE_CHOICE",
                  "statement": "Which keyword marks a constant in Java?",
                  "payload": { "options": ["final", "static", "abstract"] },
                  "criterion": { "correct_index": 0 }
                }
                """;

        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("type: item.type.required")));

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU7289 - a body with legacy alias 'enunciado' is rejected with 400")
    void createWithLegacyEnunciadoAlias_isRejectedWith400() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "enunciado": "Which keyword marks a constant in Java?",
                  "payload": { "options": ["final", "static", "abstract"] },
                  "criterion": { "correct_index": 0 }
                }
                """;

        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("statement: item.statement.required")));

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
    }

    @Test
    @DisplayName("HU7289 - a body with legacy alias 'item_statement' is rejected with 400")
    void createWithLegacyItemStatementAlias_isRejectedWith400() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "item_statement": "Which keyword marks a constant in Java?",
                  "payload": { "options": ["final", "static", "abstract"] },
                  "criterion": { "correct_index": 0 }
                }
                """;

        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("statement: item.statement.required")));

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
    }

    // ---------- #3025: a valid create persists item and version for each of the four types ----------

    @Test
    @DisplayName("#3025 - a valid MULTIPLE_CHOICE create is persisted")
    void validMultipleChoice_isPersisted() throws Exception {
        String statement = "Which of these is a JVM language?";
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "%s",
                  "payload": { "options": ["Kotlin", "Swift", "Rust"] },
                  "criterion": { "correct_index": 0 }
                }
                """.formatted(statement);

        assertAltaPersisted(created(body), ItemType.MULTIPLE_CHOICE, statement);
    }

    @Test
    @DisplayName("#3025 - a valid TRUE_FALSE create is persisted")
    void validTrueFalse_isPersisted() throws Exception {
        String statement = "The JVM executes bytecode.";
        String body = """
                {
                  "type": "TRUE_FALSE",
                  "statement": "%s",
                  "payload": {},
                  "criterion": { "correct_value": true }
                }
                """.formatted(statement);

        assertAltaPersisted(created(body), ItemType.TRUE_FALSE, statement);
    }

    @Test
    @DisplayName("#3025 - a valid MATCHING create is persisted")
    void validMatching_isPersisted() throws Exception {
        String statement = "Match each language to its runtime.";
        String body = """
                {
                  "type": "MATCHING",
                  "statement": "%s",
                  "payload": { "left": ["Java", "Python"], "right": ["JVM", "CPython"] },
                  "criterion": { "pairs": [
                    { "left": "Java", "right": "JVM" },
                    { "left": "Python", "right": "CPython" }
                  ] }
                }
                """.formatted(statement);

        assertAltaPersisted(created(body), ItemType.MATCHING, statement);
    }

    @Test
    @DisplayName("#3025 - a valid ORDERING create is persisted")
    void validOrdering_isPersisted() throws Exception {
        String statement = "Order the software lifecycle phases.";
        String body = """
                {
                  "type": "ORDERING",
                  "statement": "%s",
                  "payload": { "items": ["Analysis", "Design", "Coding"] },
                  "criterion": { "order": ["Analysis", "Design", "Coding"] }
                }
                """.formatted(statement);

        assertAltaPersisted(created(body), ItemType.ORDERING, statement);
    }

    @Test
    @DisplayName("HU37 - a valid SHORT_ANSWER create is persisted (gap left open after #3025, which only covered the four HU12 types)")
    void validShortAnswer_isPersisted() throws Exception {
        String statement = "Which design principle hides internal state?";
        String body = """
                {
                  "type": "SHORT_ANSWER",
                  "statement": "%s",
                  "payload": {},
                  "criterion": { "answers": ["Encapsulamiento", "Encapsulation"] }
                }
                """.formatted(statement);

        assertAltaPersisted(created(body), ItemType.SHORT_ANSWER, statement);
    }

    @Test
    @DisplayName("#3025 - an invalid create writes nothing: no item, no version, no audit")
    void invalidCreate_persistsNothing() throws Exception {
        String body = """
                {
                  "type": "MULTIPLE_CHOICE",
                  "statement": "A single option is not a valid multiple choice.",
                  "payload": { "options": ["only-one"] },
                  "criterion": { "correct_index": 0 }
                }
                """;

        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
        assertThat(itemAuditRepository.count()).isZero();
    }

    @Test
    @DisplayName("#3025 - a create without identity headers is rejected with 401 and persists nothing")
    void createWithoutIdentity_isUnauthorizedAndPersistsNothing() throws Exception {
        String body = """
                {
                  "type": "TRUE_FALSE",
                  "statement": "No identity headers on this request.",
                  "payload": {},
                  "criterion": { "correct_value": false }
                }
                """;

        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        assertThat(itemRepository.count()).isZero();
    }

    // ---------- helpers ----------

    /** Performs the POST as the teacher, expects 201 and returns the parsed response body. */
    private JsonNode created(final String body) throws Exception {
        ResultActions result = mockMvc.perform(asTeacher(post(BASE_URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Reads back the persisted version pointed at by the response's itemVersionId. */
    private ItemVersionEntity storedVersion(final JsonNode response) {
        return itemVersionRepository.findById(response.get("item_version_id").asLong()).orElseThrow();
    }

    /** Asserts the create landed in the database as an active item with its first version. */
    private void assertAltaPersisted(final JsonNode response, final ItemType expectedType, final String expectedStatement) {
        assertThat(response.get("type").asText()).isEqualTo(expectedType.name());
        assertThat(response.get("version_number").asInt()).isEqualTo(1);
        assertThat(response.get("total_versions").asInt()).isEqualTo(1);

        ItemEntity item = itemRepository.findById(response.get("item_id").asLong()).orElseThrow();
        assertThat(item.getAuthorId()).isEqualTo(TEACHER);
        assertThat(item.getDeletedAt()).isNull();

        ItemVersionEntity version = storedVersion(response);
        assertThat(version.getType()).isEqualTo(expectedType);
        assertThat(version.getStatement()).isEqualTo(expectedStatement);
        assertThat(version.getVersionNumber()).isEqualTo(1);
        assertThat(version.getPayload()).isNotBlank();
        assertThat(version.getCriterion()).isNotBlank();
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder builder) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, ROLE);
    }
}

