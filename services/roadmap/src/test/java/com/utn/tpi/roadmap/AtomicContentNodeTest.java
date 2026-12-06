package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * B-02/B-03: el alta del nodo y el vínculo del material son atómicos, y un nodo
 * CONTENT disponible no puede quedar sin material.
 */
@SpringBootTest
class AtomicContentNodeTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private SectionRepository sections;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private CoursesMaterialClient materials;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID courseSection = UUID.randomUUID();

    private final UUID material = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        section = createSection();
        SectionEntity unit = sections.findById(UUID.fromString(section)).orElseThrow();
        unit.setCourseSectionId(courseSection);
        sections.save(unit);
        when(materials.materialOf(course, List.of(courseSection))).thenReturn(List.of(
                new CourseMaterial(material, courseSection, "Punteros", "FILE",
                        MaterialPublicationStatus.PUBLISHED, null, null)));
    }

    @Test
    void createsTheNodeAndTheContentLinkInOneCall() throws Exception {
        String nodeId = createContent(contentBody("Lectura", material, true), null);

        NodeEntity saved = nodes.findById(UUID.fromString(nodeId)).orElseThrow();
        assertEquals(material, saved.getContentId());
    }

    @Test
    void rejectsAnUnknownMaterialAndCreatesNothing() throws Exception {
        UUID unknown = UUID.randomUUID();
        when(materials.materialOf(course, List.of(courseSection))).thenReturn(List.of());

        mvc.perform(nodeRequest(contentBody("Lectura desconocida", unknown, true)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_CONTENT_UNKNOWN"));

        assertFalse(nodes.findBySectionOrderBySortOrderAsc(sections.findById(UUID.fromString(section)).orElseThrow())
                .stream().anyMatch(node -> "Lectura desconocida".equals(node.getName())));
    }

    @Test
    void rejectsAvailableContentWithoutMaterial() throws Exception {
        mvc.perform(nodeRequest("{\"type\":\"CONTENT\",\"name\":\"Sin material\",\"sort_order\":1,"
                        + "\"available\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_CONTENT_REQUIRED"))
                .andExpect(jsonPath("$.detail").value(containsString("material")))
                // En el alta el nodo no tiene id: el mensaje nombra al nodo, no dice «null».
                .andExpect(jsonPath("$.detail").value(containsString("Sin material")))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(containsString("null"))));
    }

    @Test
    void allowsAnUnavailablePlaceholder() throws Exception {
        mvc.perform(nodeRequest("{\"type\":\"CONTENT\",\"name\":\"Placeholder\",\"sort_order\":1,"
                        + "\"available\":false}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.available").value(false));
    }

    @Test
    void allowsAnAvailableContentWithResourceUrl() throws Exception {
        mvc.perform(nodeRequest("{\"type\":\"CONTENT\",\"name\":\"Con URL\",\"sort_order\":1,"
                        + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.available").value(true));
    }

    @Test
    void rejectsContentIdOnANodeThatIsNotContent() throws Exception {
        mvc.perform(nodeRequest("{\"type\":\"UNIT\",\"name\":\"Unidad\",\"sort_order\":1,"
                        + "\"content_id\":\"" + material + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_NOT_CONTENT"));
    }

    @Test
    void duplicateNameStillWinsOverTheMaterialRule() throws Exception {
        createContent("{\"type\":\"CONTENT\",\"name\":\"Repetido\",\"sort_order\":1,\"available\":false}", null);

        mvc.perform(nodeRequest("{\"type\":\"CONTENT\",\"name\":\"Repetido\",\"sort_order\":2,"
                        + "\"available\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_DUPLICATE_NAME"));
    }

    @Test
    void unlinkingForcesTheNodeUnavailable() throws Exception {
        String nodeId = createContent(contentBody("Lectura", material, true), null);

        mvc.perform(patch(API + "/nodes/" + nodeId + "/content").with(actingAs(professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content_id\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content_id").doesNotExist())
                .andExpect(jsonPath("$.data.available").value(false));

        assertNull(nodes.findById(UUID.fromString(nodeId)).orElseThrow().getContentId());
        assertFalse(nodes.findById(UUID.fromString(nodeId)).orElseThrow().isAvailable());
    }

    @Test
    void patchCannotClearTheOnlyMaterialOfAnAvailableContent() throws Exception {
        String nodeId = createContent("{\"type\":\"CONTENT\",\"name\":\"Con URL\",\"sort_order\":1,"
                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}", null);

        mvc.perform(patch(API + "/nodes/" + nodeId).with(actingAs(professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"resource_url\":\"\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_CONTENT_REQUIRED"));
    }

    @Test
    void putCannotLeaveAnAvailableContentWithoutMaterial() throws Exception {
        String nodeId = createContent("{\"type\":\"CONTENT\",\"name\":\"Con URL\",\"sort_order\":1,"
                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}", null);

        mvc.perform(put(API + "/nodes/" + nodeId).with(actingAs(professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"Con URL\",\"sort_order\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_CONTENT_REQUIRED"));
    }

    @Test
    void enablingAnAvailablePlaceholderWithoutMaterialIsRejected() throws Exception {
        String nodeId = createContent("{\"type\":\"CONTENT\",\"name\":\"Placeholder\",\"sort_order\":1,"
                + "\"available\":false}", null);

        mvc.perform(patch(API + "/nodes/" + nodeId + "/availability").with(actingAs(professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_CONTENT_REQUIRED"));
    }

    @Test
    void idempotencyKeyReplaysTheAtomicCreation() throws Exception {
        String body = contentBody("Lectura idempotente", material, true);
        String first = createContent(body, "key-atomic-content-1");
        String second = createContent(body, "key-atomic-content-1");

        assertEquals(first, second);
        assertEquals(1, nodes.findBySectionOrderBySortOrderAsc(sections.findById(UUID.fromString(section))
                        .orElseThrow()).stream()
                .filter(node -> "Lectura idempotente".equals(node.getName())).count());
    }

    private String createSection() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(actingAs(professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String createContent(String body, String idempotencyKey) throws Exception {
        ResultActions result = mvc.perform(nodeRequest(body, idempotencyKey))
                .andExpect(status().isCreated());
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.data.id");
    }

    private MockHttpServletRequestBuilder nodeRequest(String body) {
        return nodeRequest(body, null);
    }

    private MockHttpServletRequestBuilder nodeRequest(String body, String idempotencyKey) {
        MockHttpServletRequestBuilder request = post(API + "/sections/" + section + "/nodes")
                .with(actingAs(professor)).contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return request;
    }

    private String contentBody(String name, UUID contentId, boolean available) {
        return "{\"type\":\"CONTENT\",\"name\":\"" + name + "\",\"sort_order\":1,"
                + "\"available\":" + available + ",\"content_id\":\"" + contentId + "\"}";
    }

    private static RequestPostProcessor actingAs(UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
