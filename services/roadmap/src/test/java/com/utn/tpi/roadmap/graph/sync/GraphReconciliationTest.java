package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.support.FixedRoadmapOrganizations;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.GraphReport;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.RoadmapDifference;
import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.sync.RoadmapSnapshot.SectionData;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.node;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.roadmap;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.section;
import static com.utn.tpi.roadmap.graph.sync.SnapshotFixtures.snapshot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Reconstrucción y reconciliación de Neo4j (T-18.2): recorre todos los
 * roadmaps, sigue si uno falla, vuelve a marcar sólo los desfasados y no deja
 * correr dos pasadas a la vez.
 */
@ExtendWith(MockitoExtension.class)
class GraphReconciliationTest {

    @Mock
    private GraphSyncTrigger trigger;

    @Mock
    private RoadmapStructureReader reader;

    @Mock
    private Neo4jGraphCounter counter;

    @Mock
    private GraphSyncMarks marks;

    @Mock
    private RoadmapIds roadmapIds;

    @Mock
    private GraphAvailability availability;

    /** Mapper real: el esperado sale del mismo grafo que se guarda. */
    private final RoadmapGraphMapper mapper = new RoadmapGraphMapper();

    /** Roadmap que coincide en las dos bases. */
    private final RoadmapSnapshot inSync = snapshotWithOneTopic();

    /** Roadmap al que en Neo4j le falta su tema. */
    private final RoadmapSnapshot outOfSync = snapshotWithOneTopic();

    /** Roadmap dado de baja en Postgres. */
    private final UUID removed = UUID.randomUUID();

    private static RoadmapSnapshot snapshotWithOneTopic() {
        SectionData unit = section("Fundamentos", 1, List.of(node("Variables", 1)));
        return snapshot(roadmap(), List.of(unit), List.of(), Set.of(), Set.of());
    }

    private GraphReconciliation reconciliation() {
        when(availability.isAvailable()).thenReturn(true);
        return new GraphReconciliation(availability,
                roadmapIds, trigger, reader, mapper, counter, marks, new FixedRoadmapOrganizations());
    }

    private UUID idOf(RoadmapSnapshot snapshot) {
        return snapshot.roadmap().id();
    }

    private void neo4jHas(RoadmapSnapshot snapshot) {
        when(reader.read(idOf(snapshot))).thenReturn(Optional.of(snapshot));
        when(counter.actual(idOf(snapshot))).thenReturn(GraphCounts.expected(mapper.map(snapshot)));
    }

    private void neo4jLacksItsTopic(RoadmapSnapshot snapshot) {
        GraphCounts expected = GraphCounts.expected(mapper.map(snapshot));
        when(reader.read(idOf(snapshot))).thenReturn(Optional.of(snapshot));
        when(counter.actual(idOf(snapshot))).thenReturn(new GraphCounts(expected.sectionIds(), Set.of(),
                expected.rules(), expected.relations(), expected.flatPrerequisites(), expected.subsections(),
                Set.of()));
    }

    @Nested
    class Rebuild {

        @Test
        void graphAdminPassesFailFastWhenNeo4jIsUnavailable() {
            when(availability.isAvailable()).thenReturn(false);

            assertThatThrownBy(() -> new GraphReconciliation(availability, roadmapIds, trigger, reader, mapper,
                    counter, marks, new FixedRoadmapOrganizations()).rebuildAll())
                    .isInstanceOfSatisfying(ApiException.class, error -> {
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(error.getMessageKey()).isEqualTo("graph.unavailable");
                    });

            verifyNoInteractions(roadmapIds, trigger, reader, counter, marks);
        }

        @Test
        void copiesEveryRoadmapAlsoTheRemovedOnes() {
            when(roadmapIds.all()).thenReturn(List.of(idOf(inSync), removed));
            when(trigger.projectNow(idOf(inSync))).thenReturn(true);
            when(trigger.projectNow(removed)).thenReturn(false);
            neo4jHas(inSync);

            GraphReport report = reconciliation().rebuildAll();

            verify(trigger).projectNow(idOf(inSync));
            verify(trigger).projectNow(removed);
            assertThat(report.checked()).isEqualTo(1);
            assertThat(report.matching()).isEqualTo(1);
            assertThat(report.removed()).containsExactly(removed);
        }

        @Test
        void keepsGoingWhenOneRoadmapFails() {
            when(roadmapIds.all()).thenReturn(List.of(removed, idOf(inSync)));
            when(trigger.projectNow(removed)).thenThrow(new IllegalStateException("bolt://neo4j:7687 no responde"));
            when(trigger.projectNow(idOf(inSync))).thenReturn(true);
            neo4jHas(inSync);

            GraphReport report = reconciliation().rebuildAll();

            assertThat(report.failures()).singleElement().satisfies(failure ->
                    assertThat(failure.roadmapId()).isEqualTo(removed));
            assertThat(report.matching()).isEqualTo(1);
        }

        @Test
        void reportsTheKindOfFailureWithoutTheDriverDetail() {
            when(roadmapIds.all()).thenReturn(List.of(removed));
            when(trigger.projectNow(removed)).thenThrow(new IllegalStateException("bolt://neo4j:7687 no responde"));

            GraphReport report = reconciliation().rebuildAll();

            assertThat(report.failures()).singleElement().satisfies(failure ->
                    assertThat(failure.error()).isEqualTo("IllegalStateException"));
        }

        @Test
        void reportsWhatStillDiffersAfterCopying() {
            when(roadmapIds.all()).thenReturn(List.of(idOf(outOfSync)));
            when(trigger.projectNow(idOf(outOfSync))).thenReturn(true);
            neo4jLacksItsTopic(outOfSync);

            GraphReport report = reconciliation().rebuildAll();

            assertThat(report.matching()).isZero();
            assertThat(report.different()).singleElement().satisfies(difference -> {
                assertThat(difference.roadmapId()).isEqualTo(idOf(outOfSync));
                assertThat(difference.differences()).anyMatch(text -> text.startsWith("faltan nodos: "));
            });
        }

        @Test
        void neverMarksAgain() {
            when(roadmapIds.all()).thenReturn(List.of(idOf(inSync)));
            when(trigger.projectNow(idOf(inSync))).thenReturn(true);
            neo4jHas(inSync);

            assertThat(reconciliation().rebuildAll().markedAgain()).isEmpty();
            verifyNoInteractions(marks);
        }
    }

    @Nested
    class Reconcile {

        @Test
        void comparesWithoutCopying() {
            when(roadmapIds.all()).thenReturn(List.of(idOf(inSync)));
            neo4jHas(inSync);

            GraphReport report = reconciliation().reconcile();

            assertThat(report.matching()).isEqualTo(1);
            verify(trigger, never()).projectNow(any());
        }

        @Test
        void marksAgainOnlyTheRoadmapsThatDiffer() {
            when(roadmapIds.all()).thenReturn(List.of(idOf(inSync), idOf(outOfSync)));
            neo4jHas(inSync);
            neo4jLacksItsTopic(outOfSync);
            doAnswer(invocation -> {
                assertThat(OrganizationContext.requireCurrent()).isEqualTo(TestOrganization.ID);
                return null;
            }).when(marks).mark(List.of(idOf(outOfSync)));

            GraphReport report = reconciliation().reconcile();

            verify(marks).mark(List.of(idOf(outOfSync)));
            assertThat(report.markedAgain()).containsExactly(idOf(outOfSync));
            assertThat(OrganizationContext.current()).isEmpty();
        }

        @Test
        void doesNotMarkWhenEverythingMatches() {
            when(roadmapIds.all()).thenReturn(List.of(idOf(inSync)));
            neo4jHas(inSync);

            reconciliation().reconcile();

            verifyNoInteractions(marks);
        }

        @Test
        void listsARemovedRoadmapThatNeo4jAlsoRemovedApart() {
            when(roadmapIds.all()).thenReturn(List.of(removed));
            when(reader.read(removed)).thenReturn(Optional.empty());
            when(counter.isActive(removed)).thenReturn(false);

            GraphReport report = reconciliation().reconcile();

            assertThat(report.removed()).containsExactly(removed);
            assertThat(report.checked()).isZero();
            assertThat(report.different()).isEmpty();
            verify(counter, never()).actual(any());
            verifyNoInteractions(marks);
        }

        // Por ejemplo un UPDATE nativo en Postgres: la marca de la edición no
        // lo ve y, sin esto, T-18.6 seguiría mostrando el roadmap borrado.
        @Test
        void aRoadmapRemovedInPostgresButAliveInNeo4jDiffersAndIsMarked() {
            when(roadmapIds.all()).thenReturn(List.of(removed));
            when(reader.read(removed)).thenReturn(Optional.empty());
            when(counter.isActive(removed)).thenReturn(true);

            GraphReport report = reconciliation().reconcile();

            assertThat(report.different()).singleElement().satisfies(difference -> {
                assertThat(difference.roadmapId()).isEqualTo(removed);
                assertThat(difference.differences())
                        .containsExactly("el roadmap está dado de baja en Postgres y sigue vigente en Neo4j");
            });
            assertThat(report.removed()).containsExactly(removed);
            assertThat(report.markedAgain()).containsExactly(removed);
            verify(marks).mark(List.of(removed));
        }

        @Test
        void keepsGoingWhenNeo4jFailsForOneRoadmap() {
            when(roadmapIds.all()).thenReturn(List.of(idOf(outOfSync), idOf(inSync)));
            when(reader.read(idOf(outOfSync))).thenReturn(Optional.of(outOfSync));
            when(counter.actual(idOf(outOfSync))).thenThrow(new IllegalStateException("caído"));
            neo4jHas(inSync);

            GraphReport report = reconciliation().reconcile();

            assertThat(report.failures()).extracting(failure -> failure.roadmapId())
                    .containsExactly(idOf(outOfSync));
            assertThat(report.matching()).isEqualTo(1);
            assertThat(report.different()).extracting(RoadmapDifference::roadmapId).isEmpty();
        }
    }

    @Nested
    class OnePassAtATime {

        @Test
        void aSecondPassWhileOneIsRunningIs409() {
            GraphReconciliation reconciliation = reconciliation();
            when(roadmapIds.all()).thenAnswer(invocation -> {
                assertThatThrownBy(reconciliation::rebuildAll).isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.getMessageKey()).isEqualTo("graph.pass-running");
                });
                return List.of();
            });

            assertThat(reconciliation.reconcile().checked()).isZero();
        }

        @Test
        void aFailedPassReleasesTheLock() {
            GraphReconciliation reconciliation = reconciliation();
            when(roadmapIds.all()).thenThrow(new IllegalStateException("Postgres caído")).thenReturn(List.of());

            assertThatThrownBy(reconciliation::reconcile).isInstanceOf(IllegalStateException.class);

            assertThat(reconciliation.reconcile().checked()).isZero();
        }
    }

}
