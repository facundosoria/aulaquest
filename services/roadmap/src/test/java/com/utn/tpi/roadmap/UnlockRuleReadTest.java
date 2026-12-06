package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.NodeType;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-59 y HU-58, T-59.1: el editor lee el árbol de reglas de cada nodo y de cada unidad. Cubre la
 * lectura del roadmap por curso y por id, las reglas anidadas y las planas (que se leen con el mismo
 * formato), los elementos sin reglas, las hojas dadas de baja y la respuesta de un nodo suelto.
 */
@SpringBootTest
class UnlockRuleReadTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    // ---------------------------------------------------------------- nodos

    @Test
    @DisplayName("la lectura del roadmap trae el árbol anidado de un nodo")
    void theRoadmapReadReturnsANestedRule() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))));

        Map<String, Object> rule = nodeRule(target);

        assertEquals("AND", rule.get("op"));
        List<Map<String, Object>> operands = operands(rule);
        assertEquals(2, operands.size());
        assertEquals(a, operands.get(0).get("element_id"));
        assertEquals("OR", operands.get(1).get("op"));
        assertEquals(List.of(b, c), operands(operands.get(1)).stream().map(o -> o.get("element_id")).toList());
    }

    @Test
    @DisplayName("una regla plana se lee con el mismo formato: un grupo de un nivel")
    void aFlatRuleIsReadAsAOneGroupTree() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(patch(API + "/nodes/" + target + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"OR\",\"prerequisite_node_ids\":[\"" + a + "\",\"" + b + "\"]}"))
                .andExpect(status().isOk());

        Map<String, Object> rule = nodeRule(target);

        assertEquals("OR", rule.get("op"));
        assertEquals(List.of(a, b), operands(rule).stream().map(o -> o.get("element_id")).toList());
    }

    @Test
    @DisplayName("un nodo sin prerrequisitos no trae el campo rule")
    void aNodeWithoutPrerequisitesHasNoRuleField() throws Exception {
        String target = newNode();

        assertFalse(nodeJson(target).containsKey("rule"));
    }

    @Test
    @DisplayName("quitar las reglas de un nodo hace que deje de traer rule")
    void clearingTheRulesRemovesTheField() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b))));
        assertTrue(nodeJson(target).containsKey("rule"));

        saveNodeRule(target, "{\"op\":\"AND\",\"operands\":[]}");

        assertFalse(nodeJson(target).containsKey("rule"));
    }

    @Test
    @DisplayName("los campos de siempre del nodo no cambian: modo, prerrequisitos planos y contenido")
    void theExistingNodeFieldsAreUntouched() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))));

        Map<String, Object> node = nodeJson(target);

        assertEquals("AND", node.get("prerequisite_mode"));
        assertEquals(List.of(a, b, c), node.get("prerequisite_node_ids"));
        assertTrue(node.containsKey("content_id"));
        assertTrue(node.containsKey("available"));
        assertEquals(target, node.get("id"));
    }

    @Test
    @DisplayName("un nodo dado de baja no aparece como hoja en la lectura")
    void aDeletedNodeIsNotShownAsALeaf() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))));

        mvc.perform(delete(API + "/nodes/" + b).with(actingAs())).andExpect(status().isNoContent());

        Map<String, Object> rule = nodeRule(target);
        List<Map<String, Object>> operands = operands(rule);
        assertEquals(a, operands.get(0).get("element_id"));
        assertEquals(List.of(c), operands(operands.get(1)).stream().map(o -> o.get("element_id")).toList());
    }

    @Test
    @DisplayName("si se dan de baja todas las hojas el nodo deja de traer rule")
    void aRuleWithEveryLeafDeletedDisappears() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b))));

        mvc.perform(delete(API + "/nodes/" + a).with(actingAs())).andExpect(status().isNoContent());
        mvc.perform(delete(API + "/nodes/" + b).with(actingAs())).andExpect(status().isNoContent());

        assertFalse(nodeJson(target).containsKey("rule"));
    }

    @Test
    @DisplayName("la lectura por id de roadmap trae las mismas reglas que la lectura por curso")
    void theReadByRoadmapIdMatchesTheReadByCourse() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b))));
        String byCourse = mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String roadmapId = JsonPath.read(byCourse, "$.data.id");

        String byRoadmap = mvc.perform(get(API + "/roadmaps/" + roadmapId).with(actingAs()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        Object ruleByCourse = JsonPath.read(byCourse, "$.data.sections[*].nodes[?(@.id=='" + target + "')].rule");
        Object ruleByRoadmap = JsonPath.read(byRoadmap, "$.data.sections[*].nodes[?(@.id=='" + target + "')].rule");
        assertEquals(ruleByCourse, ruleByRoadmap);
    }

    @Test
    @DisplayName("la respuesta de reenviar el árbol con otra raíz trae el árbol con el operador nuevo")
    void theRulesAnswerCarriesTheTreeWithTheNewRoot() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))));

        mvc.perform(patch(API + "/nodes/" + target + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rule\":" + orOf(leafJson(a), orOf(leafJson(b), leafJson(c))) + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.op").value("OR"))
                .andExpect(jsonPath("$.data.rule.operands[0].element_id").value(a))
                .andExpect(jsonPath("$.data.rule.operands[1].op").value("OR"));
    }

    @Test
    @DisplayName("la respuesta de un nodo sin reglas no trae rule")
    void theAnswerOfARulelessNodeHasNoRule() throws Exception {
        String target = newNode();

        mvc.perform(patch(API + "/nodes/" + target + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"OR\",\"prerequisite_node_ids\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule").doesNotExist());
    }

    @Test
    @DisplayName("un prerrequisito suelto agregado a un nodo con árbol se lee dentro del árbol")
    void aLoosePrerequisiteShowsUpInTheRead() throws Exception {
        String a = newNode();
        String b = newNode();
        String extra = newNode();
        String target = newNode();
        saveNodeRule(target, andOf(leafJson(a), orOf(leafJson(b))));

        mvc.perform(post(API + "/nodes/" + target + "/prerequisites").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + extra + "\"}"))
                .andExpect(status().isCreated());

        List<Map<String, Object>> operands = operands(nodeRule(target));
        assertEquals(3, operands.size());
        assertEquals(extra, operands.get(2).get("element_id"));
    }

    // ---------------------------------------------------------------- secciones

    @Test
    @DisplayName("la lectura trae el árbol anidado de una sección")
    void theReadReturnsANestedSectionRule() throws Exception {
        String s1 = newSection();
        String s2 = newSection();
        String s3 = newSection();
        String s4 = newSection();
        saveSectionRule(s4, andOf(leafJson(s1), orOf(leafJson(s2), leafJson(s3))));

        Map<String, Object> rule = sectionRule(s4);

        assertEquals("AND", rule.get("op"));
        assertEquals(s1, operands(rule).get(0).get("element_id"));
        assertEquals("OR", operands(rule).get(1).get("op"));
    }

    @Test
    @DisplayName("una regla plana de sección se lee como un grupo de un nivel")
    void aFlatSectionRuleIsReadAsAOneGroupTree() throws Exception {
        String s1 = newSection();
        String s2 = newSection();
        mvc.perform(patch(API + "/sections/" + s2 + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"OR\",\"prerequisite_section_ids\":[\"" + s1 + "\"]}"))
                .andExpect(status().isOk());

        Map<String, Object> rule = sectionRule(s2);

        assertEquals("OR", rule.get("op"));
        assertEquals(List.of(s1), operands(rule).stream().map(o -> o.get("element_id")).toList());
    }

    @Test
    @DisplayName("una sección sin requisitos no trae rule, y conserva sus campos de siempre")
    void aSectionWithoutRequirementsHasNoRuleField() throws Exception {
        String s1 = newSection();

        Map<String, Object> json = sectionJson(s1);

        assertFalse(json.containsKey("rule"));
        assertEquals("AND", json.get("prerequisite_mode"));
        assertEquals(List.of(), json.get("prerequisite_section_ids"));
    }

    @Test
    @DisplayName("una unidad dada de baja no aparece como hoja en la lectura de una sección")
    void aDeletedSectionIsNotShownAsALeaf() throws Exception {
        String s1 = newSection();
        String s2 = newSection();
        String s3 = newSection();
        saveSectionRule(s3, andOf(leafJson(s1), orOf(leafJson(s2))));

        mvc.perform(delete(API + "/sections/" + s1).with(actingAs())).andExpect(status().isNoContent());

        Map<String, Object> rule = sectionRule(s3);
        assertEquals(1, operands(rule).size());
        assertEquals("OR", operands(rule).get(0).get("op"));
    }

    @Test
    @DisplayName("la respuesta de crear una sección ya trae su campo rule ausente y sus nodos intactos")
    void theSectionCreateAnswerKeepsItsShape() throws Exception {
        mvc.perform(post(API + "/courses/" + course + "/sections").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rule").doesNotExist())
                .andExpect(jsonPath("$.data.prerequisite_mode").value("AND"));
    }

    // ---------------------------------------------------------------- ayudas

    private static String leafJson(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private static String andOf(String... operands) {
        return "{\"op\":\"AND\",\"operands\":[" + String.join(",", operands) + "]}";
    }

    private static String orOf(String... operands) {
        return "{\"op\":\"OR\",\"operands\":[" + String.join(",", operands) + "]}";
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> operands(Map<String, Object> group) {
        return (List<Map<String, Object>>) group.get("operands");
    }

    private void saveNodeRule(String nodeId, String ruleJson) throws Exception {
        mvc.perform(patch(API + "/nodes/" + nodeId + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rule\":" + ruleJson + "}"))
                .andExpect(status().isOk());
    }

    private void saveSectionRule(String sectionId, String ruleJson) throws Exception {
        mvc.perform(patch(API + "/sections/" + sectionId + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rule\":" + ruleJson + "}"))
                .andExpect(status().isOk());
    }

    private String roadmapJson() throws Exception {
        return mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private Map<String, Object> nodeJson(String nodeId) throws Exception {
        List<Map<String, Object>> found = JsonPath.read(roadmapJson(),
                "$.data.sections[*].nodes[?(@.id=='" + nodeId + "')]");
        assertEquals(1, found.size());
        return found.get(0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nodeRule(String nodeId) throws Exception {
        return (Map<String, Object>) nodeJson(nodeId).get("rule");
    }

    private Map<String, Object> sectionJson(String sectionId) throws Exception {
        List<Map<String, Object>> found = JsonPath.read(roadmapJson(), "$.data.sections[?(@.id=='" + sectionId + "')]");
        assertEquals(1, found.size());
        return found.get(0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sectionRule(String sectionId) throws Exception {
        return (Map<String, Object>) sectionJson(sectionId).get("rule");
    }

    private String newNode() throws Exception {
        if (section == null) {
            section = newSection();
        }
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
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

    /** Headers injected by the Gateway. */
    private RequestPostProcessor actingAs() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
