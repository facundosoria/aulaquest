package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.CourseSectionsReconciliationService;
import com.utn.tpi.roadmap.services.CourseSectionsReconciliationService.ReconciliationResult;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.PrerequisiteEditor;
import com.utn.tpi.roadmap.services.SectionPrerequisiteEditor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-58.2 y HU-58: el sync con Courses trae las unidades y, como zonas dentro
 * de su unidad o de otra zona, las subsecciones (antes S3 las dejaba afuera).
 * Las zonas creadas a mano en el roadmap no se tocan. Si Courses da de baja la
 * unidad, sus zonas se van con ella; si la vuelve a publicar, vuelven las que se
 * fueron con ella. Contra H2 con el sync y el editor reales.
 */
@SpringBootTest(properties = {
    // H2 propia para aislar las pruebas de sincronización de subsecciones y evitar colisiones de estado global.
    "spring.datasource.url=jdbc:h2:mem:roadmap-subsectionsync;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@DisplayName("Sync con Courses y subsecciones")
class SubsectionSyncTest {

    private static final Instant HISTORICAL_DELETION = Instant.parse("2000-01-01T00:00:00Z");

    @Autowired
    private NodePrerequisiteRepository nodeEdges;

    @Autowired
    private PrerequisiteEditor nodeEditor;

    @Autowired
    private SectionPrerequisiteEditor sectionEditor;

    @Autowired
    private SectionPrerequisiteRepository sectionEdges;

    @Autowired
    private CourseSectionsReconciliationService reconciliation;

    @Autowired
    private GraphService graph;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private final UUID cohort = UUID.randomUUID();

    private final UUID basics = UUID.randomUUID();

    private final UUID loops = UUID.randomUUID();

    private UUID unit;

    @BeforeEach
    void syncTwoUnitsFromCourses() {
        reconciliation.reconcile(cohort, List.of(
                new CourseSection(basics, "Fundamentos", 0),
                new CourseSection(loops, "Bucles", 1)));
        unit = graph.getRoadmap(cohort).sections().get(0).id();
    }

    @Test
    void aSyncThatKeepsTheUnitLeavesItsManualZonesUntouched() {
        UUID zone = newZone("Zona A", 1);

        ReconciliationResult result = reconciliation.reconcile(cohort, List.of(
                new CourseSection(basics, "Fundamentos renombrada", 0),
                new CourseSection(loops, "Bucles", 1)));

        assertThat(result.removed()).isZero();
        SectionEntity kept = sections.findById(zone).orElseThrow();
        assertThat(kept.getName()).isEqualTo("Zona A");
        assertThat(kept.getSortOrder()).isEqualTo(1);
        assertThat(kept.getCourseSectionId()).isNull();
        assertThat(kept.parentSectionId()).isEqualTo(unit);
        assertThat(graph.getRoadmap(cohort).sections().get(0).subsections())
                .extracting(SectionResponse::id).containsExactly(zone);
    }

    @Test
    void theSyncStillOnlyBringsRootsToTheMap() {
        newZone("Zona A", 1);

        reconciliation.reconcile(cohort, List.of(
                new CourseSection(basics, "Fundamentos", 0),
                new CourseSection(loops, "Bucles", 1)));

        assertThat(graph.getRoadmap(cohort).sections()).extracting(SectionResponse::name)
                .containsExactly("Fundamentos", "Bucles");
    }

    @Test
    void aZoneIsNeverAnchoredToACoursesSectionWithItsNameAndPosition() {
        UUID zone = newZone("Arreglos", 1);
        UUID arrays = UUID.randomUUID();

        ReconciliationResult result = reconciliation.reconcile(cohort, List.of(
                new CourseSection(arrays, "Arreglos", 0),
                new CourseSection(basics, "Fundamentos", 1),
                new CourseSection(loops, "Bucles", 2)));

        assertThat(result.linked()).isZero();
        assertThat(result.created()).isEqualTo(1);
        SectionEntity kept = sections.findById(zone).orElseThrow();
        assertThat(kept.getCourseSectionId()).isNull();
        assertThat(kept.parentSectionId()).isEqualTo(unit);
        assertThat(graph.getRoadmap(cohort).sections()).extracting(SectionResponse::name)
                .containsExactly("Arreglos (2)", "Fundamentos", "Bucles");
    }

    @Test
    void whenCoursesDropsTheUnitItsZonesAndTheirNodesGoWithIt() {
        UUID zone = newZone("Zona A", 1);
        UUID zoneNode = newContent(zone);

        ReconciliationResult result = reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 0)));

        assertThat(result.removed()).isEqualTo(1);
        assertThat(sections.findById(unit)).isEmpty();
        assertThat(sections.findById(zone)).isEmpty();
        assertThat(nodes.findById(zoneNode)).isEmpty();
        assertThat(graph.getRoadmap(cohort).sections()).extracting(SectionResponse::name).containsExactly("Bucles");
    }

    @Test
    void whenCoursesPublishesTheUnitAgainItsZonesComeBackWithIt() {
        UUID zone = newZone("Zona A", 1);
        UUID zoneNode = newContent(zone);
        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 0)));

        ReconciliationResult result = reconciliation.reconcile(cohort, List.of(
                new CourseSection(basics, "Fundamentos", 0),
                new CourseSection(loops, "Bucles", 1)));

        assertThat(result.reactivated()).isEqualTo(1);
        assertThat(sections.findById(zone)).isPresent();
        assertThat(nodes.findById(zoneNode)).isPresent();
        assertThat(graph.getRoadmap(cohort).sections().get(0).subsections())
                .extracting(SectionResponse::id).containsExactly(zone);
    }

    @Test
    void aZoneRemovedByHandBeforeStaysRemovedWhenTheUnitComesBack() {
        UUID removedByHand = newZone("Zona vieja", 1);
        graph.deleteSection(removedByHand);
        // El reloj puede dar el mismo instante a las dos bajas; "antes" tiene que ser explícito.
        jdbc.update("UPDATE section SET deleted_at = deleted_at - INTERVAL '1' HOUR WHERE id = ?", removedByHand);
        UUID kept = newZone("Zona nueva", 1);
        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 0)));

        reconciliation.reconcile(cohort, List.of(
                new CourseSection(basics, "Fundamentos", 0),
                new CourseSection(loops, "Bucles", 1)));

        assertThat(sections.findById(removedByHand)).isEmpty();
        assertThat(sections.findById(kept)).isPresent();
    }

    @Test
    @DisplayName("una subsección de Courses se vuelve una zona de su unidad, anclada a ella")
    void aCoursesSubsectionBecomesAZoneOfItsUnit() {
        UUID practice = UUID.randomUUID();

        ReconciliationResult result = reconciliation.reconcile(cohort, withUnits(
                new CourseSection(practice, "Práctica guiada", 2, true, basics)));

        assertThat(result.created()).isEqualTo(1);
        SectionResponse zone = graph.getRoadmap(cohort).sections().get(0).subsections().get(0);
        assertThat(zone.name()).isEqualTo("Práctica guiada");
        assertThat(zone.sortOrder()).isEqualTo(3);
        assertThat(zone.courseSectionId()).isEqualTo(practice);
        assertThat(zone.parentSectionId()).isEqualTo(unit);
        assertThat(graph.getRoadmap(cohort).sections()).extracting(SectionResponse::name)
                .containsExactly("Fundamentos", "Bucles");
    }

    @Test
    @DisplayName("una subsección dentro de otra se vuelve una zona dentro de su zona, aunque llegue antes")
    void aSubsectionInsideASubsectionBecomesAZoneInsideItsZone() {
        UUID outer = UUID.randomUUID();
        UUID inner = UUID.randomUUID();

        reconciliation.reconcile(cohort, withUnits(
                new CourseSection(inner, "Claro", 0, true, outer),
                new CourseSection(outer, "Bosque", 0, true, basics)));

        SectionResponse forest = graph.getRoadmap(cohort).sections().get(0).subsections().get(0);
        assertThat(forest.courseSectionId()).isEqualTo(outer);
        assertThat(forest.subsections()).extracting(SectionResponse::name, SectionResponse::courseSectionId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Claro", inner));
    }

    @Test
    @DisplayName("renombrar, reordenar y ocultar en Courses llega a la zona, sin tocar sus nodos")
    void renamingReorderingAndHidingInCoursesReachTheZone() {
        UUID practice = UUID.randomUUID();
        reconciliation.reconcile(cohort, withUnits(new CourseSection(practice, "Práctica", 0, true, basics)));
        UUID zone = zoneOf(practice);
        UUID zoneNode = newContent(zone);

        ReconciliationResult result = reconciliation.reconcile(cohort, withUnits(
                new CourseSection(practice, "Práctica final", 4, false, basics)));

        assertThat(result.renamed()).isEqualTo(1);
        SectionEntity kept = sections.findById(zone).orElseThrow();
        assertThat(kept.getName()).isEqualTo("Práctica final");
        assertThat(kept.getSortOrder()).isEqualTo(5);
        assertThat(kept.isVisible()).isFalse();
        assertThat(nodes.findById(zoneNode)).isPresent();
    }

    @Test
    @DisplayName("si Courses borra la subsección, su zona se va con sus nodos y la unidad queda")
    void whenCoursesDropsTheSubsectionItsZoneGoesAndTheUnitStays() {
        UUID practice = UUID.randomUUID();
        reconciliation.reconcile(cohort, withUnits(new CourseSection(practice, "Práctica", 0, true, basics)));
        UUID zone = zoneOf(practice);
        UUID zoneNode = newContent(zone);
        UUID manual = newZone("Zona propia", 2);

        ReconciliationResult result = reconciliation.reconcile(cohort, withUnits());

        assertThat(result.removed()).isEqualTo(1);
        assertThat(sections.findById(zone)).isEmpty();
        assertThat(nodes.findById(zoneNode)).isEmpty();
        assertThat(sections.findById(unit)).isPresent();
        assertThat(sections.findById(manual)).isPresent();
    }

    @Test
    @DisplayName("si la subsección vuelve en Courses, vuelve la misma zona con sus nodos")
    void whenTheSubsectionComesBackItsZoneComesBackWithItsNodes() {
        UUID practice = UUID.randomUUID();
        reconciliation.reconcile(cohort, withUnits(new CourseSection(practice, "Práctica", 0, true, basics)));
        UUID zone = zoneOf(practice);
        UUID zoneNode = newContent(zone);
        reconciliation.reconcile(cohort, withUnits());

        ReconciliationResult result = reconciliation.reconcile(cohort, withUnits(
                new CourseSection(practice, "Práctica", 0, true, basics)));

        assertThat(result.reactivated()).isEqualTo(1);
        assertThat(result.created()).isZero();
        assertThat(zoneOf(practice)).isEqualTo(zone);
        assertThat(nodes.findById(zoneNode)).isPresent();
    }

    @Test
    @DisplayName("una zona hecha a mano con el mismo nombre en la misma unidad se adopta, no se duplica")
    void aManualZoneWithTheSameNameIsAdoptedNotDuplicated() {
        UUID manual = newZone("Práctica", 1);
        UUID practice = UUID.randomUUID();

        ReconciliationResult result = reconciliation.reconcile(cohort, withUnits(
                new CourseSection(practice, "práctica", 0, true, basics)));

        assertThat(result.linked()).isEqualTo(1);
        assertThat(result.created()).isZero();
        assertThat(sections.findById(manual).orElseThrow().getCourseSectionId()).isEqualTo(practice);
        assertThat(graph.getRoadmap(cohort).sections().get(0).subsections()).hasSize(1);
    }

    @Test
    @DisplayName("una subsección cuyo padre no está en el roadmap no se trae")
    void aSubsectionWithoutItsParentInTheRoadmapIsNotSynced() {
        ReconciliationResult result = reconciliation.reconcile(cohort, withUnits(
                new CourseSection(UUID.randomUUID(), "Huérfana", 0, true, UUID.randomUUID())));

        assertThat(result.created()).isZero();
        assertThat(graph.getRoadmap(cohort).sections().get(0).subsections()).isEmpty();
    }

    @Test
    @DisplayName("si vuelven una subsección y la que tiene adentro, vuelven las dos zonas, sin duplicarse")
    void whenANestedSubsectionComesBackItsZoneComesBackWithoutDuplicates() {
        UUID outer = UUID.randomUUID();
        UUID inner = UUID.randomUUID();
        List<CourseSection> nested = List.of(
                new CourseSection(outer, "Bosque", 0, true, basics),
                new CourseSection(inner, "Claro", 0, true, outer));
        reconciliation.reconcile(cohort, withUnits(nested.toArray(CourseSection[]::new)));
        UUID outerZone = zoneOf(outer);
        UUID innerZone = zoneOf(inner);
        UUID innerNode = newContent(innerZone);
        reconciliation.reconcile(cohort, withUnits());

        ReconciliationResult result = reconciliation.reconcile(cohort,
                withUnits(nested.toArray(CourseSection[]::new)));

        assertThat(result.created()).isZero();
        assertThat(zoneOf(outer)).isEqualTo(outerZone);
        assertThat(zoneOf(inner)).isEqualTo(innerZone);
        assertThat(nodes.findById(innerNode)).isPresent();
        // The next sync finds nothing to do: the cohort is not left unable to sync
        assertThat(reconciliation.reconcile(cohort, withUnits(nested.toArray(CourseSection[]::new))).created())
                .isZero();
    }

    @Test
    @DisplayName("si vuelve una subsección sin la que tenía adentro, la zona de adentro sigue de baja")
    void whenASubsectionComesBackWithoutItsInnerOneTheInnerZoneStaysGone() {
        UUID outer = UUID.randomUUID();
        UUID inner = UUID.randomUUID();
        reconciliation.reconcile(cohort, withUnits(
                new CourseSection(outer, "Bosque", 0, true, basics),
                new CourseSection(inner, "Claro", 0, true, outer)));
        UUID innerZone = zoneOf(inner);
        reconciliation.reconcile(cohort, withUnits());

        reconciliation.reconcile(cohort, withUnits(new CourseSection(outer, "Bosque", 0, true, basics)));

        assertThat(zoneOf(outer)).isNotNull();
        assertThat(sections.findById(innerZone)).isEmpty();
        assertThat(zonesOf(graph.getRoadmap(cohort).sections()))
                .extracting(SectionResponse::courseSectionId).containsExactly(outer);
    }

    @Test
    void aRecoveryNodeDoesNotGetBackAnEdgeWhenTheUnitOfItsPrerequisiteComesBack() {
        UUID loopsUnit = graph.getRoadmap(cohort).sections().get(1).id();
        UUID required = newContent(unit);
        UUID owner = newContent(loopsUnit);
        UUID edge = UUID.randomUUID();
        jdbc.update("INSERT INTO node_prerequisite (id, node_id, prerequisite_node_id, created_at) "
                + "VALUES (?, ?, ?, CURRENT_TIMESTAMP)", edge, owner, required);
        // Courses da de baja la unidad del prerrequisito: la arista se va con ella.
        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 0)));
        assertThat(edgeIsRemoved(edge)).isTrue();
        // Mientras tanto el nodo pasa a recuperación, que no tiene prerrequisitos propios.
        jdbc.update("UPDATE node SET lives_policy = 'RECOVERY' WHERE id = ?", owner);

        reconciliation.reconcile(cohort, withUnits());

        assertThat(nodes.findById(required)).isPresent();
        assertThat(edgeIsRemoved(edge)).isTrue();
    }

    @Test
    void aRecoveryNodeRemovedWithItsOwnUnitDoesNotGetBackItsEdgeEither() {
        UUID loopsUnit = graph.getRoadmap(cohort).sections().get(1).id();
        UUID required = newContent(unit);
        UUID owner = newContent(loopsUnit);
        UUID edge = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO node_prerequisite (id, node_id, prerequisite_node_id, created_at) "
                + "VALUES (?, ?, ?, CURRENT_TIMESTAMP)", edge, owner, required);
        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 0)));
        jdbc.update("UPDATE node SET lives_policy = 'RECOVERY' WHERE id = ?", owner);
        // Después se va también la unidad del dueño: la recuperación queda dada de baja.
        reconciliation.reconcile(cohort, List.of(new CourseSection(other, "Otra", 0)));
        assertThat(nodes.findById(owner)).isEmpty();

        // Vuelve primero la unidad del prerrequisito y después la del dueño.
        reconciliation.reconcile(cohort, List.of(
                new CourseSection(basics, "Fundamentos", 0), new CourseSection(other, "Otra", 1)));
        assertThat(edgeIsRemoved(edge)).isTrue();
        reconciliation.reconcile(cohort, List.of(new CourseSection(basics, "Fundamentos", 0),
                new CourseSection(loops, "Bucles", 1), new CourseSection(other, "Otra", 2)));

        assertThat(nodes.findById(owner)).isPresent();
        assertThat(edgeIsRemoved(edge)).isTrue();
    }

    private boolean edgeIsRemoved(UUID edge) {
        return jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM node_prerequisite WHERE id = ?",
                Boolean.class, edge);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void returningUnitDoesNotReviveNodesDeletedBeforeItsCascade(boolean inZone) {
        UUID owner = inZone ? newZone("Zona histórica", 1) : unit;
        UUID historical = newContent(owner);
        graph.deleteNode(historical);
        jdbc.update("UPDATE node SET deleted_at = ? WHERE id = ?",
                java.sql.Timestamp.from(HISTORICAL_DELETION), historical);
        UUID current = newContent(owner);

        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 1)));
        reconciliation.reconcile(cohort, withUnits());

        assertThat(nodes.findById(historical)).isEmpty();
        assertThat(nodes.findById(current)).isPresent();
        assertThat(jdbc.queryForObject("SELECT deleted_at FROM node WHERE id = ?",
                java.sql.Timestamp.class, historical).toInstant()).isEqualTo(HISTORICAL_DELETION);
    }

    @Test
    void returningUnitOnlyRestoresPrerequisitesRemovedByTheSameCascade() {
        UUID first = newContent(unit);
        UUID second = newContent(unit);
        UUID keptUnit = graph.getRoadmap(cohort).sections().get(1).id();
        UUID prerequisite = newContent(keptUnit);
        NodePrerequisiteEntity oldNodeEdge = new NodePrerequisiteEntity();
        oldNodeEdge.setNodeId(first);
        oldNodeEdge.setPrerequisiteNodeId(prerequisite);
        oldNodeEdge.softDelete(HISTORICAL_DELETION);
        nodeEdges.saveAndFlush(oldNodeEdge);
        NodePrerequisiteEntity currentNodeEdge = new NodePrerequisiteEntity();
        currentNodeEdge.setNodeId(second);
        currentNodeEdge.setPrerequisiteNodeId(prerequisite);
        nodeEdges.saveAndFlush(currentNodeEdge);
        SectionPrerequisiteEntity oldSectionEdge = new SectionPrerequisiteEntity();
        oldSectionEdge.setSectionId(unit);
        oldSectionEdge.setPrerequisiteSectionId(keptUnit);
        oldSectionEdge.softDelete(HISTORICAL_DELETION);
        sectionEdges.saveAndFlush(oldSectionEdge);
        SectionPrerequisiteEntity currentSectionEdge = new SectionPrerequisiteEntity();
        currentSectionEdge.setSectionId(keptUnit);
        currentSectionEdge.setPrerequisiteSectionId(unit);
        sectionEdges.saveAndFlush(currentSectionEdge);

        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 1)));
        reconciliation.reconcile(cohort, withUnits());

        assertThat(nodeEdges.findById(oldNodeEdge.getId())).isEmpty();
        assertThat(nodeEdges.findById(currentNodeEdge.getId())).isPresent();
        assertThat(sectionEdges.findById(oldSectionEdge.getId())).isEmpty();
        assertThat(sectionEdges.findById(currentSectionEdge.getId())).isPresent();
    }

    @Test
    void returningSectionDeletedInTheEditorRestoresItsCoordinatedNodes() {
        UUID node = newContent(unit);
        graph.deleteSection(unit);
        assertThat(nodes.findById(node)).isEmpty();

        reconciliation.reconcile(cohort, withUnits());

        assertThat(sections.findById(unit)).isPresent();
        assertThat(nodes.findById(node)).isPresent();
    }

    @Test
    void repeatingDeleteAndReturnKeepsOnlyTheLatestActiveNodes() {
        UUID original = newContent(unit);
        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 1)));
        reconciliation.reconcile(cohort, withUnits());
        graph.deleteNode(original);
        jdbc.update("UPDATE node SET deleted_at = ? WHERE id = ?",
                java.sql.Timestamp.from(HISTORICAL_DELETION), original);
        UUID replacement = newContent(unit);

        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 1)));
        reconciliation.reconcile(cohort, withUnits());

        assertThat(nodes.findById(original)).isEmpty();
        assertThat(nodes.findById(replacement)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void crossSectionEdgesWaitForBothEndpointsAndIgnoreHistoricalEdges(boolean restoreSecondFirst) {
        CourseSection kept = new CourseSection(UUID.randomUUID(), "Siempre activa", 2);
        reconciliation.reconcile(cohort, withUnits(kept));
        UUID secondUnit = graph.getRoadmap(cohort).sections().stream()
                .filter(section -> loops.equals(section.courseSectionId())).findFirst().orElseThrow().id();
        UUID firstNode = newContent(unit);
        UUID secondNode = newContent(secondUnit);
        NodePrerequisiteEntity activeNodeEdge = new NodePrerequisiteEntity();
        activeNodeEdge.setNodeId(firstNode);
        activeNodeEdge.setPrerequisiteNodeId(secondNode);
        nodeEdges.saveAndFlush(activeNodeEdge);
        NodePrerequisiteEntity historicalNodeEdge = new NodePrerequisiteEntity();
        historicalNodeEdge.setNodeId(secondNode);
        historicalNodeEdge.setPrerequisiteNodeId(firstNode);
        historicalNodeEdge.softDelete(HISTORICAL_DELETION);
        nodeEdges.saveAndFlush(historicalNodeEdge);
        SectionPrerequisiteEntity activeSectionEdge = new SectionPrerequisiteEntity();
        activeSectionEdge.setSectionId(unit);
        activeSectionEdge.setPrerequisiteSectionId(secondUnit);
        sectionEdges.saveAndFlush(activeSectionEdge);
        SectionPrerequisiteEntity historicalSectionEdge = new SectionPrerequisiteEntity();
        historicalSectionEdge.setSectionId(secondUnit);
        historicalSectionEdge.setPrerequisiteSectionId(unit);
        historicalSectionEdge.softDelete(HISTORICAL_DELETION);
        sectionEdges.saveAndFlush(historicalSectionEdge);

        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 1), kept));
        reconciliation.reconcile(cohort, List.of(kept));
        UUID firstReturn = restoreSecondFirst ? loops : basics;
        reconciliation.reconcile(cohort, List.of(new CourseSection(firstReturn, "Restaurada", 0), kept));

        assertThat(nodeEdges.findById(activeNodeEdge.getId())).isEmpty();
        assertThat(sectionEdges.findById(activeSectionEdge.getId())).isEmpty();
        reconciliation.reconcile(cohort, withUnits(kept));
        assertThat(nodeEdges.findById(activeNodeEdge.getId())).isPresent();
        assertThat(sectionEdges.findById(activeSectionEdge.getId())).isPresent();
        assertThat(nodeEdges.findById(historicalNodeEdge.getId())).isEmpty();
        assertThat(sectionEdges.findById(historicalSectionEdge.getId())).isEmpty();
    }

    @Test
    void removingPendingPrerequisitesCancelsTheirAutomaticRestoration() {
        CourseSection kept = new CourseSection(UUID.randomUUID(), "Siempre activa", 2);
        reconciliation.reconcile(cohort, withUnits(kept));
        UUID secondUnit = graph.getRoadmap(cohort).sections().stream()
                .filter(section -> loops.equals(section.courseSectionId())).findFirst().orElseThrow().id();
        UUID firstNode = newContent(unit);
        UUID secondNode = newContent(secondUnit);
        NodePrerequisiteEntity nodeEdge = new NodePrerequisiteEntity();
        nodeEdge.setNodeId(firstNode);
        nodeEdge.setPrerequisiteNodeId(secondNode);
        nodeEdges.saveAndFlush(nodeEdge);
        SectionPrerequisiteEntity sectionEdge = new SectionPrerequisiteEntity();
        sectionEdge.setSectionId(unit);
        sectionEdge.setPrerequisiteSectionId(secondUnit);
        sectionEdges.saveAndFlush(sectionEdge);
        reconciliation.reconcile(cohort, List.of(new CourseSection(loops, "Bucles", 1), kept));
        reconciliation.reconcile(cohort, List.of(kept));
        reconciliation.reconcile(cohort, List.of(new CourseSection(basics, "Fundamentos", 0), kept));

        nodeEditor.replacePrerequisites(firstNode, Set.of());
        sectionEditor.replacePrerequisites(unit, Set.of());
        reconciliation.reconcile(cohort, withUnits(kept));

        assertThat(nodeEdges.findById(nodeEdge.getId())).isEmpty();
        assertThat(sectionEdges.findById(sectionEdge.getId())).isEmpty();
    }

    /** The two units of the cohort, followed by the given subsections. */
    private List<CourseSection> withUnits(CourseSection... subsections) {
        List<CourseSection> catalog = new java.util.ArrayList<>(List.of(
                new CourseSection(basics, "Fundamentos", 0),
                new CourseSection(loops, "Bucles", 1)));
        catalog.addAll(List.of(subsections));
        return catalog;
    }

    /** The zone of this cohort's roadmap that mirrors a Courses subsection, read as the API answers it. */
    private UUID zoneOf(UUID courseSectionId) {
        return zonesOf(graph.getRoadmap(cohort).sections()).stream()
                .filter(zone -> courseSectionId.equals(zone.courseSectionId()))
                .findFirst().orElseThrow().id();
    }

    private static List<SectionResponse> zonesOf(List<SectionResponse> parents) {
        return parents.stream()
                .flatMap(parent -> java.util.stream.Stream.concat(parent.subsections().stream(),
                        zonesOf(parent.subsections()).stream()))
                .toList();
    }

    private UUID newZone(String name, int order) {
        return graph.createSection(cohort, SectionRequest.subsection(name, order, unit)).id();
    }

    private UUID newContent(UUID sectionId) {
        return contentNode(graph, sectionId, "Lectura " + UUID.randomUUID(), 1);
    }
}
