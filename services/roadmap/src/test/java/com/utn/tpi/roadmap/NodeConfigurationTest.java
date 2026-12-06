package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import org.junit.jupiter.api.BeforeEach;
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

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Configuración de nodo (V59): ventana de disponibilidad en unidades y nodos, y
 * XP base, intentos permitidos y tiempo límite en el nodo. Se guarda por el
 * editor, viaja en las respuestas y se valida con el 400 de siempre.
 */
@SpringBootTest
class NodeConfigurationTest {

    private static final String API = "/api/roadmap";

    private static final String FROM = "2026-01-10T10:00:00Z";

    private static final String UNTIL = "2026-02-10T10:00:00Z";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void createsASectionWithItsAvailabilityWindow() throws Exception {
        mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section(FROM, UNTIL)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.available_from").value(FROM))
                .andExpect(jsonPath("$.data.available_until").value(UNTIL));
    }

    /** El contrato acepta ISO-8601 con offset y la respuesta lo normaliza a UTC. */
    @Test
    void acceptsAnOffsetInTheWindowAndAnswersInUtc() throws Exception {
        mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(section("2026-01-10T12:00:00+02:00", "2026-02-10T12:00:00+02:00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.available_from").value(FROM))
                .andExpect(jsonPath("$.data.available_until").value(UNTIL));
    }

    @Test
    void acceptsAWindowOpenOnlyOnOneSide() throws Exception {
        mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section(FROM, null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.available_from").value(FROM))
                .andExpect(jsonPath("$.data.available_until").doesNotExist());
    }

    @Test
    void rejectsASectionWhoseWindowOpensAfterClosing() throws Exception {
        mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section(UNTIL, FROM)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_AVAILABILITY_WINDOW_INVALID"));
    }

    @Test
    void rejectsASectionPutWithAnInvertedWindow() throws Exception {
        String sectionId = createSection(section(FROM, UNTIL));

        mvc.perform(put(API + "/sections/" + sectionId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(section(UNTIL, FROM)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_AVAILABILITY_WINDOW_INVALID"))
                .andExpect(jsonPath("$.params.elementId").value(sectionId));
    }

    @Test
    void createsANodeWithWindowAndChallengeParameters() throws Exception {
        String sectionId = createSection(section(null, null));

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(node("Nodo", FROM, UNTIL, 2, 45)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.available_from").value(FROM))
                .andExpect(jsonPath("$.data.available_until").value(UNTIL))
                .andExpect(jsonPath("$.data.allowed_retries").value(2))
                .andExpect(jsonPath("$.data.time_limit_minutes").value(45));
    }

    /** Compatibilidad: un body de antes, sin los campos nuevos, se sigue guardando. */
    @Test
    void aBodyWithoutTheNewFieldsKeepsTheNodeUnconfigured() throws Exception {
        String sectionId = createSection(section(null, null));

        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(node("Nodo", null, null, null, null)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertNull(JsonPath.read(body, "$.data.available_from"));
        assertNull(JsonPath.read(body, "$.data.available_until"));
        assertNull(JsonPath.read(body, "$.data.allowed_retries"));
        assertNull(JsonPath.read(body, "$.data.time_limit_minutes"));
    }

    @Test
    void putReplacesTheNodeConfiguration() throws Exception {
        String sectionId = createSection(section(null, null));
        String nodeId = createNode(sectionId, node("Nodo", FROM, UNTIL, 2, 45));

        mvc.perform(put(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(node("Nodo", FROM, null, 0, 15)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed_retries").value(0))
                .andExpect(jsonPath("$.data.time_limit_minutes").value(15))
                .andExpect(jsonPath("$.data.available_until").doesNotExist());
    }

    @Test
    void rejectsANegativeChallengeParameter() throws Exception {
        String sectionId = createSection(section(null, null));

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(node("Nodo", null, null, -1, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void rejectsANodeWhoseWindowOpensAfterClosing() throws Exception {
        String sectionId = createSection(section(null, null));

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(node("Nodo", UNTIL, FROM, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_AVAILABILITY_WINDOW_INVALID"));
    }

    @Test
    void theRoadmapGraphExposesTheConfiguration() throws Exception {
        String sectionId = createSection(section(FROM, UNTIL));
        String nodeId = createNode(sectionId, node("Nodo", FROM, UNTIL, 2, 45));

        mvc.perform(get(API + "/courses/" + course).with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].available_from").value(FROM))
                .andExpect(jsonPath("$.data.sections[0].available_until").value(UNTIL))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + nodeId + "')].allowed_retries")
                        .value(2))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + nodeId + "')].time_limit_minutes")
                        .value(45))
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + nodeId + "')].available_from")
                        .value(FROM));
    }

    private String createSection(String json) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String createNode(String sectionId, String json) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String section(String availableFrom, String availableUntil) {
        return "{\"name\":\"Unidad\",\"sort_order\":1"
                + "," + window(availableFrom, availableUntil) + "}";
    }

    private static String node(String name, String availableFrom, String availableUntil,
                               Integer allowedRetries, Integer timeLimitMinutes) {
        return "{\"type\":\"CONTENT\",\"name\":\"" + name + "\",\"sort_order\":1,\"mandatory\":true"
                + "," + window(availableFrom, availableUntil)
                + ",\"allowed_retries\":" + allowedRetries
                + ",\"time_limit_minutes\":" + timeLimitMinutes + "}";
    }

    private static String window(String availableFrom, String availableUntil) {
        return "\"available_from\":" + quoted(availableFrom)
                + ",\"available_until\":" + quoted(availableUntil);
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
