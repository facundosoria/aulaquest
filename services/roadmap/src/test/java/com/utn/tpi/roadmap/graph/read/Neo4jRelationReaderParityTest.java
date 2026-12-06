package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.read.ReadParityFixtures.Editor;
import com.utn.tpi.roadmap.graph.read.ReadParityFixtures.FullRoadmap;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.GraphSyncTrigger;
import com.utn.tpi.roadmap.graph.sync.RoadmapProjector;
import com.utn.tpi.roadmap.repositories.NodeRelationRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRelationRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.support.Neo4jSpringTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * T-18.6: /relations y los tipos ocultos leídos de Neo4j responden lo mismo,
 * y en el mismo orden, que leídos de Postgres. Sin Docker, se salta.
 */
@DisplayName("Paridad de las relaciones entre Postgres y Neo4j")
class Neo4jRelationReaderParityTest extends Neo4jSpringTest {

    /** El test proyecta explícitamente; evita una segunda proyección asíncrona. */
    @MockitoBean
    private GraphSyncTrigger syncTrigger;

    @Autowired
    private Neo4jRelationReader reader;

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
    private NodeRelationRepository nodeRelationRows;

    @Autowired
    private SectionRelationRepository sectionRelationRows;

    @Autowired
    private RuleTreeStore ruleTrees;

    @Autowired
    private GraphSyncMarks marks;

    private FullRoadmap roadmap;

    @BeforeEach
    void setUp() {
        roadmap = ReadParityFixtures.fullRoadmap(new Editor(graph, relations, roadmaps, sections, nodeRows, ruleTrees));
        projector.project(roadmap.roadmapId());
    }

    private List<RelationResponse> fromPostgres() {
        UUID roadmapId = roadmap.roadmapId();
        marks.mark(List.of(roadmapId));
        try {
            return relations.list(roadmapId);
        } finally {
            marks.of(roadmapId).ifPresent(marks::clear);
        }
    }

    private static List<RelationResponse> only(List<RelationResponse> all, Predicate<RelationResponse> kind) {
        return all.stream().filter(kind).toList();
    }

    private static boolean requires(RelationResponse relation) {
        return relation.relationType() == RelationType.REQUIRES;
    }

    @Test
    void theRequiresAreTheSameWithTheirPostgresIds() {
        List<RelationResponse> fromNeo4j = reader.list(roadmap.roadmapId());
        List<RelationResponse> fromPostgres = fromPostgres();

        // Postgres lee las aristas planas sin ORDER BY: dentro de los requires
        // el orden no está garantizado en ninguna de las dos lecturas.
        assertThat(only(fromNeo4j, Neo4jRelationReaderParityTest::requires))
                .containsExactlyInAnyOrderElementsOf(only(fromPostgres, Neo4jRelationReaderParityTest::requires));
    }

    @Test
    void theInformativeRelationsAreTheSame() {
        Predicate<RelationResponse> informative = relation -> !requires(relation);

        assertThat(only(reader.list(roadmap.roadmapId()), informative))
                .containsExactlyInAnyOrderElementsOf(only(fromPostgres(), informative));
    }

    // Postgres ordena sólo por created_at: dos relaciones creadas en el mismo
    // milisegundo pueden salir en cualquier orden. Lo que se garantiza es el
    // orden por fecha de alta, y eso es lo que se compara.
    @Test
    void theInformativeRelationsComeInTheOrderTheyWereCreated() {
        Map<UUID, Instant> createdAt = new HashMap<>();
        nodeRelationRows.findByRoadmapIdOrderByCreatedAtAsc(roadmap.roadmapId())
                .forEach(row -> createdAt.put(row.getId(), row.getCreatedAt()));
        sectionRelationRows.findByRoadmapIdOrderByCreatedAtAsc(roadmap.roadmapId())
                .forEach(row -> createdAt.put(row.getId(), row.getCreatedAt()));

        List<RelationResponse> nodeRelations = only(reader.list(roadmap.roadmapId()),
                relation -> !requires(relation) && relation.element() == RelationElement.NODE);

        assertThat(nodeRelations).hasSize(3);
        assertThat(nodeRelations).extracting(relation -> createdAt.get(relation.id()))
                .isSortedAccordingTo(Comparator.naturalOrder());
    }

    @Test
    void theRequiresComeFirst() {
        List<RelationResponse> fromNeo4j = reader.list(roadmap.roadmapId());

        int lastRequires = fromNeo4j.stream().filter(Neo4jRelationReaderParityTest::requires)
                .mapToInt(fromNeo4j::indexOf).max().orElseThrow();
        int firstInformative = fromNeo4j.stream().filter(relation -> !requires(relation))
                .mapToInt(fromNeo4j::indexOf).min().orElseThrow();
        assertThat(lastRequires).isLessThan(firstInformative);
    }

    @Test
    void aRequirementOnARemovedTopicIsNotListed() {
        assertThat(reader.list(roadmap.roadmapId()))
                .noneMatch(relation -> requires(relation) && relation.targetId().equals(roadmap.types()));
    }

    @Test
    void aUnitRequirementPointsFromTheRequiredUnitToTheOneThatAsks() {
        assertThat(reader.list(roadmap.roadmapId())).anySatisfy(relation -> {
            assertThat(relation.sourceId()).isEqualTo(roadmap.basics());
            assertThat(relation.targetId()).isEqualTo(roadmap.structures());
            assertThat(relation.relationType()).isEqualTo(RelationType.REQUIRES);
        });
    }

    @Test
    void theHiddenTypesAreTheSame() {
        assertThat(reader.hiddenTypes(roadmap.roadmapId())).isEqualTo(relations.hiddenTypes(roadmap.roadmapId()));
        assertThat(reader.hiddenTypes(roadmap.roadmapId()).hiddenTypes())
                .containsExactly(RelationType.RECOMMENDS, RelationType.PART_OF);
    }

    @Test
    void aRoadmapThatIsNotInNeo4jIsAnError() {
        assertThatThrownBy(() -> reader.list(UUID.randomUUID())).isInstanceOf(IllegalStateException.class);
    }
}
