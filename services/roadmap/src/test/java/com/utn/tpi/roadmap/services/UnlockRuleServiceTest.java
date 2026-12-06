package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.parameters.DynamicParameterCache;
import com.utn.tpi.roadmap.parameters.ParameterCatalog;
import com.utn.tpi.roadmap.parameters.ParameterDiagnostics;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.dtos.RuleDtoMapper;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleProperties;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.rules.RuleTreeValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** HU-59, T-59.1: armar, validar y guardar el árbol de una regla desde un pedido. */
@ExtendWith(MockitoExtension.class)
class UnlockRuleServiceTest {

    @Mock
    private RuleTreeStore store;

    @Mock
    private PrerequisiteReader nodeReader;

    @Mock
    private SectionPrerequisiteReader sectionReader;

    @Mock
    private NodeRepository nodes;

    @Mock
    private SectionRepository sections;

    private UnlockRuleService service;

    private final UUID owner = UUID.randomUUID();

    private final UUID cohort = UUID.randomUUID();

    private final UUID a = UUID.randomUUID();

    private final UUID b = UUID.randomUUID();

    private final UUID c = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        var parameters = new DynamicParameterCache(new ParameterCatalog(), org.mockito.Mockito.mock(ParameterDiagnostics.class));
        service = new UnlockRuleService(store, new RuleTreeValidator(new RuleProperties(5), parameters), nodeReader, sectionReader,
                nodes, sections);
    }

    private static void assertRejected(String code, Runnable action) {
        ApiException error = assertThrows(ApiException.class, action::run);
        assertEquals(400, error.getStatusCode().value());
        assertEquals(code, error.getDetailMessageCode());
    }

    // ------------------------------------------------------------ fromRequest

    @Test
    @DisplayName("el pedido plano se convierte en un árbol de un grupo")
    void flatRequestBecomesOneGroup() {
        RuleGroup tree = service.fromRequest(PrerequisiteMode.OR, List.of(a, b), null);

        assertEquals(or(leaf(a), leaf(b)), tree);
    }

    @Test
    @DisplayName("el pedido plano con lista vacía es una regla vacía que conserva el modo")
    void flatEmptyRequestKeepsTheMode() {
        RuleGroup tree = service.fromRequest(PrerequisiteMode.OR, List.of(), null);

        assertTrue(tree.isEmpty());
        assertEquals(PrerequisiteMode.OR, tree.op());
    }

    @Test
    @DisplayName("si viene el árbol manda el árbol, aunque haya modo y lista")
    void treeWinsOverFlatFields() {
        RuleDto dto = new RuleDto(PrerequisiteMode.AND, null,
                List.of(new RuleDto(null, null, null, b)), null);

        RuleGroup tree = service.fromRequest(PrerequisiteMode.OR, List.of(a), dto);

        assertEquals(and(leaf(b)), tree);
    }

    @Test
    @DisplayName("una lista plana vacía no necesita modo: significa quitar las reglas")
    void emptyFlatListDoesNotNeedMode() {
        RuleGroup tree = service.fromRequest(null, List.of(), null);

        assertTrue(tree.isEmpty());
    }

    @Test
    @DisplayName("sin árbol y sin modo el pedido está incompleto")
    void missingModeIsIncomplete() {
        assertRejected("error.rule.request-incomplete", () -> service.fromRequest(null, List.of(a), null));
    }

    @Test
    @DisplayName("sin árbol y sin lista el pedido está incompleto")
    void missingListIsIncomplete() {
        assertRejected("error.rule.request-incomplete",
                () -> service.fromRequest(PrerequisiteMode.AND, null, null));
    }

    @Test
    @DisplayName("sin nada el pedido está incompleto")
    void emptyRequestIsIncomplete() {
        assertRejected("error.rule.request-incomplete", () -> service.fromRequest(null, null, null));
    }

    // ------------------------------------------------------------ requireSavable

    @Test
    @DisplayName("una regla vacía se puede guardar: significa quitar las reglas")
    void emptyRuleIsSavable() {
        service.requireSavable(and());
    }

    @Test
    @DisplayName("una regla válida se puede guardar")
    void validRuleIsSavable() {
        service.requireSavable(and(leaf(a), or(leaf(b), leaf(c))));
    }

    @Test
    @DisplayName("un grupo hijo vacío se rechaza")
    void nestedEmptyGroupIsRejected() {
        assertRejected("error.rule.empty-group", () -> service.requireSavable(and(leaf(a), or())));
    }

    @Test
    @DisplayName("el XP mínimo en la raíz se puede guardar")
    void rootMinXpIsSavable() {
        service.requireSavable(and(leaf(a)).withMinXp(100L));
    }

    @Test
    @DisplayName("el XP mínimo en un grupo hijo se puede guardar")
    void nestedMinXpIsSavable() {
        service.requireSavable(and(leaf(a), or(leaf(b)).withMinXp(10L)));
    }

    @Test
    @DisplayName("un XP mínimo de 0 se puede guardar")
    void zeroMinXpIsSavable() {
        service.requireSavable(and(leaf(a)).withMinXp(0L));
    }

    @Test
    @DisplayName("una regla que solo pide XP, sin operandos, se puede guardar")
    void xpOnlyRuleIsSavable() {
        service.requireSavable(and().withMinXp(500L));
    }

    @Test
    @DisplayName("un XP mínimo negativo se rechaza, también en un grupo hijo")
    void negativeMinXpIsRejected() {
        assertRejected("error.rule.min-xp-negative", () -> service.requireSavable(and(leaf(a)).withMinXp(-1L)));
        assertRejected("error.rule.min-xp-negative",
                () -> service.requireSavable(and(leaf(a), or(leaf(b)).withMinXp(-5L))));
    }

    @Test
    @DisplayName("el DTO de la regla lleva el XP mínimo del grupo raíz y de los hijos")
    void dtoCarriesTheMinXp() {
        RuleDto dto = service.toDto(and(leaf(a), or(leaf(b)).withMinXp(10L)).withMinXp(500L));

        assertEquals(500L, dto.minXp());
        assertEquals(10L, dto.operands().get(1).minXp());
    }

    // ------------------------------------------------------------ lectura de la regla vigente

    @Test
    @DisplayName("la regla vigente de un nodo es el árbol guardado")
    void nodeRuleIsTheStoredTree() {
        RuleGroup stored = and(leaf(a), or(leaf(b), leaf(c)));
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.of(stored));

        assertEquals(stored, service.nodeRule(owner, PrerequisiteMode.OR));
        verifyNoInteractions(nodeReader);
    }

    @Test
    @DisplayName("sin árbol guardado la regla de un nodo sale de la lista plana de hoy")
    void nodeRuleFallsBackToTheFlatList() {
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.empty());
        when(nodeReader.prerequisitesOf(owner)).thenReturn(List.of(a, b));

        assertEquals(or(leaf(a), leaf(b)), service.nodeRule(owner, PrerequisiteMode.OR));
    }

    @Test
    @DisplayName("un nodo sin árbol y sin aristas tiene una regla vacía")
    void nodeWithoutAnythingHasAnEmptyRule() {
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.empty());
        when(nodeReader.prerequisitesOf(owner)).thenReturn(List.of());

        assertTrue(service.nodeRule(owner, PrerequisiteMode.AND).isEmpty());
    }

    @Test
    @DisplayName("la regla vigente de una sección es el árbol guardado")
    void sectionRuleIsTheStoredTree() {
        RuleGroup stored = or(leaf(a));
        when(store.find(owner, RuleOwnerType.SECTION)).thenReturn(Optional.of(stored));

        assertEquals(stored, service.sectionRule(owner, PrerequisiteMode.AND));
        verifyNoInteractions(sectionReader);
    }

    @Test
    @DisplayName("sin árbol guardado la regla de una sección sale de la lista plana de hoy")
    void sectionRuleFallsBackToTheFlatList() {
        when(store.find(owner, RuleOwnerType.SECTION)).thenReturn(Optional.empty());
        when(sectionReader.prerequisitesOf(owner)).thenReturn(List.of(c));

        assertEquals(and(leaf(c)), service.sectionRule(owner, PrerequisiteMode.AND));
    }

    @Test
    @DisplayName("el lector plano de un nodo no se usa para una sección ni al revés")
    void readersAreNotMixedUp() {
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.empty());
        when(nodeReader.prerequisitesOf(owner)).thenReturn(List.of());

        service.nodeRule(owner, PrerequisiteMode.AND);

        verifyNoInteractions(sectionReader);
    }

    // ------------------------------------------------------------ guardar

    @Test
    @DisplayName("una regla anidada se guarda como árbol, con la cohorte del curso")
    void saveReplacesTheTreeWhenNested() {
        RuleGroup tree = and(leaf(a), or(leaf(b), leaf(c)));

        service.save(owner, RuleOwnerType.NODE, cohort, tree);

        verify(store).replace(owner, RuleOwnerType.NODE, cohort, tree);
        verify(store, never()).clear(owner, RuleOwnerType.NODE);
    }

    @Test
    @DisplayName("una regla plana no se guarda como árbol: vive en las aristas planas y borra el árbol viejo")
    void saveClearsWhenFlat() {
        service.save(owner, RuleOwnerType.NODE, cohort, and(leaf(a), leaf(b)));

        verify(store).clear(owner, RuleOwnerType.NODE);
        verify(store, never()).replace(owner, RuleOwnerType.NODE, cohort, and(leaf(a), leaf(b)));
    }

    @Test
    @DisplayName("guardar una regla vacía quita el árbol del dueño")
    void saveClearsWhenEmpty() {
        service.save(owner, RuleOwnerType.SECTION, cohort, and());

        verify(store).clear(owner, RuleOwnerType.SECTION);
        verify(store, never()).replace(owner, RuleOwnerType.SECTION, cohort, and());
    }

    // ------------------------------------------------------------ editar el árbol guardado

    @Test
    @DisplayName("agregar un prerrequisito suelto suma la hoja a la raíz del árbol")
    void appendAddsALeafToTheRoot() {
        RuleGroup stored = and(leaf(a), or(leaf(b), leaf(c)));
        UUID extra = UUID.randomUUID();
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.of(stored));

        service.appendToRoot(owner, RuleOwnerType.NODE, cohort, extra);

        verify(store).replace(owner, RuleOwnerType.NODE, cohort, and(leaf(a), or(leaf(b), leaf(c)), leaf(extra)));
    }

    @Test
    @DisplayName("la hoja nueva respeta el operador de la raíz: en un OR es una alternativa más")
    void appendKeepsTheRootOperator() {
        UUID extra = UUID.randomUUID();
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.of(or(leaf(a), and(leaf(b), leaf(c)))));

        service.appendToRoot(owner, RuleOwnerType.NODE, cohort, extra);

        verify(store).replace(owner, RuleOwnerType.NODE, cohort, or(leaf(a), and(leaf(b), leaf(c)), leaf(extra)));
    }

    @Test
    @DisplayName("si la hoja ya está en algún nivel del árbol no se agrega de nuevo")
    void appendIgnoresAnElementAlreadyInTheTree() {
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.of(and(leaf(a), or(leaf(b), leaf(c)))));

        service.appendToRoot(owner, RuleOwnerType.NODE, cohort, c);

        verify(store, never()).replace(owner, RuleOwnerType.NODE, cohort, and(leaf(a), or(leaf(b), leaf(c)), leaf(c)));
    }

    @Test
    @DisplayName("sin árbol guardado agregar un prerrequisito no toca el almacén: rige la arista plana")
    void appendWithoutATreeDoesNothing() {
        when(store.find(owner, RuleOwnerType.NODE)).thenReturn(Optional.empty());

        service.appendToRoot(owner, RuleOwnerType.NODE, cohort, a);

        verify(store, never()).replace(owner, RuleOwnerType.NODE, cohort, and(leaf(a)));
    }

    // ------------------------------------------------------------ lecturas del editor

    private static Node node(UUID id, PrerequisiteMode mode) {
        return Node.builder().id(id).prerequisiteMode(mode).build();
    }

    private static NodeEntity aliveNode(UUID id) {
        NodeEntity entity = new NodeEntity();
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private static SectionEntity aliveSection(UUID id) {
        SectionEntity entity = new SectionEntity();
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    @Test
    @DisplayName("un nodo con árbol guardado lee ese árbol")
    void nodeReadUsesTheStoredTree() {
        RuleGroup stored = and(leaf(a), or(leaf(b), leaf(c)));
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE)).thenReturn(Map.of(owner, stored));
        when(nodes.findAllById(Set.of(a, b, c))).thenReturn(List.of(aliveNode(a), aliveNode(b), aliveNode(c)));

        Map<UUID, RuleDto> rules = service.nodeRulesOf(List.of(node(owner, PrerequisiteMode.AND)), Map.of());

        assertEquals(RuleDtoMapper.toDto(stored), rules.get(owner));
    }

    @Test
    @DisplayName("un nodo con regla plana lee un grupo de un nivel armado con su modo y sus aristas")
    void nodeReadBuildsAOneGroupRuleFromTheFlatEdges() {
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE)).thenReturn(Map.of());
        when(nodes.findAllById(Set.of(a, b))).thenReturn(List.of(aliveNode(a), aliveNode(b)));

        Map<UUID, RuleDto> rules = service.nodeRulesOf(List.of(node(owner, PrerequisiteMode.OR)),
                Map.of(owner, List.of(a, b)));

        assertEquals(RuleDtoMapper.toDto(or(leaf(a), leaf(b))), rules.get(owner));
    }

    @Test
    @DisplayName("un nodo sin prerrequisitos no trae regla")
    void nodeReadOmitsTheRuleWhenThereAreNoPrerequisites() {
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE)).thenReturn(Map.of());

        Map<UUID, RuleDto> rules = service.nodeRulesOf(List.of(node(owner, PrerequisiteMode.AND)), Map.of());

        assertFalse(rules.containsKey(owner));
        verifyNoInteractions(nodes);
    }

    @Test
    @DisplayName("las hojas de nodos dados de baja no viajan en la lectura")
    void nodeReadDropsDeletedLeaves() {
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE))
                .thenReturn(Map.of(owner, and(leaf(a), or(leaf(b), leaf(c)))));
        when(nodes.findAllById(Set.of(a, b, c))).thenReturn(List.of(aliveNode(a), aliveNode(b)));

        Map<UUID, RuleDto> rules = service.nodeRulesOf(List.of(node(owner, PrerequisiteMode.AND)), Map.of());

        assertEquals(RuleDtoMapper.toDto(and(leaf(a), or(leaf(b)))), rules.get(owner));
    }

    @Test
    @DisplayName("si caen todas las hojas el nodo queda sin regla en la lectura")
    void nodeReadHasNoRuleWhenEveryLeafIsDeleted() {
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE)).thenReturn(Map.of(owner, and(leaf(a), or(leaf(b)))));
        when(nodes.findAllById(Set.of(a, b))).thenReturn(List.of());

        assertFalse(service.nodeRulesOf(List.of(node(owner, PrerequisiteMode.AND)), Map.of()).containsKey(owner));
    }

    @Test
    @DisplayName("varios nodos se leen con una sola consulta al almacén y una sola de vigencia")
    void severalNodesAreReadInOnePass() {
        UUID other = UUID.randomUUID();
        when(store.findAll(Set.of(owner, other), RuleOwnerType.NODE)).thenReturn(Map.of(owner, and(leaf(a), or(leaf(b)))));
        when(nodes.findAllById(Set.of(a, b, c))).thenReturn(List.of(aliveNode(a), aliveNode(b), aliveNode(c)));

        Map<UUID, RuleDto> rules = service.nodeRulesOf(
                List.of(node(owner, PrerequisiteMode.AND), node(other, PrerequisiteMode.OR)),
                Map.of(other, List.of(c)));

        assertEquals(2, rules.size());
        assertEquals(RuleDtoMapper.toDto(or(leaf(c))), rules.get(other));
        verify(store).findAll(Set.of(owner, other), RuleOwnerType.NODE);
        verify(nodes).findAllById(Set.of(a, b, c));
    }

    @Test
    @DisplayName("un nodo sin modo se lee como AND")
    void aNodeWithoutModeIsReadAsAnd() {
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE)).thenReturn(Map.of());
        when(nodes.findAllById(Set.of(a))).thenReturn(List.of(aliveNode(a)));

        Map<UUID, RuleDto> rules = service.nodeRulesOf(List.of(node(owner, null)), Map.of(owner, List.of(a)));

        assertEquals(PrerequisiteMode.AND, rules.get(owner).op());
    }

    @Test
    @DisplayName("la lectura de un solo nodo trae su regla")
    void singleNodeReadReturnsItsRule() {
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE)).thenReturn(Map.of());
        when(nodes.findAllById(Set.of(a, b))).thenReturn(List.of(aliveNode(a), aliveNode(b)));

        RuleDto rule = service.nodeRuleDto(owner, PrerequisiteMode.AND, List.of(a, b));

        assertEquals(RuleDtoMapper.toDto(and(leaf(a), leaf(b))), rule);
    }

    @Test
    @DisplayName("la lectura de un solo nodo sin reglas devuelve nulo")
    void singleNodeReadWithoutRulesIsNull() {
        when(store.findAll(Set.of(owner), RuleOwnerType.NODE)).thenReturn(Map.of());

        assertNull(service.nodeRuleDto(owner, PrerequisiteMode.AND, List.of()));
        verifyNoInteractions(nodeReader);
    }

    @Test
    @DisplayName("una sección con árbol guardado lee ese árbol y consulta las unidades, no los nodos")
    void sectionReadUsesTheStoredTree() {
        RuleGroup stored = and(leaf(a), or(leaf(b), leaf(c)));
        when(store.findAll(Set.of(owner), RuleOwnerType.SECTION)).thenReturn(Map.of(owner, stored));
        when(sections.findAllById(Set.of(a, b, c)))
                .thenReturn(List.of(aliveSection(a), aliveSection(b), aliveSection(c)));

        Map<UUID, RuleDto> rules = service.sectionRulesOf(
                List.of(Section.builder().id(owner).prerequisiteMode(PrerequisiteMode.AND).build()), Map.of());

        assertEquals(RuleDtoMapper.toDto(stored), rules.get(owner));
        verifyNoInteractions(nodes);
    }

    @Test
    @DisplayName("una sección con regla plana lee un grupo de un nivel y deja afuera las unidades dadas de baja")
    void sectionReadBuildsTheFlatRuleAndDropsDeletedSections() {
        when(store.findAll(Set.of(owner), RuleOwnerType.SECTION)).thenReturn(Map.of());
        when(sections.findAllById(Set.of(a, b))).thenReturn(List.of(aliveSection(a)));

        Map<UUID, RuleDto> rules = service.sectionRulesOf(
                List.of(Section.builder().id(owner).prerequisiteMode(PrerequisiteMode.OR).build()),
                Map.of(owner, List.of(a, b)));

        assertEquals(RuleDtoMapper.toDto(or(leaf(a))), rules.get(owner));
    }

    // ------------------------------------------------------------ respuesta

    @Test
    @DisplayName("la respuesta de una regla vacía no trae árbol")
    void emptyRuleHasNoDto() {
        assertNull(service.toDto(and()));
    }

    @Test
    @DisplayName("la respuesta de una regla con contenido trae el árbol")
    void ruleWithContentHasADto() {
        RuleDto dto = service.toDto(or(leaf(a), leaf(b)));

        assertEquals(PrerequisiteMode.OR, dto.op());
        assertEquals(2, dto.operands().size());
    }

    // ------------------------------------------------------------ isStructured

    @Test
    @DisplayName("un grupo plano no es estructurado: se expresa con modo y lista")
    void flatGroupIsNotStructured() {
        assertFalse(service.isStructured(and(leaf(a), leaf(b))));
    }

    @Test
    @DisplayName("un grupo anidado es estructurado")
    void nestedGroupIsStructured() {
        assertTrue(service.isStructured(and(leaf(a), or(leaf(b)))));
    }

    @Test
    @DisplayName("un grupo con XP mínimo es estructurado")
    void groupWithMinXpIsStructured() {
        assertTrue(service.isStructured(and(leaf(a)).withMinXp(5L)));
    }

    @Test
    @DisplayName("una regla vacía no es estructurada")
    void emptyRuleIsNotStructured() {
        assertFalse(service.isStructured(and()));
    }
}
