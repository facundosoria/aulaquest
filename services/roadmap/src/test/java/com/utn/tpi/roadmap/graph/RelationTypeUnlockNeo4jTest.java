package com.utn.tpi.roadmap.graph;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.repositories.GraphNodeRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphRoadmapRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphSectionRepository;
import com.utn.tpi.roadmap.graph.testing.GraphFixtures;
import com.utn.tpi.roadmap.graph.testing.RoadmapFixtures;
import com.utn.tpi.roadmap.graph.testing.RoadmapFixtures.TwoUnits;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.support.Neo4jSpringTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * T-65.1 (HU-65 CA4 y CA5): solo REQUIRES cambia el desbloqueo. Se une el mismo
 * par de nodos (o de secciones) con cada tipo del catálogo y se mira qué exige y
 * qué destraba en un Neo4j real. Sin Docker, se salta.
 */
class RelationTypeUnlockNeo4jTest extends Neo4jSpringTest {

    @Autowired
    private GraphSectionRepository sections;

    @Autowired
    private GraphNodeRepository nodes;

    @Autowired
    private GraphRoadmapRepository roadmaps;

    private long count(String cypher, Map<String, Object> parameters) {
        return neo4j.query(cypher).bindAll(parameters).fetchAs(Long.class).one().orElseThrow();
    }

    /** Un par de nodos de la misma sección: el ejercicio y el contenido. */
    @Nested
    class BetweenNodes {

        private GraphNode content;

        private GraphNode exercise;

        /** Guarda «el ejercicio [tipo] el contenido» con el tipo pedido. */
        private void saveExerciseLinkedToContent(RelationType type) {
            GraphSection section = GraphFixtures.section("Unidad 1");
            content = GraphFixtures.node(NodeType.CONTENT, "Variables", 1);
            exercise = GraphFixtures.node(NodeType.PRACTICAL_CHALLENGE, "Ejercicio", 2);
            if (type.affectsUnlock()) {
                GraphRule rule = GraphFixtures.rule(PrerequisiteMode.AND);
                rule.getNodeOperands().add(GraphFixtures.requires(content));
                exercise.setUnlockedBy(rule);
            } else {
                exercise.relations(type).add(RoadmapFixtures.nodeRelation(content));
            }
            section.getNodes().addAll(List.of(content, exercise));
            sections.save(section);
        }

        private Map<String, Object> ids() {
            return Map.of("exercise", exercise.getId().toString(), "content", content.getId().toString());
        }

        /** El ejercicio exige el contenido solo si el tipo es REQUIRES. */
        @ParameterizedTest
        @EnumSource(RelationType.class)
        void theExerciseRequiresTheContentOnlyWithRequires(RelationType type) {
            saveExerciseLinkedToContent(type);

            List<UUID> expected = type.affectsUnlock() ? List.of(content.getId()) : List.of();

            assertEquals(expected, nodes.findRequirementsOf(exercise.getId()).stream().map(GraphNode::getId).toList());
        }

        /** El contenido destraba el ejercicio solo si el tipo es REQUIRES. */
        @ParameterizedTest
        @EnumSource(RelationType.class)
        void theContentUnlocksTheExerciseOnlyWithRequires(RelationType type) {
            saveExerciseLinkedToContent(type);

            List<UUID> expected = type.affectsUnlock() ? List.of(exercise.getId()) : List.of();

            assertEquals(expected, nodes.findUnlockedBy(content.getId()).stream().map(GraphNode::getId).toList());
        }

        /** Cada tipo informativo queda en Neo4j con el nombre de su constante del catálogo. */
        @ParameterizedTest
        @EnumSource(value = RelationType.class, names = "REQUIRES", mode = EnumSource.Mode.EXCLUDE)
        void informativeTypesAreStoredWithTheCatalogName(RelationType type) {
            saveExerciseLinkedToContent(type);

            assertEquals(1, count("MATCH (:Node {id: $exercise})-[r:" + type.name() + "]->(:Node {id: $content}) "
                    + "RETURN count(r)", ids()));
        }

        /** REQUIRES no deja una relación con su nombre: queda como operando de la regla. */
        @Test
        void requiresIsStoredAsARuleOperand() {
            saveExerciseLinkedToContent(RelationType.REQUIRES);

            assertEquals(0, count("MATCH ()-[r:REQUIRES]->() RETURN count(r)", Map.of()));
            assertEquals(1, count("MATCH (:Node {id: $exercise})-[:UNLOCKED_BY]->(:Rule)"
                    + "-[:HAS_OPERAND]->(:Node {id: $content}) RETURN count(*)", ids()));
        }
    }

    /** Un par de unidades del mismo roadmap. */
    @Nested
    class BetweenSections {

        /** La unidad 2 exige la unidad 1 solo si el tipo es REQUIRES. */
        @ParameterizedTest
        @EnumSource(RelationType.class)
        void theSecondUnitRequiresTheFirstOnlyWithRequires(RelationType type) {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            if (!type.affectsUnlock()) {
                course.second().setUnlockedBy(null);
                course.second().relations(type).add(RoadmapFixtures.sectionRelation(course.first()));
            }
            roadmaps.save(course.roadmap());

            List<UUID> expected = type.affectsUnlock() ? List.of(course.first().getId()) : List.of();

            assertEquals(expected, sections.findRequirementsOf(course.second().getId()).stream()
                    .map(GraphSection::getId).toList());
        }
    }
}
