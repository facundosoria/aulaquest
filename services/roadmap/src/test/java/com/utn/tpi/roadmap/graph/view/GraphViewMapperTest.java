package com.utn.tpi.roadmap.graph.view;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphViewNode;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphViewSection;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.node;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.nodeEdge;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.roadmap;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.section;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.sectionEdge;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.zone;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Vista de grafo (HT-18, T-18.5): el profesor ve todo y el alumno sólo lo
 * visible de las unidades que le tocan.
 */
class GraphViewMapperTest {

    /** Nodo con posición guardada. */
    private final NodeResponse variables = node("Variables", 120, 40);

    /** Nodo que nunca se movió. */
    private final NodeResponse loops = node("Bucles", null, null);

    /** Nodo de la segunda unidad. */
    private final NodeResponse arrays = node("Arreglos", 10, 10);

    /** Unidad 1, con dos nodos. */
    private final SectionResponse basics = section("Fundamentos", 1, variables, loops);

    /** Unidad 2, con un nodo. */
    private final SectionResponse data = section("Datos", 2, arrays);

    /** Roadmap de las dos unidades. */
    private final RoadmapResponse roadmap = roadmap(basics, data);

    /** Prerrequisito: Bucles pide Variables. */
    private final RelationResponse requires = nodeEdge(RelationType.REQUIRES, variables, loops, true);

    /** Relación informativa visible. */
    private final RelationResponse related = nodeEdge(RelationType.RELATED_TO, variables, arrays, true);

    /** Relación informativa que el alumno no ve. */
    private final RelationResponse invisible = nodeEdge(RelationType.PART_OF, loops, arrays, false);

    private GraphSource source(List<RelationType> hidden) {
        return new GraphSource(roadmap, List.of(requires, related, invisible), hidden);
    }

    @Nested
    class ProfessorView {

        @Test
        void keepsTheRoadmapAndCourseIds() {
            GraphView view = GraphViewMapper.toProfessorView(source(List.of()));

            assertThat(view.roadmapId()).isEqualTo(roadmap.id());
            assertThat(view.courseId()).isEqualTo(roadmap.courseCohortId());
        }

        @Test
        void listsEveryNodeWithItsUnit() {
            GraphView view = GraphViewMapper.toProfessorView(source(List.of()));

            assertThat(view.nodes()).extracting(GraphViewNode::name)
                    .containsExactly("Variables", "Bucles", "Arreglos");
            assertThat(view.nodes()).extracting(GraphViewNode::sectionId)
                    .containsExactly(basics.id(), basics.id(), data.id());
        }

        @Test
        void copiesTypeStateAndPosition() {
            GraphViewNode first = GraphViewMapper.toProfessorView(source(List.of())).nodes().get(0);

            assertThat(first.id()).isEqualTo(variables.id());
            assertThat(first.type()).isEqualTo(variables.data().type());
            assertThat(first.sortOrder()).isEqualTo(variables.data().sortOrder());
            assertThat(first.mandatory()).isTrue();
            assertThat(first.livesPolicy()).isEqualTo(variables.data().livesPolicy());
            assertThat(first.available()).isTrue();
            assertThat(first.challengePublished()).isTrue();
            assertThat(first.x()).isEqualTo(120);
            assertThat(first.y()).isEqualTo(40);
        }

        @Test
        void leavesTheNeverMovedNodeWithoutPosition() {
            GraphViewNode second = GraphViewMapper.toProfessorView(source(List.of())).nodes().get(1);

            assertThat(second.x()).isNull();
            assertThat(second.y()).isNull();
        }

        @Test
        void keepsEveryEdgeInItsOrder() {
            GraphView view = GraphViewMapper.toProfessorView(source(List.of(RelationType.RELATED_TO)));

            assertThat(view.edges()).containsExactly(requires, related, invisible);
        }

        @Test
        void putsTheUnitsAndHiddenTypesInTheLayout() {
            GraphView view = GraphViewMapper.toProfessorView(source(List.of(RelationType.BELONGS_TO)));

            assertThat(view.layout().sections()).extracting(GraphViewSection::name)
                    .containsExactly("Fundamentos", "Datos");
            assertThat(view.layout().hiddenTypes()).containsExactly(RelationType.BELONGS_TO);
        }

        @Test
        void keepsTheHiddenUnitsToEditThem() {
            SectionResponse hidden = section("Borrador", 3, false, node("Oculto", null, null));

            GraphView view = GraphViewMapper.toProfessorView(new GraphSource(roadmap(basics, hidden), List.of(),
                    List.of()));

            assertThat(view.layout().sections()).extracting(GraphViewSection::visible).containsExactly(true, false);
            assertThat(view.nodes()).extracting(GraphViewNode::name).contains("Oculto");
        }

        @Test
        void showsAnEmptyRoadmapWithEmptyLists() {
            GraphView view = GraphViewMapper.toProfessorView(new GraphSource(roadmap(), List.of(), List.of()));

            assertThat(view.nodes()).isEmpty();
            assertThat(view.edges()).isEmpty();
            assertThat(view.layout().sections()).isEmpty();
        }
    }

    @Nested
    class StudentView {

        @Test
        void dropsTheEdgesTheProfessorMadeInvisible() {
            GraphView view = GraphViewMapper.toStudentView(source(List.of()), id -> true);

            assertThat(view.edges()).containsExactly(requires, related);
        }

        @Test
        void dropsTheEdgesOfAHiddenType() {
            GraphView view = GraphViewMapper.toStudentView(source(List.of(RelationType.RELATED_TO)), id -> true);

            assertThat(view.edges()).containsExactly(requires);
        }

        @Test
        void hidingRequiresOnlyChangesTheDrawing() {
            GraphView view = GraphViewMapper.toStudentView(source(List.of(RelationType.REQUIRES)), id -> true);

            assertThat(view.edges()).containsExactly(related);
            assertThat(view.nodes()).hasSize(3);
        }

        @Test
        void keepsOnlyTheUnitsInItsView() {
            GraphView view = GraphViewMapper.toStudentView(source(List.of()), Set.of(basics.id())::contains);

            assertThat(view.layout().sections()).extracting(GraphViewSection::id).containsExactly(basics.id());
            assertThat(view.nodes()).extracting(GraphViewNode::name).containsExactly("Variables", "Bucles");
        }

        @Test
        void dropsTheEdgesThatTouchANodeOutOfItsView() {
            GraphView view = GraphViewMapper.toStudentView(source(List.of()), Set.of(basics.id())::contains);

            assertThat(view.edges()).containsExactly(requires);
        }

        @Test
        void dropsTheUnitsThatAreNotVisible() {
            SectionResponse hidden = section("Borrador", 3, false, node("Oculto", null, null));
            GraphSource withHidden = new GraphSource(roadmap(basics, hidden), List.of(), List.of());

            GraphView view = GraphViewMapper.toStudentView(withHidden, id -> true);

            assertThat(view.layout().sections()).extracting(GraphViewSection::name).containsExactly("Fundamentos");
            assertThat(view.nodes()).extracting(GraphViewNode::name).doesNotContain("Oculto");
        }

        @Test
        void keepsTheUnitEdgesOnlyWhenBothEndsAreInView() {
            RelationResponse unitRequires = sectionEdge(RelationType.REQUIRES, basics, data);
            GraphSource units = new GraphSource(roadmap, List.of(unitRequires), List.of());

            assertThat(GraphViewMapper.toStudentView(units, id -> true).edges()).containsExactly(unitRequires);
            assertThat(GraphViewMapper.toStudentView(units, Set.of(basics.id())::contains).edges()).isEmpty();
        }

        @Test
        void doesNotLearnWhichTypesAreHidden() {
            GraphView view = GraphViewMapper.toStudentView(source(List.of(RelationType.PART_OF)), id -> true);

            assertThat(view.layout().hiddenTypes()).isEmpty();
        }
    }

    /** T-58.2: el roadmap trae cada zona dentro de su unidad y el grafo la dibuja como un grupo más. */
    @Nested
    class Subsections {

        /** Nodo dentro de la zona visible. */
        private final NodeResponse zoneNode = node("Matrices", 30, 30);

        /** Nodo dentro de la zona oculta. */
        private final NodeResponse hiddenNode = node("Borrador de zona", null, null);

        /** Zona visible de Datos. */
        private final SectionResponse zone = zone(data, "Zona matrices", true, zoneNode);

        /** Zona oculta de Datos. */
        private final SectionResponse hiddenZone = zone(data, "Zona oculta", false, hiddenNode);

        /** Datos con sus dos zonas anidadas, como lo devuelve el editor. */
        private final SectionResponse dataWithZones = data.withSubsections(List.of(zone, hiddenZone));

        /** Arista de un nodo raíz a un nodo de la zona. */
        private final RelationResponse toZone = nodeEdge(RelationType.REQUIRES, arrays, zoneNode, true);

        /** Arista de unidad hacia la zona. */
        private final RelationResponse unitToZone = sectionEdge(RelationType.REQUIRES, basics, zone);

        private GraphSource withZones() {
            return new GraphSource(roadmap(basics, dataWithZones), List.of(toZone, unitToZone), List.of());
        }

        @Test
        void theProfessorGetsEachZoneAsAGroupRightAfterItsUnit() {
            GraphView view = GraphViewMapper.toProfessorView(withZones());

            assertThat(view.layout().sections()).extracting(GraphViewSection::name)
                    .containsExactly("Fundamentos", "Datos", "Zona matrices", "Zona oculta");
            assertThat(view.layout().sections()).extracting(GraphViewSection::parentSectionId)
                    .containsExactly(null, null, data.id(), data.id());
        }

        @Test
        void theProfessorGetsTheZoneNodesWithTheirZone() {
            GraphView view = GraphViewMapper.toProfessorView(withZones());

            assertThat(view.nodes()).extracting(GraphViewNode::name)
                    .containsExactly("Variables", "Bucles", "Arreglos", "Matrices", "Borrador de zona");
            assertThat(view.nodes()).filteredOn(node -> node.id().equals(zoneNode.id()))
                    .extracting(GraphViewNode::sectionId).containsExactly(zone.id());
        }

        @Test
        void theProfessorKeepsTheEdgesThatTouchAZone() {
            assertThat(GraphViewMapper.toProfessorView(withZones()).edges()).containsExactly(toZone, unitToZone);
        }

        @Test
        void theStudentGetsTheVisibleZoneWithItsNodesAndEdges() {
            GraphView view = GraphViewMapper.toStudentView(withZones(), id -> true);

            assertThat(view.layout().sections()).extracting(GraphViewSection::name)
                    .containsExactly("Fundamentos", "Datos", "Zona matrices");
            assertThat(view.nodes()).extracting(GraphViewNode::name).contains("Matrices")
                    .doesNotContain("Borrador de zona");
            assertThat(view.edges()).containsExactly(toZone, unitToZone);
        }

        @Test
        void theStudentDoesNotGetAZoneOutOfItsGroupView() {
            GraphView view = GraphViewMapper.toStudentView(withZones(), Set.of(basics.id(), data.id())::contains);

            assertThat(view.layout().sections()).extracting(GraphViewSection::name)
                    .containsExactly("Fundamentos", "Datos");
            assertThat(view.nodes()).extracting(GraphViewNode::name).doesNotContain("Matrices");
            assertThat(view.edges()).isEmpty();
        }

        @Test
        void aUnitOutOfViewTakesItsZonesAwayWithIt() {
            GraphView view = GraphViewMapper.toStudentView(withZones(), Set.of(basics.id(), zone.id())::contains);

            assertThat(view.layout().sections()).extracting(GraphViewSection::name).containsExactly("Fundamentos");
            assertThat(view.nodes()).extracting(GraphViewNode::name).containsExactly("Variables", "Bucles");
        }
    }
}
