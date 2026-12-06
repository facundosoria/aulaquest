package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Red de seguridad de la caché de reglas (T-18.4): sobre un roadmap real en
 * H2, con listas planas AND y OR, un árbol anidado, una hoja dada de baja y
 * unidades oculta y dada de baja, la caché responde lo mismo que la base.
 */
@SpringBootTest
class RuleReadsParityTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Lecturas con caché. */
    @Autowired
    private CachedRuleReads cached;

    /** Lecturas contra la base. */
    @Autowired
    private DirectRuleReads direct;

    /** Fotos por roadmap, para ver que la caché responde de verdad. */
    @Autowired
    private RoadmapRuleCache cache;

    /** Carga de las fotos, espiada para contar las idas a la base. */
    @MockitoSpyBean
    private RoadmapRulesLoader loader;

    /** Unidades, para ocultar una como lo haría la sincronización. */
    @Autowired
    private SectionRepository sections;

    /** Transacciones de solo lectura, como las del gate. */
    @Autowired
    private PlatformTransactionManager transactions;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Cliente HTTP de prueba. */
    private MockMvc mvc;

    /** Cohorte nueva por test. */
    private final UUID courseId = UUID.randomUUID();

    /** Profesor dueño de la cohorte. */
    private final UUID professorId = UUID.randomUUID();

    /**
     * MVC con seguridad y profesor dueño de cualquier cohorte.
     */
    @BeforeEach
    void setUp() {
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void theCacheAnswersExactlyWhatTheDatabaseAnswers() throws Exception {
        String basics = createUnit("Fundamentos", 1);
        String a = createTopic(basics, "A", 1);
        String b = createTopic(basics, "B", 2);
        String c = createTopic(basics, "C", 3);
        String d = createTopic(basics, "D", 4);
        String e = createTopic(basics, "E", 5);
        mvc.perform(json(post(API + "/nodes/" + b + "/prerequisites"), "{\"prerequisite_node_id\":\"" + a + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(json(patch(API + "/nodes/" + c + "/rules"),
                        "{\"mode\":\"OR\",\"prerequisite_node_ids\":[\"" + a + "\",\"" + b + "\"]}"))
                .andExpect(status().isOk());
        mvc.perform(json(patch(API + "/nodes/" + d + "/rules"), "{\"rule\":{\"op\":\"AND\",\"operands\":["
                        + leaf(a) + ",{\"op\":\"OR\",\"operands\":[" + leaf(b) + "," + leaf(e) + "]}]}}"))
                .andExpect(status().isOk());
        mvc.perform(delete(API + "/nodes/" + e).with(professor())).andExpect(status().is2xxSuccessful());
        String data = createUnit("Datos", 2);
        String advanced = createUnit("Avanzado", 3);
        String draft = createUnit("Borrador", 4);
        mvc.perform(json(patch(API + "/sections/" + data + "/rules"),
                        "{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + basics + "\"]}"))
                .andExpect(status().isOk());
        mvc.perform(json(patch(API + "/sections/" + advanced + "/rules"),
                        "{\"rule\":{\"op\":\"OR\",\"operands\":[" + leaf(basics) + "," + leaf(data) + "]}}"))
                .andExpect(status().isOk());
        mvc.perform(delete(API + "/sections/" + draft).with(professor())).andExpect(status().is2xxSuccessful());
        hide(data);
        UUID roadmapId = UUID.fromString(JsonPath.read(mvc.perform(get(API + "/courses/" + courseId)
                .with(professor())).andReturn().getResponse().getContentAsString(), "$.data.roadmap_id"));
        List<UUID> nodes = ids(a, b, c, d, e);
        List<UUID> units = ids(basics, data, advanced, draft);
        clearInvocations(loader);

        readOnly().executeWithoutResult(status -> {
            nodes.forEach(this::assertNodeParity);
            units.forEach(this::assertSectionParity);
            assertNodeParity(UUID.randomUUID());
            assertSectionParity(UUID.randomUUID());
            List<UUID> everyNode = new ArrayList<>(nodes);
            assertThat(cached.activeNodes(everyNode)).isEqualTo(direct.activeNodes(everyNode));
            everyNode.add(UUID.randomUUID());
            assertThat(cached.activeNodes(everyNode)).isEqualTo(direct.activeNodes(everyNode));
            assertThePhotoKnowsTheRoadmap(nodes, units);
        });

        verify(loader, times(1)).load(roadmapId);
    }

    @Test
    void theCacheAnswersTheSameParentAsTheDatabase() throws Exception {
        String basics = createUnit("Fundamentos", 1);
        String zone = createZone(basics, "Zona A", 1);
        String removedZone = createZone(basics, "Zona B", 2);
        String hiddenZone = createZone(basics, "Zona C", 3);
        mvc.perform(delete(API + "/sections/" + removedZone).with(professor())).andExpect(status().isNoContent());
        hide(hiddenZone);
        List<UUID> units = ids(basics, zone, removedZone, hiddenZone);
        clearInvocations(loader);

        readOnly().executeWithoutResult(status -> {
            units.forEach(this::assertSectionParity);
            assertSectionParity(UUID.randomUUID());
            RoadmapRules rules = cache.rulesOwning(units.get(0)).orElseThrow();
            assertThat(rules.parentOf(units.get(1))).contains(units.get(0));
            assertThat(rules.parentOf(units.get(3))).contains(units.get(0));
            assertThat(rules.parentOf(units.get(0))).isEmpty();
            assertThat(rules.sectionParents()).doesNotContainKey(units.get(2));
            assertThat(cached.parentOf(units.get(1))).contains(units.get(0));
            assertThat(cached.parentOf(units.get(2))).isEmpty();
        });

        verify(loader, times(1)).load(any());
    }

    @Test
    void aZoneOfAHiddenUnitDoesNotWeighInTheCacheNorInTheDatabase() throws Exception {
        String shown = createUnit("Visible", 1);
        String shownZone = createZone(shown, "Zona visible", 1);
        String hiddenZone = createZone(shown, "Zona oculta", 2);
        String hidden = createUnit("Oculta", 2);
        String zoneOfHidden = createZone(hidden, "Zona de la oculta", 1);
        hide(hiddenZone);
        hide(hidden);
        List<UUID> units = ids(shown, shownZone, hiddenZone, hidden, zoneOfHidden);
        clearInvocations(loader);

        readOnly().executeWithoutResult(status -> {
            units.forEach(this::assertSectionParity);
            assertThat(direct.countsAsRequirement(units.get(1))).isTrue();
            assertThat(direct.countsAsRequirement(units.get(2))).isFalse();
            assertThat(direct.countsAsRequirement(units.get(4))).as("zona visible de una unidad oculta")
                    .isFalse();
            RoadmapRules rules = cache.rulesOwning(units.get(0)).orElseThrow();
            assertThat(rules.requirementSectionIds()).containsExactlyInAnyOrder(units.get(0), units.get(1));
        });

        verify(loader, times(1)).load(any());
    }

    // Sin esto, una foto que no conociera nada pasaría igual: todo caería a la base.
    private void assertThePhotoKnowsTheRoadmap(List<UUID> nodes, List<UUID> units) {
        RoadmapRules rules = cache.rulesOwning(nodes.get(0)).orElseThrow();
        assertThat(rules.nodes().keySet()).containsAll(nodes.subList(0, 4));
        assertThat(rules.knownNodeIds()).containsAll(nodes);
        assertThat(rules.node(nodes.get(3)).orElseThrow().tree()).isPresent();
        assertThat(rules.sections().keySet()).containsExactlyInAnyOrderElementsOf(units.subList(0, 3));
        assertThat(rules.requirementSectionIds()).containsExactlyInAnyOrder(units.get(0), units.get(2));
    }

    private void assertNodeParity(UUID nodeId) {
        assertThat(cached.tree(nodeId, RuleOwnerType.NODE)).as("árbol de %s", nodeId)
                .isEqualTo(direct.tree(nodeId, RuleOwnerType.NODE));
        assertThat(cached.nodeMode(nodeId)).as("modo de %s", nodeId).isEqualTo(direct.nodeMode(nodeId));
        assertThat(cached.nodeRequirements(nodeId)).as("lista plana de %s", nodeId)
                .containsExactlyInAnyOrderElementsOf(direct.nodeRequirements(nodeId));
        direct.tree(nodeId, RuleOwnerType.NODE).map(RuleGroup::leaves).ifPresent(leaves ->
                assertThat(cached.activeNodes(leaves)).as("hojas vigentes de %s", nodeId)
                        .isEqualTo(direct.activeNodes(leaves)));
    }

    private void assertSectionParity(UUID sectionId) {
        assertThat(cached.tree(sectionId, RuleOwnerType.SECTION)).as("árbol de %s", sectionId)
                .isEqualTo(direct.tree(sectionId, RuleOwnerType.SECTION));
        assertThat(cached.sectionMode(sectionId)).as("modo de %s", sectionId)
                .isEqualTo(direct.sectionMode(sectionId));
        assertThat(cached.sectionRequirements(sectionId)).as("lista plana de %s", sectionId)
                .containsExactlyInAnyOrderElementsOf(direct.sectionRequirements(sectionId));
        assertThat(cached.countsAsRequirement(sectionId)).as("peso de %s", sectionId)
                .isEqualTo(direct.countsAsRequirement(sectionId));
        assertThat(cached.parentOf(sectionId)).as("padre de %s", sectionId)
                .isEqualTo(direct.parentOf(sectionId));
    }

    private void hide(String sectionId) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                sections.findById(UUID.fromString(sectionId)).ifPresent(section -> {
                    section.setVisible(false);
                    sections.save(section);
                }));
    }

    private TransactionTemplate readOnly() {
        TransactionTemplate template = new TransactionTemplate(transactions);
        template.setReadOnly(true);
        return template;
    }

    private String createUnit(String name, int sortOrder) throws Exception {
        String body = mvc.perform(json(post(API + "/courses/" + courseId + "/sections"),
                        "{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String createZone(String parentId, String name, int sortOrder) throws Exception {
        String body = mvc.perform(json(post(API + "/courses/" + courseId + "/sections"),
                        "{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder
                                + ",\"parent_section_id\":\"" + parentId + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String createTopic(String unitId, String name, int sortOrder) throws Exception {
        String body = mvc.perform(json(post(API + "/sections/" + unitId + "/nodes"),
                        "{\"type\":\"CONTENT\",\"name\":\"Tema " + name + "\",\"sort_order\":" + sortOrder
                                + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String leaf(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private static List<UUID> ids(String... values) {
        return java.util.Arrays.stream(values).map(UUID::fromString).toList();
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professorId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
