package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.models.ItemBankQuery;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryFilter;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class ItemControllerTest {

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ItemService itemService;

    private MockMvc mockMvc;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String AUTHOR_ID = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .defaultRequest(get("/").param("cohortId", COURSE.toString()))
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("API-01: alta y edicion rechazan enunciado y JSON demasiado grandes")
    void rejectsOversizedItemsBeforeCallingService() throws Exception {
        final ObjectNode body = objectMapper.valueToTree(requestWith("x".repeat(10_001)));
        for (var request : List.of(post(BASE_URL), put(BASE_URL + "/1"))) {
            mockMvc.perform(request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                            .header(IdentityHeaders.USER_ID, AUTHOR_ID).header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                            .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                    .andExpect(status().isBadRequest());
        }
        body.put("statement", "Consigna");
        ((ObjectNode) body.path("payload")).put("extra", "x".repeat(262_144));
        for (var request : List.of(post(BASE_URL), put(BASE_URL + "/1"))) {
            mockMvc.perform(request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                            .header(IdentityHeaders.USER_ID, AUTHOR_ID).header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                            .contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(itemService);
    }

    @Test
    @DisplayName("API-02: un elemento null en question_edits se rechaza con 400")
    void rejectsNullQuestionEdit() throws Exception {
        mockMvc.perform(post(BASE_URL + "/impact-preview")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, AUTHOR_ID).header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question_edits\":[null]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(itemService);
    }

    /** Un request valido de opcion multiple con el enunciado que se le pida (HU12). */
    private static ItemRequestDto requestWith(final String statement) {
        return ItemRequestDto.builder()
                .statement(statement)
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a", "b"))
                .criterion(correctIndex(0))
                .build();
    }

    private static JsonNode multipleChoicePayload(final String... options) {
        final ArrayNode optionsNode = JsonNodeFactory.instance.arrayNode();
        for (final String option : options) {
            optionsNode.add(option);
        }
        return JsonNodeFactory.instance.objectNode().set("options", optionsNode);
    }

    private static JsonNode correctIndex(final int index) {
        return JsonNodeFactory.instance.objectNode().put("correct_index", index);
    }

    @Test
    @DisplayName("CA1 - POST /teoricos/items returns 201 with itemId and itemVersionId")
    void createItem_shouldReturn201Created_withItemIdAndItemVersionId() throws Exception {
        ItemRequestDto request = requestWith("What is an Abstract Class?");
        ItemResponseDto response = ItemResponseDto.builder()
                .itemId(10L)
                .itemVersionId(1L)
                .versionNumber(1)
                .statement("What is an Abstract Class?")
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a", "b"))
                .criterion(correctIndex(0))
                .authorId(AUTHOR_ID)
                .totalVersions(1)
                .createdAt(Instant.now())
                .build();

        when(itemService.createItem(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR_ID), any(UUID.class))).thenReturn(response);

        mockMvc.perform(post(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.item_id").value(10))
                .andExpect(jsonPath("$.item_version_id").value(1))
                .andExpect(jsonPath("$.version_number").value(1))
                .andExpect(jsonPath("$.statement").value("What is an Abstract Class?"))
                .andExpect(jsonPath("$.type").value("MULTIPLE_CHOICE"))
                .andExpect(jsonPath("$.total_versions").value(1));
    }

    @Test
    @DisplayName("HU123: POST /teoricos/items lee ai_correction del wire y la devuelve con ese nombre")
    void createItem_shouldReadAndWriteAiCorrectionInSnakeCase() throws Exception {
        final ObjectNode body = objectMapper.valueToTree(requestWith("What is polymorphism?"));
        body.put("ai_correction", true);
        final ItemResponseDto response = ItemResponseDto.builder()
                .itemId(10L)
                .itemVersionId(1L)
                .versionNumber(1)
                .statement("What is polymorphism?")
                .type(ItemType.MULTIPLE_CHOICE)
                .aiCorrection(true)
                .authorId(AUTHOR_ID)
                .totalVersions(1)
                .createdAt(Instant.now())
                .build();
        final ArgumentCaptor<ItemRequestDto> received = ArgumentCaptor.forClass(ItemRequestDto.class);
        when(itemService.createItem(eq(TestOrganizations.PRIMARY), received.capture(), eq(AUTHOR_ID), any(UUID.class)))
                .thenReturn(response);

        mockMvc.perform(post(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ai_correction").value(true));

        assertThat(received.getValue().getAiCorrection()).isTrue();
    }

    @Test
    @DisplayName("CA2 - PUT /teoricos/items/{itemId} returns 200 with new itemVersionId")
    void updateItem_shouldReturn200Ok_withNewItemVersionId() throws Exception {
        Long itemId = 10L;
        ItemRequestDto request = requestWith("What is an Interface in OOP?");
        ItemResponseDto response = ItemResponseDto.builder()
                .itemId(itemId)
                .itemVersionId(2L)
                .versionNumber(2)
                .statement("What is an Interface in OOP?")
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a", "b"))
                .criterion(correctIndex(0))
                .authorId(AUTHOR_ID)
                .totalVersions(2)
                .createdAt(Instant.now())
                .build();

        when(itemService.updateItem(eq(TestOrganizations.PRIMARY), eq(itemId), any(ItemRequestDto.class), eq(AUTHOR_ID))).thenReturn(response);

        mockMvc.perform(put(BASE_URL + "/" + itemId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(10))
                .andExpect(jsonPath("$.item_version_id").value(2))
                .andExpect(jsonPath("$.version_number").value(2))
                .andExpect(jsonPath("$.statement").value("What is an Interface in OOP?"))
                .andExpect(jsonPath("$.total_versions").value(2));
    }

    @Test
    @DisplayName("CA4 - GET /teoricos/items returns 200 with list of active items")
    void listItems_shouldReturn200Ok_withListOfItems() throws Exception {
        ItemSummaryResponse item1 = new ItemSummaryResponse(1L, 10L, 2, "Item 1 statement",
                ItemType.MULTIPLE_CHOICE, AUTHOR_ID, 2, Instant.now(), 0L, null, null, List.of(), null);

        when(itemService.listItems(eq(TestOrganizations.PRIMARY), eq(AUTHOR_ID),
                eq(new ItemBankQuery(null, null, null, new ItemCategoryFilter(null, null, COURSE), COURSE, 0, 10))))
                .thenReturn(new PageResponseDto<>(List.of(item1), 0, 10, 1, 1));

        mockMvc.perform(get(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].item_id").value(1))
                .andExpect(jsonPath("$.content[0].item_version_id").value(10))
                .andExpect(jsonPath("$.content[0].version_number").value(2))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    @DisplayName("GET /teoricos/items/{itemId} returns 200 with active item details")
    void getItem_shouldReturn200Ok_withItemDetails() throws Exception {
        Long itemId = 1L;
        ItemResponseDto item = ItemResponseDto.builder()
                .itemId(itemId)
                .itemVersionId(10L)
                .versionNumber(2)
                .statement("Item 1 statement")
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a", "b"))
                .criterion(correctIndex(0))
                .authorId(AUTHOR_ID)
                .totalVersions(2)
                .createdAt(Instant.now())
                .build();

        when(itemService.getItem(TestOrganizations.PRIMARY, itemId, AUTHOR_ID)).thenReturn(item);

        mockMvc.perform(get(BASE_URL + "/" + itemId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(1))
                .andExpect(jsonPath("$.item_version_id").value(10))
                .andExpect(jsonPath("$.total_versions").value(2));
    }

    @Test
    @DisplayName("POST /teoricos/items rejects empty statement with 400 Bad Request")
    void createItem_shouldReturn400BadRequest_whenStatementIsBlank() throws Exception {
        ItemRequestDto blankRequest = requestWith("   ");

        mockMvc.perform(post(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(blankRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("CA2 - POST /teoricos/items rejects a multiple choice with a single option, naming the field and the i18n key")
    void createItem_shouldReturn400_whenMultipleChoiceHasFewerThanTwoOptions() throws Exception {
        ItemRequestDto request = ItemRequestDto.builder()
                .statement("Only one option?")
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(multipleChoicePayload("a"))
                .criterion(correctIndex(0))
                .build();

        mockMvc.perform(post(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("payload.options")))
                .andExpect(jsonPath("$.message").value(containsString("item.payload.multiple_choice.options_min_size")));
    }

    @Test
    @DisplayName("CA3 - POST /teoricos/items rejects an ordering key that omits a payload element")
    void createItem_shouldReturn400_whenOrderingCriterionOmitsAnElement() throws Exception {
        final ArrayNode items = JsonNodeFactory.instance.arrayNode().add("x").add("y").add("z");
        final ObjectNode payload = JsonNodeFactory.instance.objectNode().set("items", items);
        final ArrayNode order = JsonNodeFactory.instance.arrayNode().add("x").add("y");
        final ObjectNode criterion = JsonNodeFactory.instance.objectNode().set("order", order);

        ItemRequestDto request = ItemRequestDto.builder()
                .statement("Order these")
                .type(ItemType.ORDERING)
                .payload(payload)
                .criterion(criterion)
                .build();

        mockMvc.perform(post(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("criterion.order")))
                .andExpect(jsonPath("$.message").value(containsString("item.criterion.ordering.missing_element")));
    }

    @Test
    @DisplayName("CA4 - POST /teoricos/items rejects a type outside the four autograded ones")
    void createItem_shouldReturn400_whenTypeIsNotOneOfTheFour() throws Exception {
        String bodyWithUnknownType = "{"
                + "\"statement\":\"Something\","
                + "\"type\":\"OPEN_ENDED\","
                + "\"payload\":{},"
                + "\"criterion\":{}"
                + "}";

        mockMvc.perform(post(BASE_URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, AUTHOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyWithUnknownType))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Requests without identity headers are rejected with 401 Unauthorized")
    void unauthenticatedRequest_shouldReturn401Unauthorized() throws Exception {
        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isUnauthorized());
    }
}
