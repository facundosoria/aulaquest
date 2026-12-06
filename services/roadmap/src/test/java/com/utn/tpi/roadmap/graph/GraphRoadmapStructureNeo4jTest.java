package com.utn.tpi.roadmap.graph;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import com.utn.tpi.roadmap.graph.model.GraphRule;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.graph.model.NodeRelation;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.model.SectionOperand;
import com.utn.tpi.roadmap.graph.model.SectionRelation;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-18.1 (HT-18, CA1 y CA5): el modelo completo del módulo graph se guarda y se
 * lee en un Neo4j real con el esquema aplicado: roadmaps, subsecciones, reglas
 * de sección y relaciones informativas del catálogo. Sin Docker, se salta.
 */
class GraphRoadmapStructureNeo4jTest extends Neo4jSpringTest {

    @Autowired
    private GraphRoadmapRepository roadmaps;

    @Autowired
    private GraphSectionRepository sections;

    @Autowired
    private GraphNodeRepository nodes;

    private long count(String cypher, Map<String, Object> parameters) {
        return neo4j.query(cypher).bindAll(parameters).fetchAs(Long.class).one().orElseThrow();
    }

    private static List<UUID> ids(List<GraphSection> graphSections) {
        return graphSections.stream().map(GraphSection::getId).toList();
    }

    /** Roadmaps: N por curso, uno principal (DEC-017). */
    @Nested
    class Roadmaps {

        /** El roadmap vuelve con sus dos unidades y los mismos ids. */
        @Test
        void theRoadmapComesBackWithItsSections() {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            roadmaps.save(course.roadmap());

            GraphRoadmap read = roadmaps.findById(course.roadmap().getId()).orElseThrow();

            assertAll(
                    () -> assertEquals(course.roadmap().getCourseCohortId(), read.getCourseCohortId()),
                    () -> assertTrue(read.isPrimary()),
                    () -> assertEquals(List.of(course.first().getId(), course.second().getId()),
                            read.getSections().stream()
                                    .sorted((a, b) -> Integer.compare(a.getSortOrder(), b.getSortOrder()))
                                    .map(GraphSection::getId).toList()));
        }

        /** El principal del curso se encuentra entre varios roadmaps del mismo curso. */
        @Test
        void thePrimaryIsFoundAmongSeveralRoadmaps() {
            UUID course = UUID.randomUUID();
            GraphRoadmap primary = RoadmapFixtures.roadmap(course, true);
            roadmaps.save(primary);
            roadmaps.save(RoadmapFixtures.roadmap(course, false));

            assertEquals(primary.getId(), roadmaps.findPrimaryOf(course).orElseThrow().getId());
        }

        /** Un principal dado de baja no se resuelve como principal del curso. */
        @Test
        void aDeletedPrimaryIsNotResolved() {
            UUID course = UUID.randomUUID();
            GraphRoadmap primary = RoadmapFixtures.roadmap(course, true);
            primary.setDeletedAt(Instant.now());
            roadmaps.save(primary);

            assertTrue(roadmaps.findPrimaryOf(course).isEmpty());
        }

        /** El principal de otro curso no se confunde con el de este. */
        @Test
        void anotherCoursePrimaryIsIgnored() {
            roadmaps.save(RoadmapFixtures.roadmap(UUID.randomUUID(), true));

            assertTrue(roadmaps.findPrimaryOf(UUID.randomUUID()).isEmpty());
        }

        /** Dos roadmaps del mismo curso son subgrafos separados: no comparten secciones. */
        @Test
        void twoRoadmapsOfACourseDoNotShareSections() {
            UUID course = UUID.randomUUID();
            TwoUnits first = RoadmapFixtures.twoUnits(course);
            TwoUnits second = RoadmapFixtures.twoUnits(course);
            second.roadmap().setPrimary(false);
            roadmaps.save(first.roadmap());
            roadmaps.save(second.roadmap());

            assertEquals(0, count("""
                    MATCH (a:Roadmap {id: $first})-[:HAS_SECTION]->(s:Section)<-[:HAS_SECTION]-(b:Roadmap {id: $second})
                    RETURN count(s)""", Map.of(
                    "first", first.roadmap().getId().toString(),
                    "second", second.roadmap().getId().toString())));
        }
    }

    /** Subsecciones (P6), colgadas de su sección con HAS_SUBSECTION. */
    @Nested
    class Subsections {

        /** La subsección vuelve dentro de su sección, con sus propios nodos. */
        @Test
        void theSubsectionComesBackInsideItsSection() {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            roadmaps.save(course.roadmap());

            GraphSection first = sections.findById(course.first().getId()).orElseThrow();
            GraphSection practice = first.getSubsections().get(0);

            assertAll(
                    () -> assertEquals(course.practice().getId(), practice.getId()),
                    () -> assertEquals(1, practice.getNodes().size()),
                    () -> assertEquals(NodeType.PRACTICAL_CHALLENGE, practice.getNodes().get(0).getType()));
        }

        /**
         * Como la deja el proyector: la subsección cuelga del roadmap como toda
         * unidad y, además, de su sección; es un solo nodo con las dos aristas.
         */
        @Test
        void theSubsectionHangsFromTheRoadmapAndFromItsSection() {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            course.roadmap().getSections().add(course.practice());
            roadmaps.save(course.roadmap());
            Map<String, Object> ids = Map.of(
                    "roadmap", course.roadmap().getId().toString(),
                    "first", course.first().getId().toString(),
                    "practice", course.practice().getId().toString());

            assertEquals(1, count("MATCH (:Roadmap {id: $roadmap})-[:HAS_SECTION]->(s:Section {id: $practice}) "
                    + "RETURN count(s)", ids));
            assertEquals(1, count("MATCH (:Section {id: $first})-[:HAS_SUBSECTION]->(s:Section {id: $practice}) "
                    + "RETURN count(s)", ids));
            assertEquals(1, count("MATCH (s:Section {id: $practice}) RETURN count(s)", ids));
        }
    }

    /** Reglas de sección (HU-58): el mismo árbol que las de nodo, con secciones. */
    @Nested
    class SectionRules {

        /** La unidad 2 exige la unidad 1. */
        @Test
        void theSecondUnitRequiresTheFirst() {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            roadmaps.save(course.roadmap());

            assertEquals(List.of(course.first().getId()), ids(sections.findRequirementsOf(course.second().getId())));
        }

        /** La regla vuelve con su operador y su operando sección. */
        @Test
        void theRuleComesBackWithItsSectionOperand() {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            roadmaps.save(course.roadmap());

            GraphRule rule = sections.findById(course.second().getId()).orElseThrow().getUnlockedBy();
            SectionOperand operand = rule.getSectionOperands().get(0);

            assertAll(
                    () -> assertEquals(PrerequisiteMode.AND, rule.getOp()),
                    () -> assertEquals(course.first().getId(), operand.getTarget().getId()),
                    () -> assertTrue(rule.getNodeOperands().isEmpty()));
        }

        /** Una subsección puede ser requisito (P6), también dentro de un grupo OR anidado. */
        @Test
        void aSubsectionCanBeANestedRequirement() {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            GraphRule either = GraphFixtures.rule(PrerequisiteMode.OR);
            either.getSectionOperands().add(RoadmapFixtures.requiresSection(course.practice()));
            course.second().getUnlockedBy().getGroupOperands().add(GraphFixtures.group(either));
            roadmaps.save(course.roadmap());

            // La unidad 1 y su subsección tienen el mismo sortOrder: el orden
            // entre ellas no está definido, así que se comparan como conjunto.
            assertEquals(Set.of(course.first().getId(), course.practice().getId()),
                    Set.copyOf(ids(sections.findRequirementsOf(course.second().getId()))));
        }

        /** Un requisito de sección dado de baja deja de contar. */
        @Test
        void aDeletedSectionRequirementStopsCounting() {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            course.second().getUnlockedBy().getSectionOperands().get(0).setDeletedAt(Instant.now());
            roadmaps.save(course.roadmap());

            assertTrue(sections.findRequirementsOf(course.second().getId()).isEmpty());
        }
    }

    /** Relaciones informativas del catálogo (DEC-018). */
    @Nested
    class CatalogRelations {

        /** Cada tipo entre nodos se guarda con su propio tipo de relación en Neo4j. */
        @ParameterizedTest
        @EnumSource(value = RelationType.class, names = "REQUIRES", mode = EnumSource.Mode.EXCLUDE)
        void eachNodeTypeIsStoredWithItsRelationshipType(RelationType type) {
            GraphSection section = GraphFixtures.section("Unidad 1");
            GraphNode quiz = GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, "Quiz", 1);
            GraphNode aiQuiz = GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, "Quiz con IA", 2);
            quiz.relations(type).add(RoadmapFixtures.nodeRelation(aiQuiz));
            section.getNodes().addAll(List.of(quiz, aiQuiz));
            sections.save(section);

            assertEquals(1, count("MATCH (:Node {id: $from})-[r:" + type.name() + "]->(:Node {id: $to}) RETURN count(r)",
                    Map.of("from", quiz.getId().toString(), "to", aiQuiz.getId().toString())));
            assertEquals(1, nodes.findById(quiz.getId()).orElseThrow().relations(type).size());
        }

        /** Cada tipo entre secciones se guarda con su propio tipo de relación en Neo4j. */
        @ParameterizedTest
        @EnumSource(value = RelationType.class, names = "REQUIRES", mode = EnumSource.Mode.EXCLUDE)
        void eachSectionTypeIsStoredWithItsRelationshipType(RelationType type) {
            TwoUnits course = RoadmapFixtures.twoUnits(UUID.randomUUID());
            course.second().relations(type).add(RoadmapFixtures.sectionRelation(course.first()));
            roadmaps.save(course.roadmap());

            List<SectionRelation> read = sections.findById(course.second().getId()).orElseThrow()
                    .relations(type);

            assertEquals(1, read.size());
            assertEquals(course.first().getId(), read.get(0).getTarget().getId());
        }

        /** Una relación informativa no es requisito: solo REQUIRES (el árbol de reglas) bloquea. */
        @Test
        void anInformativeRelationIsNotARequirement() {
            GraphSection section = GraphFixtures.section("Unidad 1");
            GraphNode quiz = GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, "Quiz", 1);
            GraphNode exercise = GraphFixtures.node(NodeType.PRACTICAL_CHALLENGE, "Ejercicio", 2);
            exercise.getRecommends().add(RoadmapFixtures.nodeRelation(quiz));
            exercise.getRelatedTo().add(RoadmapFixtures.nodeRelation(quiz));
            section.getNodes().addAll(List.of(quiz, exercise));
            sections.save(section);

            assertTrue(nodes.findRequirementsOf(exercise.getId()).isEmpty());
            assertTrue(nodes.findUnlockedBy(quiz.getId()).isEmpty());
        }

        /** El nombre, la visibilidad y el id propio de la relación vuelven igual. */
        @Test
        void labelVisibilityAndIdRoundTrip() {
            GraphSection section = GraphFixtures.section("Unidad 1");
            GraphNode quiz = GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, "Quiz", 1);
            GraphNode exam = GraphFixtures.node(NodeType.EXAM, "Parcial", 2);
            NodeRelation relation = RoadmapFixtures.nodeRelation(exam);
            relation.setLabel("Entra en el parcial");
            relation.setVisible(false);
            quiz.getPartOf().add(relation);
            section.getNodes().addAll(List.of(quiz, exam));
            sections.save(section);

            NodeRelation read = nodes.findById(quiz.getId()).orElseThrow().getPartOf().get(0);

            assertAll(
                    () -> assertEquals(relation.getId(), read.getId()),
                    () -> assertEquals("Entra en el parcial", read.getLabel()),
                    () -> assertFalse(read.isVisible()),
                    () -> assertNotNull(read.getElementId()));
        }

        /** Una relación dada de baja se conserva en Neo4j con su fecha de baja. */
        @Test
        void aDeletedRelationIsKeptWithItsDeletionDate() {
            GraphSection section = GraphFixtures.section("Unidad 1");
            GraphNode quiz = GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, "Quiz", 1);
            GraphNode aiQuiz = GraphFixtures.node(NodeType.THEORETICAL_CHALLENGE, "Quiz con IA", 2);
            NodeRelation relation = RoadmapFixtures.nodeRelation(aiQuiz);
            relation.setDeletedAt(Instant.now());
            quiz.getRelatedTo().add(relation);
            section.getNodes().addAll(List.of(quiz, aiQuiz));
            sections.save(section);

            assertEquals(1, count("MATCH ()-[r:RELATED_TO {id: $id}]->() WHERE r.deletedAt IS NOT NULL "
                    + "RETURN count(r)", Map.of("id", relation.getId().toString())));
        }
    }
}
