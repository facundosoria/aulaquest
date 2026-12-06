package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Asistentes de IA del nodo (tutor, corrector): viajan en el cuerpo del nodo,
 * {@code null} es «sin override» (hereda los del desafío) y la lista vacía es
 * «ninguno». El nodo nace sin override, así que el panel puede decir que hereda.
 */
@SpringBootTest
class NodeAiRolesTest {

    private static final String API = "/api/roadmap";

    /** Nodo de contenido con la eterna sección de siempre: el cuerpo del PUT es el mínimo. */
    private static final String MINIMAL_BODY =
            "{\"type\":\"CONTENT\",\"name\":\"%s\",\"sort_order\":1,\"mandatory\":false,"
                    + "\"lives_policy\":\"STANDARD\"";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(courseAiPolicy.isAiEnabled(any())).thenReturn(true);
    }

    @Test
    @DisplayName("el nodo nace sin asistentes y sin override")
    void newNodeHasNoOverride() throws Exception {
        String section = newSection();
        String node = createNode(section, "");

        assertThat(stored(node).getAiRoles()).isNull();
        mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].ai_roles")
                        .doesNotExist());
    }

    @Test
    @DisplayName("el cuerpo del nodo guarda los asistentes y los devuelve")
    void savesTheAssistants() throws Exception {
        String section = newSection();
        String node = createNode(section, ",\"ai_roles\":[\"TUTOR\",\"CORRECTOR\"]");

        assertThat(stored(node).getAiRoles()).isEqualTo("CORRECTOR,TUTOR");
        mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].ai_roles[0]")
                        .value("CORRECTOR"))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + node + "')].ai_roles[1]")
                        .value("TUTOR"));
    }

    @Test
    @DisplayName("una lista vacía es «ninguno» y no «sin override»")
    void emptyListIsNone() throws Exception {
        String section = newSection();
        String node = createNode(section, ",\"ai_roles\":[]");

        assertThat(stored(node).getAiRoles()).isEmpty();
    }

    @Test
    @DisplayName("un asistente nulo responde 400 con el código del catálogo, no 500")
    void refusesANullAssistant() throws Exception {
        String section = newSection();

        mvc.perform(post(API + "/sections/" + section + "/nodes").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("n-" + UUID.randomUUID(), ",\"ai_roles\":[null]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_ROLE_UNKNOWN"));
    }

    @Test
    @DisplayName("rechaza los asistentes que no están en el catálogo")
    void refusesUnknownAssistants() throws Exception {
        String section = newSection();

        mvc.perform(post(API + "/sections/" + section + "/nodes").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("n-" + UUID.randomUUID(), ",\"ai_roles\":[\"TUTOR\",\"JUEZ\"]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_ROLE_UNKNOWN"));
    }

    @Test
    @DisplayName("el PUT completo sin ai_roles conserva los asistentes guardados")
    void putWithoutAiRolesKeepsTheOverride() throws Exception {
        String section = newSection();
        String node = createNode(section, ",\"ai_roles\":[\"TUTOR\"]");
        assertThat(stored(node).getAiRoles()).isEqualTo("TUTOR");

        mvc.perform(put(API + "/nodes/" + node).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("n-" + UUID.randomUUID(), "")))
                .andExpect(status().isOk());

        assertThat(stored(node).getAiRoles()).isEqualTo("TUTOR");
    }

    @Test
    @DisplayName("el PUT completo con ai_roles nulo vuelve a heredar los del desafío")
    void putWithExplicitNullInherits() throws Exception {
        String section = newSection();
        String node = createNode(section, ",\"ai_roles\":[\"TUTOR\"]");

        mvc.perform(put(API + "/nodes/" + node).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("n-" + UUID.randomUUID(), ",\"ai_roles\":null")))
                .andExpect(status().isOk());

        assertThat(stored(node).getAiRoles()).isNull();
    }

    @Test
    @DisplayName("el PATCH del nodo guarda los asistentes sin tocar el resto")
    void patchSavesTheAssistants() throws Exception {
        String section = newSection();
        String node = createNode(section, "");

        mvc.perform(patch(API + "/nodes/" + node).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_roles\":[\"CORRECTOR\"]}"))
                .andExpect(status().isOk());

        assertThat(stored(node).getAiRoles()).isEqualTo("CORRECTOR");

        mvc.perform(patch(API + "/nodes/" + node).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_roles\":null}"))
                .andExpect(status().isOk());

        assertThat(stored(node).getAiRoles()).isNull();
    }

    @Test
    @DisplayName("el PATCH que no menciona ai_roles conserva los guardados")
    void patchWithoutAiRolesKeepsTheOverride() throws Exception {
        String section = newSection();
        String node = createNode(section, ",\"ai_roles\":[\"TUTOR\"]");

        mvc.perform(patch(API + "/nodes/" + node).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Otro-Nombre\"}"))
                .andExpect(status().isOk());

        assertThat(stored(node).getAiRoles()).isEqualTo("TUTOR");
    }

    @Test
    @DisplayName("el PATCH de la marca de IA acepta «sin override» con null")
    void usesAiAcceptsNoOverride() throws Exception {
        String section = newSection();
        String node = createNode(section, "");

        mvc.perform(patch(API + "/nodes/" + node + "/ai").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"uses_ai\":true,\"ai_mode\":\"TUTOR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uses_ai").value(true));

        mvc.perform(patch(API + "/nodes/" + node + "/ai").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"uses_ai\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uses_ai").doesNotExist());

        assertThat(stored(node).getUsesAi()).isNull();
    }

    private String createNode(String sectionId, String extra) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                body("n-" + UUID.randomUUID(), extra));
    }

    private String body(String name, String extra) {
        return MINIMAL_BODY.formatted(name) + extra + "}";
    }

    private NodeEntity stored(String nodeId) {
        return nodes.findById(UUID.fromString(nodeId)).orElseThrow();
    }

    private String newSection() throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAs() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            // La plataforma ya es multi-organización: sin organización la ruta no existe.
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
