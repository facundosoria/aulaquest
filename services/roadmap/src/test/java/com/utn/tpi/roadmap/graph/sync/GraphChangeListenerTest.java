package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.support.TypedRelationFixtures.TwoUnits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relation;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-18.3 (DEC-021): toda edición de estructura deja la marca de su roadmap en
 * {@code graph_sync_pending} dentro de la misma transacción, y avisa después
 * del commit. Contra H2 con las migraciones y los servicios reales. Mismos
 * dobles que {@code RoadmapRoutesTest}, así Spring reutiliza el contexto.
 */
@SpringBootTest
@RecordApplicationEvents
@DisplayName("GraphChangeListener")
class GraphChangeListenerTest {

    @Autowired
    private GraphService graph;

    @Autowired
    private TypedRelationService relations;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private GraphSyncMarks marks;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private CourseGroupsClient groups;

    @MockitoBean
    private CourseRestrictionsClient restrictions;

    @MockitoBean
    private CourseParticipantsClient participants;

    private TwoUnits roadmap;

    @BeforeEach
    void setUp() {
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
        clearMark(roadmap.roadmapId());
    }

    @Nested
    @DisplayName("cada edición de estructura marca su roadmap")
    class EveryStructureEdit {

        @Test
        void creatingAUnitInANewCourseMarksTheNewRoadmap() {
            UUID course = UUID.randomUUID();

            graph.createSection(course, new SectionRequest("Fundamentos", 1));

            UUID created = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
            assertThat(marks.of(created)).isPresent();
        }

        @Test
        void renamingANodeMarksItsRoadmap() {
            graph.patchNode(roadmap.variables(), renamed("Variables y tipos"));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }

        @Test
        void addingAPrerequisiteMarksItsRoadmap() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }

        @Test
        void changingTheRulesOfAUnitMarksItsRoadmap() {
            graph.updateRules(roadmap.loops(), new RulesRequest(PrerequisiteMode.OR, List.of(roadmap.variables())));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }

        @Test
        void addingATypedRelationMarksItsRoadmap() {
            relations.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to"));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }

        @Test
        void hidingARelationTypeMarksItsRoadmap() {
            relations.replaceHiddenTypes(roadmap.roadmapId(), List.of("belongs_to"));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }

        @Test
        void deletingANodeMarksItsRoadmap() {
            graph.deleteNode(roadmap.variables());

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }
    }

    // Volver a crear algo dado de baja es restaurar su fila (la restricción
    // única la incluye). Cada caso limpia la marca antes del último paso, así
    // la marca que queda es la de la restauración.
    @Nested
    @DisplayName("restaurar una fila dada de baja también marca")
    class Restorations {

        @Test
        void hidingAgainAShownRelationTypeMarksItsRoadmap() {
            relations.replaceHiddenTypes(roadmap.roadmapId(), List.of("belongs_to"));
            relations.replaceHiddenTypes(roadmap.roadmapId(), List.of());
            clearMark(roadmap.roadmapId());

            relations.replaceHiddenTypes(roadmap.roadmapId(), List.of("belongs_to"));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
            assertThat(relations.hiddenTypes(roadmap.roadmapId()).hiddenTypes())
                    .containsExactly(RelationType.BELONGS_TO);
        }

        @Test
        void creatingAgainADeletedNodeRelationMarksItsRoadmap() {
            UUID deleted = relations.create(roadmap.roadmapId(),
                    relation(roadmap.variables(), roadmap.loops(), "related_to")).id();
            relations.delete(roadmap.roadmapId(), deleted);
            clearMark(roadmap.roadmapId());

            RelationResponse restored = relations.create(roadmap.roadmapId(),
                    relation(roadmap.variables(), roadmap.loops(), "related_to"));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
            assertThat(restored.id()).isEqualTo(deleted);
        }

        @Test
        void creatingAgainADeletedSectionRelationMarksItsRoadmap() {
            UUID deleted = relations.create(roadmap.roadmapId(),
                    relation(roadmap.firstSection(), roadmap.secondSection(), "recommends")).id();
            relations.delete(roadmap.roadmapId(), deleted);
            clearMark(roadmap.roadmapId());

            relations.create(roadmap.roadmapId(),
                    relation(roadmap.firstSection(), roadmap.secondSection(), "recommends"));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }

        @Test
        void requiringAgainARemovedPrerequisiteMarksItsRoadmap() {
            graph.updateRules(roadmap.loops(), new RulesRequest(PrerequisiteMode.AND, List.of(roadmap.variables())));
            graph.updateRules(roadmap.loops(), new RulesRequest(PrerequisiteMode.AND, List.of()));
            clearMark(roadmap.roadmapId());

            graph.updateRules(roadmap.loops(), new RulesRequest(PrerequisiteMode.AND, List.of(roadmap.variables())));

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
        }
    }

    @Nested
    @DisplayName("misma transacción")
    class SameTransaction {

        @Test
        void aRolledBackEditLeavesNoMarkAndNoChange() {
            assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
                graph.patchNode(roadmap.variables(), renamed("No se guarda"));
                throw new IllegalStateException("falla después de editar");
            }));

            assertThat(marks.of(roadmap.roadmapId())).isEmpty();
            assertThat(jdbc.queryForObject("SELECT name FROM node WHERE id = ?", String.class, roadmap.variables()))
                    .isEqualTo("Variables");
        }

        @Test
        void editingTwoRoadmapsInOneTransactionMarksBoth() {
            TwoUnits other = twoUnits(graph, roadmaps, UUID.randomUUID());
            clearMark(other.roadmapId());

            transactions.executeWithoutResult(status -> {
                graph.patchNode(roadmap.variables(), renamed("Variables I"));
                graph.patchNode(other.variables(), renamed("Variables II"));
            });

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
            assertThat(marks.of(other.roadmapId())).isPresent();
        }

        @Test
        void aSecondEditMovesTheMarkForwardInsteadOfAddingARow() {
            graph.patchNode(roadmap.variables(), renamed("Primera"));
            Instant first = marks.of(roadmap.roadmapId()).orElseThrow().markedAt();

            graph.patchNode(roadmap.variables(), renamed("Segunda"));

            assertThat(marks.of(roadmap.roadmapId()).orElseThrow().markedAt()).isAfterOrEqualTo(first);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM graph_sync_pending WHERE roadmap_id = ?",
                    Integer.class, roadmap.roadmapId())).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("lo que no es estructura y el aviso")
    class OutsideTheStructure {

        @Test
        void savingStudentStateDoesNotMarkAnything() {
            StudentCourseEntity state = new StudentCourseEntity();
            state.setCourseCohortId(roadmap.courseCohortId());
            state.setStudentId(UUID.randomUUID());
            state.setActive(true);

            studentCourses.save(state);

            assertThat(marks.of(roadmap.roadmapId())).isEmpty();
        }

        @Test
        void publishesTheChangedRoadmapAfterTheCommit() {
            events.clear();

            graph.patchNode(roadmap.loops(), renamed("Bucles for"));

            assertThat(events.stream(GraphStructureChanged.class))
                    .anySatisfy(changed -> assertThat(changed.roadmapIds()).contains(roadmap.roadmapId()));
        }

        @Test
        void doesNotPublishAnythingWhenTheEditRollsBack() {
            events.clear();

            assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
                graph.patchNode(roadmap.loops(), renamed("No se guarda"));
                throw new IllegalStateException("falla después de editar");
            }));

            assertThat(events.stream(GraphStructureChanged.class)).isEmpty();
        }
    }

    private void clearMark(UUID roadmapId) {
        jdbc.update("DELETE FROM graph_sync_pending WHERE roadmap_id = ?", roadmapId);
    }

    private static com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch renamed(String name) {
        return new com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch(null, name, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
    }
}
