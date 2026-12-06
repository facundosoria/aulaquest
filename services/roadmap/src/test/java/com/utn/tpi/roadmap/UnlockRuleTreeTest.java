package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.UnlockRuleGroupEntity;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.UnlockRuleOperandRepository;
import com.utn.tpi.roadmap.repositories.UnlockRuleGroupRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.SectionPrerequisiteReader;
import com.utn.tpi.roadmap.services.SectionPrerequisiteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-59 y HU-58, T-59.1: los PATCH de reglas de nodo y de sección aceptan un árbol AND/OR
 * anidado, lo guardan, lo devuelven y el gate lo respeta. Cubre el guardado y la lectura del
 * árbol, la compatibilidad con el pedido plano de siempre, el reemplazo, quitar las reglas y
 * los rechazos: forma inválida, ciclo y otro curso. El XP mínimo se guarda y se evalúa (T-58.1, T-20.2).
 */
@SpringBootTest
class UnlockRuleTreeTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RuleTreeStore store;

    @Autowired
    private UnlockRuleGroupRepository groups;

    @Autowired
    private UnlockRuleOperandRepository operands;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private PrerequisiteService nodeGate;

    @Autowired
    private SectionPrerequisiteService sectionGate;

    @Autowired
    private SectionPrerequisiteReader sectionPrerequisites;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private CompletedNodeRepository completedNodes;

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

    // ---------------------------------------------------------------- nodos: guardar y leer

    @Test
    @DisplayName("A y (B o C) se guarda y la respuesta devuelve el árbol")
    void savesANestedRuleAndAnswersTheTree() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.node_id").value(target))
                .andExpect(jsonPath("$.data.mode").value("AND"))
                .andExpect(jsonPath("$.data.rule.op").value("AND"))
                .andExpect(jsonPath("$.data.rule.operands[0].element_id").value(a))
                .andExpect(jsonPath("$.data.rule.operands[1].op").value("OR"))
                .andExpect(jsonPath("$.data.rule.operands[1].operands[0].element_id").value(b))
                .andExpect(jsonPath("$.data.rule.operands[1].operands[1].element_id").value(c))
                .andExpect(jsonPath("$.data.prerequisite_node_ids.length()").value(3));
    }

    @Test
    @DisplayName("el árbol queda guardado y se lee igual que se pidió")
    void theTreeIsStoredAndReadBackEqual() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk());

        RuleGroup expected = and(nodeLeaf(id(a)), or(nodeLeaf(id(b)), nodeLeaf(id(c))));
        assertEquals(Optional.of(expected), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("el orden de los operandos se conserva, también entre hojas y grupos")
    void keepsTheOrderBetweenLeavesAndGroups() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String d = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, orOf(orOf(leafJson(b), leafJson(c)), leafJson(a), leafJson(d))))
                .andExpect(status().isOk());

        RuleGroup expected = or(or(nodeLeaf(id(b)), nodeLeaf(id(c))), nodeLeaf(id(a)), nodeLeaf(id(d)));
        assertEquals(Optional.of(expected), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("las aristas planas de siempre quedan con todas las hojas del árbol")
    void theFlatEdgesHoldEveryLeaf() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk());

        assertEquals(Set.of(a, b, c), activePrerequisites(target));
    }

    @Test
    @DisplayName("el pedido plano de siempre sigue andando: la respuesta trae el árbol y la regla vive en las aristas")
    void theFlatRequestStillWorksAndLivesInTheFlatEdges() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();

        mvc.perform(nodeFlat(target, "OR", a, b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("OR"))
                .andExpect(jsonPath("$.data.rule.op").value("OR"))
                .andExpect(jsonPath("$.data.prerequisite_node_ids.length()").value(2));

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(a, b), activePrerequisites(target));
    }

    @Test
    @DisplayName("un nodo sin reglas no tiene árbol guardado")
    void aNodeWithoutRulesHasNoStoredTree() throws Exception {
        String target = newNode();

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("si manda el árbol y también el modo plano, manda el árbol")
    void theTreeWinsOverTheFlatFields() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();

        mvc.perform(patch(API + "/nodes/" + target + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"OR\",\"prerequisite_node_ids\":[\"" + a + "\"],\"rule\":"
                                + andOf(leafJson(a), leafJson(b)) + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("AND"))
                .andExpect(jsonPath("$.data.prerequisite_node_ids.length()").value(2));

        assertEquals(Set.of(a, b), activePrerequisites(target));
    }

    // ---------------------------------------------------------------- nodos: reemplazar y quitar

    @Test
    @DisplayName("guardar otro árbol reemplaza al anterior y da de baja el viejo")
    void aNewTreeReplacesThePreviousOne() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk());

        mvc.perform(nodeRule(target, orOf(leafJson(c), andOf(leafJson(a), leafJson(b))))).andExpect(status().isOk());

        assertEquals(Optional.of(or(nodeLeaf(id(c)), and(nodeLeaf(id(a)), nodeLeaf(id(b))))),
                store.find(id(target), RuleOwnerType.NODE));
        assertEquals(2, groups.findByOwnerIdAndOwnerType(id(target), RuleOwnerType.NODE).size());
        assertEquals(Set.of(a, b, c), activePrerequisites(target));
    }

    @Test
    @DisplayName("guardar el mismo árbol dos veces deja el mismo resultado")
    void savingTheSameTreeTwiceIsStable() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        String rule = andOf(leafJson(a), orOf(leafJson(b)));

        mvc.perform(nodeRule(target, rule)).andExpect(status().isOk());
        mvc.perform(nodeRule(target, rule)).andExpect(status().isOk());

        assertEquals(2, groups.findByOwnerIdAndOwnerType(id(target), RuleOwnerType.NODE).size());
        assertEquals(Optional.of(and(nodeLeaf(id(a)), or(nodeLeaf(id(b))))), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("una regla vacía quita las reglas del nodo")
    void anEmptyRuleClearsTheNodeRules() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());
        assertTrue(store.find(id(target), RuleOwnerType.NODE).isPresent());

        mvc.perform(nodeRule(target, "{\"op\":\"AND\",\"operands\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule").doesNotExist())
                .andExpect(jsonPath("$.data.prerequisite_node_ids").isEmpty());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(), activePrerequisites(target));
    }

    @Test
    @DisplayName("pasar de un árbol a una lista plana vacía también quita el árbol")
    void aFlatEmptyListClearsTheTree() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());
        assertTrue(store.find(id(target), RuleOwnerType.NODE).isPresent());

        mvc.perform(nodeFlat(target, "AND")).andExpect(status().isOk());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("una lista plana vacía sin modo borra el árbol y las aristas del nodo")
    void aFlatEmptyListWithoutModeClearsTheNodeRule() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());
        mvc.perform(nodeRule(target, orOf(leafJson(a), orOf(leafJson(b)))))
                .andExpect(status().isOk());
        assertTrue(store.find(id(target), RuleOwnerType.NODE).isPresent());

        mvc.perform(clearNodeRule(target)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.node_id").value(target))
                .andExpect(jsonPath("$.data.mode").value("OR"))
                .andExpect(jsonPath("$.data.prerequisite_node_ids").isEmpty())
                .andExpect(jsonPath("$.data.rule").doesNotExist());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(), activePrerequisites(target));
    }

    @Test
    @DisplayName("quitar una regla que no existía responde vacío y no cambia nada")
    void clearingARuleThatNeverExistedIsIdempotent() throws Exception {
        String target = newNode();

        mvc.perform(clearNodeRule(target)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prerequisite_node_ids").isEmpty())
                .andExpect(jsonPath("$.data.rule").doesNotExist());

        mvc.perform(clearNodeRule(target)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prerequisite_node_ids").isEmpty());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(), activePrerequisites(target));
    }

    @Test
    @DisplayName("una lista plana vacía sin modo borra la regla de la unidad")
    void aFlatEmptyListWithoutModeClearsTheSectionRule() throws Exception {
        String other = newSection();
        String third = newSection();
        String target = newSection();
        mvc.perform(sectionRule(target, andOf(leafJson(other), orOf(leafJson(third)))))
                .andExpect(status().isOk());
        assertTrue(store.find(id(target), RuleOwnerType.SECTION).isPresent());

        mvc.perform(clearSectionRule(target)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.section_id").value(target))
                .andExpect(jsonPath("$.data.prerequisite_section_ids").isEmpty())
                .andExpect(jsonPath("$.data.rule").doesNotExist());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.SECTION));
        assertEquals(List.of(), sectionPrerequisites.prerequisitesOf(id(target)));
    }

    @Test
    @DisplayName("un grupo vacío anidado sigue siendo 400 aunque el resto de la regla tenga hojas")
    void aNestedEmptyGroupIsStillRejected() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_EMPTY_GROUP"));

        assertEquals(Optional.of(and(nodeLeaf(id(a)), or(nodeLeaf(id(b))))),
                store.find(id(target), RuleOwnerType.NODE));
    }

    // ---------------------------------------------------------------- nodos: el gate respeta el árbol

    @Test
    @DisplayName("escenario 1 de HU-59: 3 requiere 1 y (2 o 4); completa 1 y 4 y se desbloquea")
    void unlocksWhenOneAndFourAreDone() throws Exception {
        String n1 = newNode();
        String n2 = newNode();
        String n4 = newNode();
        String n3 = newNode();
        mvc.perform(nodeRule(n3, andOf(leafJson(n1), orOf(leafJson(n2), leafJson(n4)))))
                .andExpect(status().isOk());
        UUID student = UUID.randomUUID();

        complete(student, n1);
        complete(student, n4);

        assertTrue(nodeGate.isSatisfied(id(n3), student));
    }

    @Test
    @DisplayName("escenario 2 de HU-59: completa solo 1 y el nodo sigue bloqueado")
    void staysLockedWithOnlyOne() throws Exception {
        String n1 = newNode();
        String n2 = newNode();
        String n4 = newNode();
        String n3 = newNode();
        mvc.perform(nodeRule(n3, andOf(leafJson(n1), orOf(leafJson(n2), leafJson(n4)))))
                .andExpect(status().isOk());
        UUID student = UUID.randomUUID();

        complete(student, n1);

        assertFalse(nodeGate.isSatisfied(id(n3), student));
    }

    @Test
    @DisplayName("reenviar el árbol con otra raíz cambia el operador y el gate lo sigue")
    void resendingTheTreeWithOtherRootFollowsTheGate() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());
        UUID student = UUID.randomUUID();
        complete(student, a);
        assertFalse(nodeGate.isSatisfied(id(target), student));

        mvc.perform(nodeRule(target, orOf(leafJson(a), orOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk());

        assertEquals(Optional.of(or(nodeLeaf(id(a)), or(nodeLeaf(id(b)), nodeLeaf(id(c))))),
                store.find(id(target), RuleOwnerType.NODE));
        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("cambiar el modo de un nodo con regla plana sigue funcionando sin árbol")
    void changingTheModeOfAFlatRuleNeedsNoTree() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeFlat(target, "AND", a, b)).andExpect(status().isOk());
        UUID student = UUID.randomUUID();
        complete(student, a);
        assertFalse(nodeGate.isSatisfied(id(target), student));

        mvc.perform(nodeFlat(target, "OR", a, b))
                .andExpect(status().isOk());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("reenviar el árbol con otra raíz conserva los grupos anidados")
    void resendingTheTreeWithOtherRootKeepsTheNestedGroups() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk());

        mvc.perform(nodeRule(target, orOf(leafJson(a), orOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk());

        assertEquals(Optional.of(or(nodeLeaf(id(a)), or(nodeLeaf(id(b)), nodeLeaf(id(c))))),
                store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("completar solo las alternativas del OR no alcanza si falta la hoja del AND")
    void theAlternativesAloneDoNotUnlock() throws Exception {
        String n1 = newNode();
        String n2 = newNode();
        String n4 = newNode();
        String n3 = newNode();
        mvc.perform(nodeRule(n3, andOf(leafJson(n1), orOf(leafJson(n2), leafJson(n4)))))
                .andExpect(status().isOk());
        UUID student = UUID.randomUUID();

        complete(student, n2);
        complete(student, n4);

        assertFalse(nodeGate.isSatisfied(id(n3), student));
    }

    @Test
    @DisplayName("un nodo con un árbol OR de un nivel se desbloquea con cualquiera de sus hojas")
    void aFlatOrTreeUnlocksWithAnyLeaf() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, orOf(leafJson(a), leafJson(b)))).andExpect(status().isOk());
        UUID student = UUID.randomUUID();

        complete(student, b);

        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("sin completar nada, un nodo con reglas está bloqueado y uno sin reglas no")
    void withoutProgressOnlyTheRuledNodeIsLocked() throws Exception {
        String a = newNode();
        String ruled = newNode();
        String free = newNode();
        mvc.perform(nodeRule(ruled, andOf(leafJson(a)))).andExpect(status().isOk());
        UUID student = UUID.randomUUID();

        assertFalse(nodeGate.isSatisfied(id(ruled), student));
        assertTrue(nodeGate.isSatisfied(id(free), student));
    }

    // ---------------------------------------------------------------- nodos: rechazos

    @Test
    @DisplayName("un grupo vacío anidado se rechaza con 400 y no cambia nada")
    void rejectsANestedEmptyGroup() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), "{\"op\":\"OR\",\"operands\":[]}")))
                .andExpect(status().isBadRequest());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(), activePrerequisites(target));
    }

    @Test
    @DisplayName("repetir un nodo en el mismo grupo se rechaza con 400")
    void rejectsADuplicatedOperand() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), leafJson(a)))).andExpect(status().isBadRequest());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("una regla más honda que el tope se rechaza con 400")
    void rejectsATreeThatIsTooDeep() throws Exception {
        String a = newNode();
        String target = newNode();
        String rule = leafJson(a);
        for (int level = 0; level < 6; level++) {
            rule = level % 2 == 0 ? andOf(rule) : orOf(rule);
        }

        mvc.perform(nodeRule(target, rule)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("un nodo que se exige a sí mismo dentro de un grupo es un ciclo (409)")
    void rejectsASelfReferenceInsideAGroup() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(target))))).andExpect(status().isConflict());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("el primer nodo de la unidad puede exigir uno posterior: el orden no importa")
    void firstNodeCanRequireALaterNode() throws Exception {
        String first = newNode(1);
        String later = newNode(2);
        assertNodeOrder(first, 1);
        assertNodeOrder(later, 2);

        mvc.perform(nodeFlat(first, "AND", later)).andExpect(status().isOk());

        assertEquals(Set.of(later), activePrerequisites(first));
    }

    @Test
    @DisplayName("un nodo puede exigir un nodo de otra unidad del mismo roadmap")
    void nodeCanRequireANodeFromAnotherUnit() throws Exception {
        String target = newNode(1);
        String otherUnit = newSection(2);
        String otherNode = createNode(otherUnit, true, 1);
        assertSectionOrder(section, 1);
        assertSectionOrder(otherUnit, 2);

        mvc.perform(nodeFlat(target, "AND", otherNode)).andExpect(status().isOk());

        assertEquals(Set.of(otherNode), activePrerequisites(target));
    }

    @Test
    @DisplayName("la libertad de orden no relaja el ciclo: b exige a y a exige b sigue siendo 409")
    void orderFreedomKeepsCycleDetection() throws Exception {
        String first = newNode(1);
        String second = newNode(2);
        assertNodeOrder(first, 1);
        assertNodeOrder(second, 2);
        mvc.perform(nodeFlat(first, "AND", second)).andExpect(status().isOk());

        mvc.perform(nodeFlat(second, "AND", first)).andExpect(status().isConflict());

        assertEquals(Set.of(second), activePrerequisites(first));
        assertEquals(Set.of(), activePrerequisites(second));
    }

    @Test
    @DisplayName("un ciclo que viene por una hoja anidada se rechaza con 409 y deja la regla anterior")
    void rejectsACycleThroughANestedLeaf() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        mvc.perform(nodeRule(a, andOf(leafJson(b)))).andExpect(status().isOk());
        mvc.perform(nodeRule(b, andOf(leafJson(c)))).andExpect(status().isOk());

        mvc.perform(nodeRule(c, andOf(orOf(leafJson(a))))).andExpect(status().isConflict());

        assertEquals(Optional.empty(), store.find(id(c), RuleOwnerType.NODE));
        assertEquals(Set.of(), activePrerequisites(c));
        assertEquals(Set.of(b), activePrerequisites(a));
    }

    @Test
    @DisplayName("un nodo de otro curso dentro de un grupo se rechaza con 400")
    void rejectsAForeignNodeInsideAGroup() throws Exception {
        String a = newNode();
        String foreign = newNodeInAnotherCourse();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(foreign)))))
                .andExpect(status().isBadRequest());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("un nodo inexistente dentro de un grupo se rechaza con 400")
    void rejectsAnUnknownNodeInsideAGroup() throws Exception {
        String target = newNode();

        mvc.perform(nodeRule(target, orOf(leafJson(UUID.randomUUID().toString()))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("el XP mínimo se guarda con la regla")
    void savesTheMinXp() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, "{\"op\":\"AND\",\"min_xp\":200,\"operands\":[" + leafJson(a) + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.min_xp").value(200));

        assertEquals(Optional.of(and(nodeLeaf(id(a))).withMinXp(200L)), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("el XP mínimo en un grupo hijo también se guarda")
    void savesTheMinXpInANestedGroup() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        String child = "{\"op\":\"OR\",\"min_xp\":50,\"operands\":[" + leafJson(b) + "]}";

        mvc.perform(nodeRule(target, andOf(leafJson(a), child)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.operands[1].min_xp").value(50));
    }

    @Test
    @DisplayName("una hoja con operador es un árbol mal formado (400)")
    void rejectsALeafWithAnOperator() throws Exception {
        String a = newNode();
        String target = newNode();
        String badLeaf = "{\"element_id\":\"" + a + "\",\"op\":\"OR\"}";

        mvc.perform(nodeRule(target, andOf(badLeaf))).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("la raíz no puede ser una hoja")
    void rejectsALeafAsRoot() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, leafJson(a))).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("sin árbol ni modo plano el pedido está incompleto (400)")
    void rejectsAnIncompleteRequest() throws Exception {
        String target = newNode();

        mvc.perform(patch(API + "/nodes/" + target + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("un alumno no puede guardar reglas")
    void aStudentCannotSaveATree() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(patch(API + "/nodes/" + target + "/rules").with(actingAs(Roles.STUDENT))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rule\":" + andOf(leafJson(a)) + "}"))
                .andExpect(status().isForbidden());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
    }

    // ---------------------------------------------------------------- prerrequisito suelto sobre un nodo con árbol

    @Test
    @DisplayName("agregar un prerrequisito suelto a un nodo con árbol lo suma a la raíz del árbol")
    void aLoosePrerequisiteIsAddedToTheTree() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String extra = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());

        mvc.perform(addPrerequisite(target, extra)).andExpect(status().isCreated());

        assertEquals(Optional.of(and(nodeLeaf(id(a)), or(nodeLeaf(id(b)), nodeLeaf(id(c))), nodeLeaf(id(extra)))),
                store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(a, b, c, extra), activePrerequisites(target));
    }

    @Test
    @DisplayName("el prerrequisito suelto se aplica en el gate: sin completarlo el nodo sigue bloqueado")
    void aLoosePrerequisiteIsEnforcedByTheGate() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String extra = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());
        mvc.perform(addPrerequisite(target, extra)).andExpect(status().isCreated());
        UUID student = UUID.randomUUID();
        complete(student, a);
        complete(student, b);

        assertFalse(nodeGate.isSatisfied(id(target), student));

        complete(student, extra);

        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("en un árbol con raíz OR, el prerrequisito suelto es una alternativa más")
    void aLoosePrerequisiteInAnOrRootIsAnAlternative() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String extra = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, orOf(leafJson(a), andOf(leafJson(b), leafJson(c)))))
                .andExpect(status().isOk());
        mvc.perform(addPrerequisite(target, extra)).andExpect(status().isCreated());
        UUID student = UUID.randomUUID();

        complete(student, extra);

        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("repetir un prerrequisito que ya está en el árbol se rechaza y el árbol no cambia")
    void aRepeatedLoosePrerequisiteIsRejected() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());

        mvc.perform(addPrerequisite(target, b)).andExpect(status().isConflict());

        assertEquals(Optional.of(and(nodeLeaf(id(a)), or(nodeLeaf(id(b))))), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("un prerrequisito suelto que cierra un ciclo con el árbol se rechaza con 409")
    void aLoosePrerequisiteThatClosesACycleIsRejected() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());

        mvc.perform(addPrerequisite(a, target)).andExpect(status().isConflict());

        assertEquals(Optional.of(and(nodeLeaf(id(a)), or(nodeLeaf(id(b))))), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("en un nodo sin árbol el prerrequisito suelto sigue siendo solo una arista plana")
    void aLoosePrerequisiteWithoutATreeStaysFlat() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(addPrerequisite(target, a)).andExpect(status().isCreated());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(a), activePrerequisites(target));
        UUID student = UUID.randomUUID();
        assertFalse(nodeGate.isSatisfied(id(target), student));
        complete(student, a);
        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    // ---------------------------------------------------------------- nodos dados de baja

    @Test
    @DisplayName("un nodo dado de baja que era hoja del árbol no deja bloqueado para siempre al que lo exigía")
    void aDeletedLeafDoesNotBlockForever() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());
        UUID student = UUID.randomUUID();
        complete(student, b);
        assertFalse(nodeGate.isSatisfied(id(target), student));

        mvc.perform(delete(API + "/nodes/" + a).with(actingAs())).andExpect(status().isNoContent());

        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("al caer una hoja las demás siguen exigiéndose")
    void theRemainingLeavesStillApply() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());
        mvc.perform(delete(API + "/nodes/" + a).with(actingAs())).andExpect(status().isNoContent());

        assertFalse(nodeGate.isSatisfied(id(target), UUID.randomUUID()));
    }

    @Test
    @DisplayName("si caen todas las hojas del árbol el nodo se desbloquea")
    void aTreeWithEveryLeafDeletedIsMet() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());
        mvc.perform(delete(API + "/nodes/" + a).with(actingAs())).andExpect(status().isNoContent());
        mvc.perform(delete(API + "/nodes/" + b).with(actingAs())).andExpect(status().isNoContent());

        assertTrue(nodeGate.isSatisfied(id(target), UUID.randomUUID()));
    }

    // ---------------------------------------------------------------- desbloqueos ya alcanzados (HU-13 CA4)

    @Test
    @DisplayName("al endurecer el árbol la regla rige para todos: quien la cumplía antes ya no cumple")
    void aTighterTreeAppliesToEveryone() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String d = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, orOf(leafJson(a), andOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());
        UUID reached = enroll();
        UUID notYet = enroll();
        complete(reached, a);
        complete(notYet, b);
        assertTrue(nodeGate.isSatisfied(id(target), reached));
        assertFalse(nodeGate.isSatisfied(id(target), notYet));

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(d))))).andExpect(status().isOk());

        assertFalse(nodeGate.isSatisfied(id(target), reached));
        assertFalse(nodeGate.isSatisfied(id(target), notYet));
    }

    @Test
    @DisplayName("quien pasaba por un nodo que se dio de baja después deja de cumplir la regla")
    void whoPassedThroughALeafDeletedLaterStopsMeetingTheTree() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(c), orOf(leafJson(a), leafJson(b))))).andExpect(status().isOk());
        UUID passedThroughB = enroll();
        UUID onlyC = enroll();
        complete(passedThroughB, b);
        complete(passedThroughB, c);
        complete(onlyC, c);
        mvc.perform(delete(API + "/nodes/" + b).with(actingAs())).andExpect(status().isNoContent());
        // La baja retira el aprobado del nodo, así que ya no cubre esa hoja.
        assertFalse(nodeGate.isSatisfied(id(target), passedThroughB));
        assertFalse(nodeGate.isSatisfied(id(target), onlyC));
    }

    @Test
    @DisplayName("una hoja nueva bloquea a quien cumplía la regla sin la hoja dada de baja")
    void aNewLeafBlocksWhoMeetsTheTreeWithoutTheDeletedLeaf() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String d = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());
        UUID onlyB = enroll();
        complete(onlyB, b);
        mvc.perform(delete(API + "/nodes/" + a).with(actingAs())).andExpect(status().isNoContent());
        assertTrue(nodeGate.isSatisfied(id(target), onlyB));

        mvc.perform(nodeRule(target, andOf(leafJson(d), orOf(leafJson(b), leafJson(c))))).andExpect(status().isOk());

        assertFalse(nodeGate.isSatisfied(id(target), onlyB));
    }

    // ---------------------------------------------------------------- cohorte y raíz único

    @Test
    @DisplayName("grupos y operandos guardados llevan la cohorte del curso (RF-NFR-01)")
    void storedRowsCarryTheCourseCohort() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();

        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());

        List<UnlockRuleGroupEntity> rows = groups.findByOwnerIdAndOwnerType(id(target), RuleOwnerType.NODE);
        assertEquals(2, rows.size());
        rows.forEach(row -> assertEquals(course, row.getCourseCohortId()));
        operands.findByGroupIdIn(rows.stream().map(UnlockRuleGroupEntity::getId).toList())
                .forEach(row -> assertEquals(course, row.getCourseCohortId()));
    }

    @Test
    @DisplayName("la base no deja que un dueño tenga dos grupos raíz vigentes")
    void theDatabaseRejectsASecondLiveRoot() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());

        UnlockRuleGroupEntity secondRoot = new UnlockRuleGroupEntity();
        secondRoot.setCourseCohortId(course);
        secondRoot.setOwnerId(id(target));
        secondRoot.setOwnerType(RuleOwnerType.NODE);
        secondRoot.setOp(PrerequisiteMode.AND);
        secondRoot.setSortOrder(0);

        assertThrows(DataIntegrityViolationException.class, () -> groups.saveAndFlush(secondRoot));
    }

    @Test
    @DisplayName("un grupo raíz dado de baja no impide guardar otro: el índice es parcial")
    void aRetiredRootDoesNotBlockANewOne() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        mvc.perform(nodeRule(target, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());

        mvc.perform(nodeRule(target, andOf(leafJson(c), orOf(leafJson(b))))).andExpect(status().isOk());

        assertEquals(Optional.of(and(nodeLeaf(id(c)), or(nodeLeaf(id(b))))), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("dos dueños distintos pueden tener cada uno su grupo raíz")
    void differentOwnersEachHaveTheirOwnRoot() throws Exception {
        String a = newNode();
        String b = newNode();
        String first = newNode();
        String second = newNode();

        mvc.perform(nodeRule(first, andOf(leafJson(a), orOf(leafJson(b))))).andExpect(status().isOk());
        mvc.perform(nodeRule(second, orOf(leafJson(a), andOf(leafJson(b))))).andExpect(status().isOk());

        assertEquals(Optional.of(and(nodeLeaf(id(a)), or(nodeLeaf(id(b))))), store.find(id(first), RuleOwnerType.NODE));
        assertEquals(Optional.of(or(nodeLeaf(id(a)), and(nodeLeaf(id(b))))), store.find(id(second), RuleOwnerType.NODE));
    }

    // ---------------------------------------------------------------- secciones

    @Test
    @DisplayName("la regla de una sección A y (B o C) se guarda y se devuelve como árbol")
    void savesANestedSectionRule() throws Exception {
        String s1 = newSection();
        String s2 = newSection();
        String s3 = newSection();
        String s4 = newSection();

        mvc.perform(sectionRule(s4, andOf(leafJson(s1), orOf(leafJson(s2), leafJson(s3)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("AND"))
                .andExpect(jsonPath("$.data.rule.operands[1].op").value("OR"))
                .andExpect(jsonPath("$.data.prerequisite_section_ids.length()").value(3));

        assertEquals(Optional.of(and(sectionLeaf(id(s1)), or(sectionLeaf(id(s2)), sectionLeaf(id(s3))))),
                store.find(id(s4), RuleOwnerType.SECTION));
    }

    @Test
    @DisplayName("el pedido plano de una sección sigue andando")
    void theFlatSectionRequestStillWorks() throws Exception {
        String s1 = newSection();
        String s2 = newSection();

        mvc.perform(patch(API + "/sections/" + s2 + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + s1 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prerequisite_section_ids[0]").value(s1));

        assertEquals(Optional.empty(), store.find(id(s2), RuleOwnerType.SECTION));
    }

    @Test
    @DisplayName("una sección no puede exigirse a sí misma dentro de un grupo")
    void rejectsASectionRequiringItself() throws Exception {
        String s1 = newSection();

        mvc.perform(sectionRule(s1, andOf(orOf(leafJson(s1))))).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("un ciclo entre secciones se rechaza con 409 y no cambia nada")
    void rejectsASectionCycle() throws Exception {
        String s1 = newSection();
        String s2 = newSection();
        mvc.perform(sectionRule(s2, andOf(leafJson(s1)))).andExpect(status().isOk());

        mvc.perform(sectionRule(s1, andOf(orOf(leafJson(s2))))).andExpect(status().isConflict());

        assertEquals(Optional.empty(), store.find(id(s1), RuleOwnerType.SECTION));
    }

    @Test
    @DisplayName("quitar la regla de una sección borra su árbol")
    void clearsASectionRule() throws Exception {
        String s1 = newSection();
        String s2 = newSection();
        String s3 = newSection();
        mvc.perform(sectionRule(s3, andOf(leafJson(s1), orOf(leafJson(s2))))).andExpect(status().isOk());
        assertTrue(store.find(id(s3), RuleOwnerType.SECTION).isPresent());

        mvc.perform(sectionRule(s3, "{\"op\":\"AND\",\"operands\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule").doesNotExist());

        assertEquals(Optional.empty(), store.find(id(s3), RuleOwnerType.SECTION));
    }

    @Test
    @DisplayName("el gate de secciones respeta A y (B o C)")
    void theSectionGateHonoursTheTree() throws Exception {
        String s1 = newSection();
        String s2 = newSection();
        String s3 = newSection();
        String s4 = newSection();
        String n1 = mandatoryNodeIn(s1);
        String n2 = mandatoryNodeIn(s2);
        String n3 = mandatoryNodeIn(s3);
        mvc.perform(sectionRule(s4, andOf(leafJson(s1), orOf(leafJson(s2), leafJson(s3)))))
                .andExpect(status().isOk());
        UUID onlyFirst = UUID.randomUUID();
        UUID firstAndThird = UUID.randomUUID();
        UUID onlyAlternatives = UUID.randomUUID();

        complete(onlyFirst, n1);
        complete(firstAndThird, n1);
        complete(firstAndThird, n3);
        complete(onlyAlternatives, n2);
        complete(onlyAlternatives, n3);

        assertFalse(sectionGate.isSatisfied(id(s4), onlyFirst));
        assertTrue(sectionGate.isSatisfied(id(s4), firstAndThird));
        assertFalse(sectionGate.isSatisfied(id(s4), onlyAlternatives));
    }

    @Test
    @DisplayName("un requisito a una unidad oculta se ignora: el alumno no la recibe y no podría completarla")
    void aHiddenPrerequisiteUnitIsIgnored() throws Exception {
        String hidden = newSection();
        mandatoryNodeIn(hidden);
        String withTree = newSection();
        String withFlatRule = newSection();
        mvc.perform(sectionRule(withTree, andOf(leafJson(hidden)))).andExpect(status().isOk());
        mvc.perform(patch(API + "/sections/" + withFlatRule + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + hidden + "\"]}"))
                .andExpect(status().isOk());
        UUID student = UUID.randomUUID();
        assertFalse(sectionGate.isSatisfied(id(withTree), student));

        SectionEntity unit = sections.findById(id(hidden)).orElseThrow();
        unit.setVisible(false);
        sections.save(unit);

        assertTrue(sectionGate.isSatisfied(id(withTree), student));
        assertTrue(sectionGate.isSatisfied(id(withFlatRule), student));
    }

    // ---------------------------------------------------------------- reglas nuevas

    @Test
    @DisplayName("un nodo puede exigir una unidad entera, esté antes o después en el orden")
    void aNodeCanRequireAWholeUnit() throws Exception {
        String first = newSection();
        String second = newSection();
        String target = mandatoryNodeIn(first);
        mandatoryNodeIn(second);

        mvc.perform(nodeRule(target, andOf(typedLeafJson(second, "SECTION"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.operands[0].element_type").value("SECTION"))
                .andExpect(jsonPath("$.data.prerequisite_node_ids.length()").value(0));

        assertEquals(Optional.of(new RuleGroup(PrerequisiteMode.AND, null,
                        List.of(sectionLeaf(id(second))))),
                store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Set.of(), activePrerequisites(target));
    }

    @Test
    @DisplayName("una unidad puede exigir un nodo obligatorio de otra unidad")
    void aUnitCanRequireAMandatoryNodeOfAnotherUnit() throws Exception {
        String owner = newSection();
        String other = newSection();
        String prerequisite = mandatoryNodeIn(other);

        mvc.perform(sectionRule(owner, andOf(typedLeafJson(prerequisite, "NODE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.operands[0].element_type").value("NODE"))
                .andExpect(jsonPath("$.data.prerequisite_section_ids.length()").value(0));

        assertEquals(Optional.of(new RuleGroup(PrerequisiteMode.AND, null,
                        List.of(nodeLeaf(id(prerequisite))))),
                store.find(id(owner), RuleOwnerType.SECTION));
    }

    @Test
    @DisplayName("un nodo opcional no puede ser prerrequisito de otro elemento")
    void anOptionalNodeCannotBeAPrerequisite() throws Exception {
        String sectionId = newSection();
        String optional = createNode(sectionId, false);
        String target = mandatoryNodeIn(sectionId);

        mvc.perform(nodeRule(target, andOf(leafJson(optional))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_OPTIONAL_PREREQUISITE"));
        assertEquals(Set.of(), activePrerequisites(target));

        String unit = newSection();
        mvc.perform(sectionRule(unit, andOf(typedLeafJson(optional, "NODE"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_OPTIONAL_PREREQUISITE"));
    }

    @Test
    @DisplayName("un nodo opcional sí puede tener reglas propias")
    void anOptionalNodeCanHaveItsOwnRule() throws Exception {
        String sectionId = newSection();
        String optional = createNode(sectionId, false);
        String prerequisite = mandatoryNodeIn(sectionId);

        mvc.perform(nodeRule(optional, andOf(leafJson(prerequisite))))
                .andExpect(status().isOk());

        assertEquals(Set.of(prerequisite), activePrerequisites(optional));
    }

    @Test
    @DisplayName("un nodo no puede exigir su propia unidad ni una unidad a uno de sus nodos")
    void theOwnerCannotRequireItsOwnContainer() throws Exception {
        String sectionId = newSection();
        String node = mandatoryNodeIn(sectionId);

        mvc.perform(nodeRule(node, andOf(typedLeafJson(sectionId, "SECTION"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_SELF_REFERENCE"));

        mvc.perform(sectionRule(sectionId, andOf(typedLeafJson(node, "NODE"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_SELF_REFERENCE"));
    }

    @Test
    @DisplayName("un ciclo que cruza nodo y unidad se rechaza en el grafo mezclado")
    void aCycleAcrossNodeAndUnitIsRejected() throws Exception {
        String ownerUnit = newSection();
        String otherUnit = newSection();
        String node = mandatoryNodeIn(ownerUnit);
        mandatoryNodeIn(otherUnit);

        mvc.perform(nodeRule(node, andOf(typedLeafJson(otherUnit, "SECTION"))))
                .andExpect(status().isOk());

        mvc.perform(sectionRule(otherUnit, andOf(typedLeafJson(node, "NODE"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_SECTION_PREREQUISITE_CYCLE"));
    }

    @Test
    @DisplayName("un nodo de una subsección no puede exigir su unidad padre")
    void aNodeCannotRequireItsAncestorUnit() throws Exception {
        String parent = newSection();
        String child = newSubsection(parent);
        String node = mandatoryNodeIn(child);

        mvc.perform(nodeRule(node, andOf(typedLeafJson(parent, "SECTION"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_SELF_REFERENCE"));
    }

    @Test
    @DisplayName("una unidad no puede exigir un nodo de su propia subsección")
    void aUnitCannotRequireANodeInsideItsOwnSubsection() throws Exception {
        String parent = newSection();
        String child = newSubsection(parent);
        String node = mandatoryNodeIn(child);

        mvc.perform(sectionRule(parent, andOf(typedLeafJson(node, "NODE"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_SELF_REFERENCE"));
    }

    @Test
    @DisplayName("un ciclo por contención entre unidad y nodo obligatorio se rechaza")
    void aCycleThroughContainmentIsRejected() throws Exception {
        String first = newSection();
        String second = newSection();
        String mandatory = mandatoryNodeIn(first);

        mvc.perform(nodeRule(mandatory, andOf(typedLeafJson(second, "SECTION"))))
                .andExpect(status().isOk());

        mvc.perform(sectionRule(second, andOf(leafJson(first))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_SECTION_PREREQUISITE_CYCLE"));
    }

    @Test
    @DisplayName("una recuperación obligatoria no tiene regla propia y no traba a la unidad que la contiene")
    void aMandatoryRecoveryHasNoRuleAndDoesNotBlockItsUnit() throws Exception {
        String first = newSection();
        String second = newSection();
        String recovery = createNode(first, true, 1, "RECOVERY");

        mvc.perform(nodeRule(recovery, andOf(typedLeafJson(second, "SECTION"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RECOVERY_HAS_PREREQUISITES"));

        mvc.perform(sectionRule(second, andOf(leafJson(first))))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- ayudas

    @Test
    @DisplayName("el alta con regla es atómica, incluso si la regla falla")
    void initialRuleIsAtomic() throws Exception {
        String unit = newSection();
        String source = mandatoryNodeIn(unit);
        String targetName = "atomic-" + UUID.randomUUID();
        String fields = "\"type\":\"CONTENT\",\"name\":\"" + targetName
                + "\",\"sort_order\":1,\"mandatory\":true,\"rule\":";
        int before = nodes.findBySectionOrderBySortOrderAsc(sections.findById(id(unit)).orElseThrow()).size();
        mvc.perform(post(API + "/sections/" + unit + "/nodes").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{" + fields + andOf(leafJson(UUID.randomUUID().toString())) + "}"))
                .andExpect(status().isBadRequest());
        assertEquals(before, nodes.findBySectionOrderBySortOrderAsc(sections.findById(id(unit)).orElseThrow()).size());
        assertNodeOrder(source, 1);
        mvc.perform(post(API + "/sections/" + unit + "/nodes").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{" + fields + andOf(leafJson(source)) + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.section_id").value(unit))
                .andExpect(jsonPath("$.data.prerequisite_node_ids[0]").value(source));
    }

    @Test
    @DisplayName("reglas mixtas de nodo y zona conservan AND y OR")
    void mixedRulesForNodeAndSubsection() throws Exception {
        String sourceUnit = newSection();
        String source = mandatoryNodeIn(sourceUnit);
        String anotherUnit = newSection();
        String ownerUnit = newSection();
        String ownerNode = mandatoryNodeIn(ownerUnit);
        String zoneParent = newSection();
        String zone = newSubsection(zoneParent);
        String nodeLeaf = typedLeafJson(source, "NODE");
        String sectionLeaf = typedLeafJson(anotherUnit, "SECTION");
        for (String op : List.of("AND", "OR")) {
            String rule = "{\"op\":\"" + op + "\",\"operands\":[" + nodeLeaf + "," + sectionLeaf + "]}";
            mvc.perform(nodeRule(ownerNode, rule)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.rule.op").value(op))
                    .andExpect(jsonPath("$.data.rule.operands[1].element_type").value("SECTION"));
            mvc.perform(sectionRule(zone, rule)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.rule.op").value(op))
                    .andExpect(jsonPath("$.data.rule.operands[0].element_type").value("NODE"));
        }
    }

    @Test
    @DisplayName("profundidad 5 aceptada, 6 rechazada y XP entero estricto")
    void depthAndMinXpContract() throws Exception {
        String source = newNode();
        String target = newNode();
        String rule = leafJson(source);
        for (int i = 0; i < 5; i++) {
            rule = andOf(rule);
        }
        mvc.perform(nodeRule(target, rule)).andExpect(status().isOk());
        mvc.perform(nodeRule(target, andOf(rule))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_TOO_DEEP"));
        mvc.perform(nodeRule(target, "{\"op\":\"AND\",\"min_xp\":-1,\"operands\":[" + leafJson(source) + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_RULE_MIN_XP_NEGATIVE"));
        for (String invalid : List.of("1.5", "\"1\"", "99999999999999999999999999999999")) {
            mvc.perform(nodeRule(target, "{\"op\":\"AND\",\"min_xp\":" + invalid
                            + ",\"operands\":[" + leafJson(source) + "]}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RULE_MIN_XP_INVALID"));
        }
    }

    private static String leafJson(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private static String typedLeafJson(String elementId, String elementType) {
        return "{\"element_id\":\"" + elementId + "\",\"element_type\":\"" + elementType + "\"}";
    }

    // El árbol guardado siempre informa el tipo de cada hoja: las de un nodo son
    // nodos y las de una unidad son unidades (V59, JpaRuleTreeStore).
    private static RuleLeaf nodeLeaf(UUID elementId) {
        return new RuleLeaf(elementId, RuleElementType.NODE);
    }

    private static RuleLeaf sectionLeaf(UUID elementId) {
        return new RuleLeaf(elementId, RuleElementType.SECTION);
    }

    private static String andOf(String... operands) {
        return "{\"op\":\"AND\",\"operands\":[" + String.join(",", operands) + "]}";
    }

    private static String orOf(String... operands) {
        return "{\"op\":\"OR\",\"operands\":[" + String.join(",", operands) + "]}";
    }

    private static UUID id(String value) {
        return UUID.fromString(value);
    }

    private MockHttpServletRequestBuilder nodeRule(String nodeId, String ruleJson) {
        return patch(API + "/nodes/" + nodeId + "/rules").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rule\":" + ruleJson + "}");
    }

    private MockHttpServletRequestBuilder nodeFlat(String nodeId, String mode, String... prerequisiteIds) {
        String ids = prerequisiteIds.length == 0 ? "" : "\"" + String.join("\",\"", prerequisiteIds) + "\"";
        return patch(API + "/nodes/" + nodeId + "/rules").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"" + mode + "\",\"prerequisite_node_ids\":[" + ids + "]}");
    }

    private MockHttpServletRequestBuilder sectionRule(String sectionId, String ruleJson) {
        return patch(API + "/sections/" + sectionId + "/rules").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rule\":" + ruleJson + "}");
    }

    private MockHttpServletRequestBuilder clearNodeRule(String nodeId) {
        return patch(API + "/nodes/" + nodeId + "/rules").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prerequisite_node_ids\":[]}");
    }

    private MockHttpServletRequestBuilder clearSectionRule(String sectionId) {
        return patch(API + "/sections/" + sectionId + "/rules").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prerequisite_section_ids\":[]}");
    }

    private Set<String> activePrerequisites(String nodeId) {
        List<NodePrerequisiteEntity> edges = prerequisites.findByNodeId(id(nodeId));
        return edges.stream()
                .map(NodePrerequisiteEntity::getPrerequisiteNodeId)
                .map(UUID::toString)
                .collect(Collectors.toSet());
    }

    private MockHttpServletRequestBuilder addPrerequisite(String nodeId, String prerequisiteId) {
        return post(API + "/nodes/" + nodeId + "/prerequisites").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prerequisite_node_id\":\"" + prerequisiteId + "\"}");
    }

    private UUID enroll() {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
        return studentId;
    }

    private void complete(UUID studentId, String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(id(nodeId)).build());
    }

    private String newNode() throws Exception {
        return newNode(1);
    }

    private String newNode(int sortOrder) throws Exception {
        if (section == null) {
            section = newSection(1);
        }
        return createNode(section, true, sortOrder);
    }

    private String newNodeInAnotherCourse() throws Exception {
        String foreignSection = create(API + "/courses/" + UUID.randomUUID() + "/sections",
                "{\"name\":\"Other\",\"sort_order\":1}");
        return createNode(foreignSection, false);
    }

    private String newSection() throws Exception {
        return newSection(1);
    }

    private String newSection(int sortOrder) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":" + sortOrder + "}");
    }

    private String newSubsection(String parentId) {
        SectionEntity parent = sections.findById(id(parentId)).orElseThrow();
        SectionEntity child = new SectionEntity();
        child.setRoadmap(parent.getRoadmap());
        child.setParentSection(parent);
        child.setName("Sub-" + UUID.randomUUID());
        child.setSortOrder(1);
        return sections.save(child).getId().toString();
    }

    private String mandatoryNodeIn(String sectionId) throws Exception {
        return createNode(sectionId, true);
    }

    private String createNode(String sectionId, boolean mandatory) throws Exception {
        return createNode(sectionId, mandatory, 1);
    }

    private String createNode(String sectionId, boolean mandatory, int sortOrder) throws Exception {
        return createNode(sectionId, mandatory, sortOrder, "STANDARD");
    }

    private String createNode(String sectionId, boolean mandatory, int sortOrder, String livesPolicy)
            throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":" + sortOrder + ",\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"" + livesPolicy + "\",\"mandatory\":" + mandatory + "}");
    }

    private void assertNodeOrder(String nodeId, int expected) {
        assertEquals(expected, nodes.findById(id(nodeId)).orElseThrow().getSortOrder());
    }

    private void assertSectionOrder(String sectionId, int expected) {
        assertEquals(expected, sections.findById(id(sectionId)).orElseThrow().getSortOrder());
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAs() {
        return actingAs(Roles.COURSE_PROFESSOR);
    }

    /** Headers injected by the Gateway. */
    private RequestPostProcessor actingAs(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
