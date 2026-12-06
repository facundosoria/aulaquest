package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.read.ReadParityFixtures.Editor;
import com.utn.tpi.roadmap.graph.read.ReadParityFixtures.FullRoadmap;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.GraphSyncTrigger;
import com.utn.tpi.roadmap.graph.sync.RoadmapProjector;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * T-18.6: con el mismo roadmap, el editor leído de Neo4j responde
 * exactamente lo mismo que leído de Postgres. Con Neo4j de Testcontainers;
 * sin Docker, se salta.
 */
@SpringBootTest
@DisplayName("Paridad del roadmap del editor entre Postgres y Neo4j")
class Neo4jRoadmapReaderParityTest {

    /** El test proyecta explícitamente; evita una segunda proyección asíncrona. */
    @MockitoBean
    private GraphSyncTrigger syncTrigger;

    @Autowired
    private Neo4jRoadmapReader reader;

    @Autowired
    private RoadmapProjector projector;

    @Autowired
    private GraphService graph;

    @Autowired
    private TypedRelationService relations;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodeRows;

    @Autowired
    private RoadmapResolver resolver;

    @Autowired
    private RuleTreeStore ruleTrees;

    @Autowired
    private Neo4jStructureLoader loader;

    @Autowired
    private Neo4jClient neo4j;

    @Autowired
    private GraphSyncMarks marks;

    /** The immediate copy is off: this suite projects by hand. */
    @MockitoBean
    private GraphSyncTrigger graphSyncTrigger;

    private FullRoadmap roadmap;

    private RequestAttributes previousRequest;

    @DynamicPropertySource
    static void neo4jProperties(DynamicPropertyRegistry registry) {
        GraphNeo4jContainer.register(registry);
    }

    @BeforeAll
    static void requireDocker() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
    }

    @BeforeEach
    void setUp() {
        previousRequest = RequestContextHolder.getRequestAttributes();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", UUID.randomUUID().toString());
        request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        GraphNeo4jContainer.emptyGraph(neo4j);
        roadmap = ReadParityFixtures.fullRoadmap(new Editor(graph, relations, roadmaps, sections, nodeRows, ruleTrees));
        projector.project(roadmap.roadmapId());
    }

    @AfterEach
    void restoreRequest() {
        RequestContextHolder.setRequestAttributes(previousRequest);
    }

    private RoadmapResponse fromPostgres() {
        // Con una marca pendiente, GraphReadSwitch cae a Postgres aunque Neo4j esté disponible.
        marks.mark(java.util.List.of(roadmap.roadmapId()));
        try {
            return graph.getRoadmap(resolver.ofRoadmap(roadmap.roadmapId()));
        } finally {
            marks.of(roadmap.roadmapId()).ifPresent(marks::clear);
        }
    }

    private static SectionResponse section(RoadmapResponse response, UUID sectionId) {
        return response.sections().stream().filter(section -> section.id().equals(sectionId)).findFirst()
                .orElseThrow();
    }

    private static NodeResponse node(RoadmapResponse response, UUID nodeId) {
        return response.sections().stream().flatMap(section -> section.nodes().stream())
                .filter(node -> node.id().equals(nodeId)).findFirst().orElseThrow();
    }

    @Test
    void aZoneComesBackInsideItsUnitAndNotAsAnotherUnit() {
        Zones zones = zones();
        projector.project(zones.roadmapId());

        RoadmapResponse fromNeo4j = reader.roadmap(zones.roadmapId());

        assertThat(fromNeo4j.sections()).extracting(SectionResponse::id).containsExactly(zones.unit());
        assertThat(fromNeo4j.sections().get(0).subsections()).extracting(SectionResponse::id)
                .containsExactly(zones.first(), zones.second());
        assertThat(fromNeo4j).usingRecursiveComparison().isEqualTo(fromPostgres(zones));
    }

    @Test
    void aRemovedZoneIsNotListedNeitherInsideItsUnitNorAsAnotherUnit() {
        Zones zones = zones();
        graph.deleteSection(zones.second());
        projector.project(zones.roadmapId());

        RoadmapResponse fromNeo4j = reader.roadmap(zones.roadmapId());

        assertThat(fromNeo4j.sections()).extracting(SectionResponse::id).containsExactly(zones.unit());
        assertThat(fromNeo4j.sections().get(0).subsections()).extracting(SectionResponse::id)
                .containsExactly(zones.first());
        assertThat(fromNeo4j).usingRecursiveComparison().isEqualTo(fromPostgres(zones));
    }

    @Test
    void aHiddenUnitWithAVisibleZoneIsTheSameAsInPostgres() {
        Zones zones = zones();
        SectionEntity unit = sections.findById(zones.unit()).orElseThrow();
        unit.setVisible(false);
        sections.save(unit);
        projector.project(zones.roadmapId());

        RoadmapResponse fromNeo4j = reader.roadmap(zones.roadmapId());

        assertThat(fromNeo4j.sections().get(0).visible()).isFalse();
        assertThat(fromNeo4j.sections().get(0).subsections()).extracting(SectionResponse::visible)
                .containsExactly(true, true);
        assertThat(fromNeo4j).usingRecursiveComparison().isEqualTo(fromPostgres(zones));
    }

    // Una unidad con dos zonas, en un curso propio: el roadmap completo de
    // setUp no tiene zonas y sus tests miran la lista exacta de unidades.
    private Zones zones() {
        UUID cohort = UUID.randomUUID();
        UUID unit = graph.createSection(cohort, new SectionRequest("Condicionales", 1)).id();
        UUID first = graph.createSection(cohort, SectionRequest.subsection("Bosque de práctica", 1, unit)).id();
        UUID second = graph.createSection(cohort, SectionRequest.subsection("Cueva de integración", 2, unit)).id();
        return new Zones(resolver.ofCourse(cohort).roadmapId(), unit, first, second);
    }

    private RoadmapResponse fromPostgres(Zones zones) {
        return graph.getRoadmap(resolver.ofRoadmap(zones.roadmapId()));
    }

    private record Zones(UUID roadmapId, UUID unit, UUID first, UUID second) {
    }

    @Test
    void theWholeRoadmapIsTheSame() {
        assertThat(reader.roadmap(roadmap.roadmapId())).usingRecursiveComparison().isEqualTo(fromPostgres());
    }

    @Test
    void aUnitKeepsItsStartFirstAndItsEndLast() {
        SectionResponse basics = section(reader.roadmap(roadmap.roadmapId()), roadmap.basics());

        assertThat(basics.nodes()).extracting(node -> node.data().name())
                .containsExactly("Bienvenidos", "Variables", "Tipos", "Bucles", "Parcial", "Felicitaciones");
    }

    @Test
    void aFlatOrListKeepsItsModeAndItsActiveRequirements() {
        NodeResponse loops = node(reader.roadmap(roadmap.roadmapId()), roadmap.loops());

        assertThat(loops).usingRecursiveComparison().isEqualTo(node(fromPostgres(), roadmap.loops()));
        assertThat(loops.prerequisiteNodeIds()).containsExactlyInAnyOrder(roadmap.variables(), roadmap.types());
    }

    @Test
    void aRequirementOnARemovedTopicIsNotShown() {
        NodeResponse types = node(reader.roadmap(roadmap.roadmapId()), roadmap.types());

        assertThat(types.prerequisiteNodeIds()).isEmpty();
        assertThat(types.rule()).isNull();
        assertThat(types).usingRecursiveComparison().isEqualTo(node(fromPostgres(), roadmap.types()));
    }

    @Test
    void aStoredTreeComesBackInItsSavedOrderWithItsMinimumXp() {
        NodeResponse exam = node(reader.roadmap(roadmap.roadmapId()), roadmap.exam());

        assertThat(exam.rule().minXp()).isEqualTo(150L);
        assertThat(exam.rule().operands().get(0).elementId()).isEqualTo(roadmap.variables());
        assertThat(exam.rule()).usingRecursiveComparison().isEqualTo(node(fromPostgres(), roadmap.exam()).rule());
    }

    @Test
    void aUnitKeepsItsRequirementAndItsFields() {
        SectionResponse structures = section(reader.roadmap(roadmap.roadmapId()), roadmap.structures());

        assertThat(structures.rules().prerequisiteSectionIds()).containsExactly(roadmap.basics());
        assertThat(structures).usingRecursiveComparison()
                .isEqualTo(section(fromPostgres(), roadmap.structures()));
    }

    @Test
    void aChallengeTheEngineRemovedIsStillListedAsUnavailable() {
        NodeResponse practice = node(reader.roadmap(roadmap.roadmapId()), roadmap.practice());

        assertThat(practice.challengeUnavailable()).isTrue();
        assertThat(practice).usingRecursiveComparison().isEqualTo(node(fromPostgres(), roadmap.practice()));
    }

    @Test
    void removedUnitsAndTopicsAreNotListed() {
        RoadmapResponse response = reader.roadmap(roadmap.roadmapId());

        assertThat(response.sections()).extracting(SectionResponse::name)
                .containsExactly("Fundamentos", "Estructuras", "Extra");
        assertThat(section(response, roadmap.basics()).nodes()).extracting(topic -> topic.data().name())
                .contains("Variables", "Parcial")
                .doesNotContain("Borrado");
    }

    @Test
    void theAvailabilityWindowsAndTheChallengeConfigurationAreTheSame() {
        Neo4jStructure structure = loader.load(roadmap.roadmapId()).orElseThrow();
        GraphSection basics = structure.sections().stream().filter(section -> section.getId().equals(roadmap.basics()))
                .findFirst().orElseThrow();
        GraphNode practice = structure.nodesBySection().get(roadmap.structures()).stream()
                .filter(node -> node.getId().equals(roadmap.practice())).findFirst().orElseThrow();
        SectionEntity storedUnit = sections.findById(roadmap.basics()).orElseThrow();
        Node storedNode = nodeRows.findById(roadmap.practice()).orElseThrow().toModel();

        assertThat(basics.getAvailableFrom()).isNotNull().isEqualTo(storedUnit.getAvailableFrom());
        assertThat(basics.getAvailableUntil()).isEqualTo(storedUnit.getAvailableUntil());
        assertThat(practice.getAvailableFrom()).isEqualTo(storedNode.getAvailableFrom());
        assertThat(practice.getAvailableUntil()).isEqualTo(storedNode.getAvailableUntil());
        assertThat(practice.getAllowedRetries()).isEqualTo(storedNode.getAllowedRetries());
        assertThat(practice.getTimeLimitMinutes()).isEqualTo(storedNode.getTimeLimitMinutes());
        assertThat(practice.getAllowedItemEffects()).isEqualTo(storedNode.getAllowedItemEffects());
        assertThat(practice.getUsesAi()).isEqualTo(storedNode.getUsesAi());
    }

    @Test
    void theItemEffectsAndTheAiFlagAreTheSameAsInPostgres() {
        NodeResponse practice = node(reader.roadmap(roadmap.roadmapId()), roadmap.practice());
        NodeResponse fromPostgres = node(fromPostgres(), roadmap.practice());

        assertThat(practice.allowedItemEffects()).containsExactly("ABSORB_FAILURE", "XP_MULTIPLIER");
        assertThat(practice.usesAi()).isTrue();
        assertThat(practice).usingRecursiveComparison().isEqualTo(fromPostgres);
    }

    @Test
    void aMixedRuleComesBackWithTheTypeOfEachLeaf() {
        RuleGroup fromNeo4j = loader.load(roadmap.roadmapId()).orElseThrow().rules().get(roadmap.structures());
        RuleGroup fromPostgres = ruleTrees.find(roadmap.structures(), RuleOwnerType.SECTION).orElseThrow();

        assertThat(fromNeo4j).usingRecursiveComparison().isEqualTo(fromPostgres);
        assertThat(fromNeo4j.leaves()).contains(roadmap.basics(), roadmap.variables());
    }

    @Test
    void aLegacyFlatRuleKeepsItsLeavesWithoutAnElementType() {
        RuleGroup fromNeo4j = loader.load(roadmap.roadmapId()).orElseThrow().rules().get(roadmap.loops());

        assertThat(fromNeo4j.operands()).isNotEmpty().allSatisfy(operand ->
                assertThat(((RuleLeaf) operand).elementType()).isNull());
    }

    @Test
    void aRoadmapThatIsNotInNeo4jIsAnError() {
        UUID missing = UUID.randomUUID();

        assertThatThrownBy(() -> reader.roadmap(missing)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(missing.toString());
    }
}
