package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.CourseGuardStubs;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of the HU11 contributions over HU10's model, with real beans
 * (H2): logical deletion (CA2), per-author isolation (CA3) and the audit trail
 * (CA4). Verifies the actual persistence, not a mocked service.
 */
@SpringBootTest
class ItemAdministrationIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** Un curso al que no pertenece ninguna de las preguntas del test. */
    private static final UUID OTHER_COURSE = UUID.fromString("00000000-0000-0000-0000-000000000222");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER_ONE = "ffc8e25e-ebe4-5219-9c79-2aafb9c980e5";
    private static final String TEACHER_TWO = "d1ea2b63-f143-5805-b7d6-f9d49d5d8b2f";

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

    @Autowired
    private MeterRegistry metrics;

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

    // ---------- CA2: logical deletion ----------

    @Test
    void logicalDeleteRemovesFromListingButKeepsTheRow() throws Exception {
        long itemId = createItem(TEACHER_ONE, "A question to delete");

        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isNoContent());

        mockMvc.perform(asUser(get(BASE_URL), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));

        ItemEntity stored = itemRepository.findById(itemId).orElseThrow();
        assertThat(stored.getDeletedAt()).isNotNull();
    }

    @Test
    void logicalDeleteIsIdempotent() throws Exception {
        long itemId = createItem(TEACHER_ONE, "A question");

        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isNoContent());
        Instant firstDeletedAt = itemRepository.findById(itemId).orElseThrow().getDeletedAt();

        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isNoContent());
        Instant secondDeletedAt = itemRepository.findById(itemId).orElseThrow().getDeletedAt();

        assertThat(secondDeletedAt).isEqualTo(firstDeletedAt);
        long deletes = itemAuditRepository.findByItemIdOrderByOccurredAtAscIdAsc(itemId).stream()
                .filter(entry -> entry.getOperation() == AuditOperation.DELETE)
                .count();
        assertThat(deletes).isEqualTo(1);
    }

    @Test
    void getDeletedItemReturns404() throws Exception {
        long itemId = createItem(TEACHER_ONE, "To be deleted");
        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isNoContent());

        mockMvc.perform(asUser(get(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isNotFound());
    }

    @Test
    void editingDeletedItemReturns404AndDoesNotAddVersion() throws Exception {
        long itemId = createItem(TEACHER_ONE, "To be deleted");
        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isNoContent());

        mockMvc.perform(asUser(put(BASE_URL + "/" + itemId), TEACHER_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestWith("Edit after delete"))))
                .andExpect(status().isNotFound());

        long updates = itemAuditRepository.findByItemIdOrderByOccurredAtAscIdAsc(itemId).stream()
                .filter(entry -> entry.getOperation() == AuditOperation.UPDATE)
                .count();
        assertThat(updates).isZero();
    }

    // ---------- CA3: isolation by course ----------

    @Test
    void teacherDoesNotSeeTheItemsOfAnotherCourse() throws Exception {
        createItem(TEACHER_ONE, "Owned by teacher one");

        mockMvc.perform(asUser(get(BASE_URL).param("cohortId", OTHER_COURSE.toString()), TEACHER_TWO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void getForeignItemReturns404WithoutRevealingContent() throws Exception {
        CourseGuardStubs.strangerToEveryCourse(courseBankGuard, TEACHER_TWO);
        final double before = metrics.counter("teoricos.access.denied", "reason", "ownership").count();
        long itemId = createItem(TEACHER_ONE, "Secret statement content");

        mockMvc.perform(asUser(get(BASE_URL + "/" + itemId), TEACHER_TWO))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", not(containsString("Secret"))));
        assertThat(metrics.counter("teoricos.access.denied", "reason", "ownership").count()).isEqualTo(before + 1);
    }

    @Test
    void getUsagesOfForeignItemReturns404AndCountsAsOwnership() throws Exception {
        CourseGuardStubs.strangerToEveryCourse(courseBankGuard, TEACHER_TWO);
        final double before = metrics.counter("teoricos.access.denied", "reason", "ownership").count();
        long itemId = createItem(TEACHER_ONE, "Secret statement content");

        mockMvc.perform(asUser(get(BASE_URL + "/" + itemId + "/contents"), TEACHER_TWO))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", not(containsString("Secret"))));
        assertThat(metrics.counter("teoricos.access.denied", "reason", "ownership").count()).isEqualTo(before + 1);
    }

    @Test
    void editingForeignItemReturns404AndDoesNotAddVersion() throws Exception {
        CourseGuardStubs.strangerToEveryCourse(courseBankGuard, TEACHER_TWO);
        final double before = metrics.counter("teoricos.access.denied", "reason", "ownership").count();
        long itemId = createItem(TEACHER_ONE, "Owned by teacher one");

        mockMvc.perform(asUser(put(BASE_URL + "/" + itemId), TEACHER_TWO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestWith("Hijacked"))))
                .andExpect(status().isNotFound());

        long updates = itemAuditRepository.findByItemIdOrderByOccurredAtAscIdAsc(itemId).stream()
                .filter(entry -> entry.getOperation() == AuditOperation.UPDATE)
                .count();
        assertThat(updates).isZero();
        assertThat(metrics.counter("teoricos.access.denied", "reason", "ownership").count()).isEqualTo(before + 1);
    }

    @Test
    void deletingForeignItemReturns404AndDoesNotMark() throws Exception {
        CourseGuardStubs.strangerToEveryCourse(courseBankGuard, TEACHER_TWO);
        final double before = metrics.counter("teoricos.access.denied", "reason", "ownership").count();
        long itemId = createItem(TEACHER_ONE, "Owned by teacher one");

        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), TEACHER_TWO))
                .andExpect(status().isNotFound());

        assertThat(itemRepository.findById(itemId).orElseThrow().getDeletedAt()).isNull();
        assertThat(metrics.counter("teoricos.access.denied", "reason", "ownership").count()).isEqualTo(before + 1);
    }

    @Test
    void requestWithoutIdentityReturns401() throws Exception {
        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isUnauthorized());
    }

    // ---------- CA4: audit trail ----------

    @Test
    void missingItemDoesNotCountAsOwnershipDenial() throws Exception {
        final double before = metrics.counter("teoricos.access.denied", "reason", "ownership").count();
        mockMvc.perform(asUser(get(BASE_URL + "/" + Long.MAX_VALUE), TEACHER_ONE))
                .andExpect(status().isNotFound());
        mockMvc.perform(asUser(put(BASE_URL + "/" + Long.MAX_VALUE), TEACHER_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestWith("No existe"))))
                .andExpect(status().isNotFound());
        mockMvc.perform(asUser(delete(BASE_URL + "/" + Long.MAX_VALUE), TEACHER_ONE))
                .andExpect(status().isNotFound());
        assertThat(metrics.counter("teoricos.access.denied", "reason", "ownership").count()).isEqualTo(before);
    }

    @Test
    void createEditAndDeleteLeaveThreeAuditEntries() throws Exception {
        long itemId = createItem(TEACHER_ONE, "Original");

        mockMvc.perform(asUser(put(BASE_URL + "/" + itemId), TEACHER_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestWith("Edited"))))
                .andExpect(status().isOk());
        mockMvc.perform(asUser(delete(BASE_URL + "/" + itemId), TEACHER_ONE))
                .andExpect(status().isNoContent());

        List<ItemAuditEntity> trail = itemAuditRepository.findByItemIdOrderByOccurredAtAscIdAsc(itemId);
        assertThat(trail).hasSize(3);
        assertThat(trail).extracting(ItemAuditEntity::getOperation)
                .containsExactlyInAnyOrder(AuditOperation.CREATE, AuditOperation.UPDATE, AuditOperation.DELETE);
        assertThat(trail).allSatisfy(entry -> {
            assertThat(entry.getAuthorId()).isEqualTo(TEACHER_ONE);
            assertThat(entry.getItemId()).isEqualTo(itemId);
            assertThat(entry.getOccurredAt()).isNotNull();
        });
    }

    // ---------- CA1: filtro por tipo (HU11) ----------

    @Test
    void listFiltersByCurrentVersionType() throws Exception {
        createItem(TEACHER_ONE, "Multiple choice question");

        ItemRequestDto trueFalse = ItemRequestDto.builder()
                .statement("True or false question")
                .type(ItemType.TRUE_FALSE)
                .payload(JsonNodeFactory.instance.objectNode())
                .criterion(JsonNodeFactory.instance.objectNode().put("correct_value", true))
                .build();
        mockMvc.perform(asUser(post(BASE_URL), TEACHER_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(trueFalse)))
                .andExpect(status().isCreated());

        mockMvc.perform(asUser(get(BASE_URL).param("type", "TRUE_FALSE"), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].type").value("TRUE_FALSE"));

        mockMvc.perform(asUser(get(BASE_URL), TEACHER_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    @Test
    void listWithInvalidTypeReturns400WithErrorApiBody() throws Exception {
        createItem(TEACHER_ONE, "A question");

        mockMvc.perform(asUser(get(BASE_URL).param("type", "NOT_A_TYPE"), TEACHER_ONE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", containsString("type")))
                .andExpect(jsonPath("$.message", containsString("MULTIPLE_CHOICE")))
                .andExpect(jsonPath("$.path").doesNotExist());
    }

    // ---------- helpers ----------

    /** Un request valido de opcion multiple con el enunciado que se le pida (HU12). */
    private static ItemRequestDto requestWith(final String statement) {
        ArrayNode options = JsonNodeFactory.instance.arrayNode().add("a").add("b");
        return ItemRequestDto.builder()
                .statement(statement)
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(JsonNodeFactory.instance.objectNode().set("options", options))
                .criterion(JsonNodeFactory.instance.objectNode().put("correct_index", 0))
                .build();
    }

    private long createItem(final String userId, final String statement) throws Exception {
        String body = mockMvc.perform(asUser(post(BASE_URL), userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestWith(statement))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("item_id").asLong();
    }

    private MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder builder, final String userId) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
