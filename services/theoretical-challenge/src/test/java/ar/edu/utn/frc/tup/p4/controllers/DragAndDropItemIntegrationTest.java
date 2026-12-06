package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest
@Transactional
@DisplayName("HU39: altas HTTP de las tres variantes con validacion y persistencia reales")
class DragAndDropItemIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private ItemRepository repository;
    @Autowired
    private ItemVersionRepository versionRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
    }

    private ObjectNode request(final ItemType type) {
        ObjectNode request = mapper.createObjectNode().put("statement", "Ubique cada elemento")
                .put("type", type.name());
        if (type == ItemType.MISSING_WORD) {
            request.set("payload", mapper.readTree("""
                    {"interaction":"drag", "text":"La capital es ___", "gaps":[{"options":["Paris","Roma"]}]}
                    """));
            request.set("criterion", mapper.readTree("{\"gaps\":[{\"correct_index\":0}]}"));
        } else {
            request.set("payload", mapper.readTree("""
                    {"image_url":"https://example.invalid/map.png", "markers":["Capital"],
                     "zones":[{"id":"capital","shape":"point","x":10,"y":20}]}
                    """));
            request.set("criterion", mapper.readTree("""
                    {"matches":[{"marker_index":0,"zone_id":"capital","shape":"point",
                      "x":10,"y":20,"tolerance":5}]}
                    """));
        }
        return request;
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {
            "DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE", "MISSING_WORD"})
    @DisplayName("Un profesor puede dar de alta cada variante y se persiste una pregunta")
    void create_shouldPersist_whenVariantIsValid(final ItemType type) throws Exception {
        long initialCount = repository.count();

        var result = mockMvc.perform(post("/api/theoretical-challenge/items")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8f265881-9f64-5bac-8e7d-307dbf2a28b5")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request(type))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value(type.name()))
                .andExpect(jsonPath("$.item_id").isNumber())
                .andExpect(jsonPath("$.item_version_id").isNumber())
                .andExpect(jsonPath("$.version_number").value(1))
                .andReturn();

        assertThat(repository.count()).isEqualTo(initialCount + 1);
        long versionId = mapper.readTree(result.getResponse().getContentAsString()).path("item_version_id").asLong();
        var version = versionRepository.findById(versionId).orElseThrow();
        assertThat(version.getType()).isEqualTo(type);
        assertThat(mapper.readTree(version.getPayload())).isEqualTo(request(type).path("payload"));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {
            "DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE", "MISSING_WORD"})
    @DisplayName("Un criterio mal armado devuelve 400 sin persistir preguntas")
    void create_shouldRejectWithoutPersisting_whenCriterionIsMalformed(final ItemType type) throws Exception {
        long initialCount = repository.count();
        ObjectNode request = request(type);
        request.set("criterion", mapper.createObjectNode());

        mockMvc.perform(post("/api/theoretical-challenge/items")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8f265881-9f64-5bac-8e7d-307dbf2a28b5")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());

        assertThat(repository.count()).isEqualTo(initialCount);
    }
}
