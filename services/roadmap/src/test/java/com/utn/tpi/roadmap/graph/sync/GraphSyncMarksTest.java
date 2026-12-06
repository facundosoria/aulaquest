package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks.PendingMark;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Marcas de {@code graph_sync_pending} sobre H2 con la migración real
 * (T-18.3). Mismos dobles que {@code RoadmapRoutesTest}.
 */
@SpringBootTest
@DisplayName("GraphSyncMarks")
class GraphSyncMarksTest {

    @Autowired
    private GraphSyncMarks marks;

    @Autowired
    private GraphService graph;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private NamedParameterJdbcTemplate namedJdbc;

    @Autowired
    private TransactionTemplate transactions;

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

    /**
     * Copias inmediatas apagadas: las del setUp fallaban contra un Neo4j que no
     * existe y sumaban intentos a la marca del caso (recordFailure).
     */
    @MockitoBean(name = GraphSyncSchedulingConfig.EXECUTOR)
    private TaskExecutor immediateCopies;

    private UUID roadmapId;

    @Test
    void clearsCopiedMarkFromAnUnboundWorker() throws Exception {
        marks.mark(List.of(roadmapId));
        PendingMark copied = marks.of(roadmapId).orElseThrow();

        boolean cleared = CompletableFuture.supplyAsync(() -> {
            assertThat(OrganizationContext.current()).isEmpty();
            return marks.clear(copied);
        }).get(10, TimeUnit.SECONDS);

        assertThat(cleared).isTrue();
        assertThat(marks.of(roadmapId)).isEmpty();
    }

    @Test
    void recordsCopyFailureFromAnUnboundWorker() throws Exception {
        marks.mark(List.of(roadmapId));

        CompletableFuture.runAsync(() -> {
            assertThat(OrganizationContext.current()).isEmpty();
            marks.recordFailure(roadmapId, "Neo4j unavailable");
        }).get(10, TimeUnit.SECONDS);

        assertThat(marks.of(roadmapId).orElseThrow().attempts()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT last_error FROM graph_sync_pending WHERE roadmap_id = ?",
                String.class, roadmapId)).isEqualTo("Neo4j unavailable");
    }

    @BeforeEach
    void setUp() {
        roadmapId = twoUnits(graph, roadmaps, UUID.randomUUID()).roadmapId();
        jdbc.update("DELETE FROM graph_sync_pending WHERE roadmap_id = ?", roadmapId);
    }

    @Nested
    @DisplayName("mark y of")
    class Mark {

        @Test
        void marksARoadmapWithNoAttempts() {
            marks.mark(List.of(roadmapId));

            assertThat(marks.of(roadmapId)).hasValueSatisfying(mark -> assertThat(mark.attempts()).isZero());
        }

        @Test
        void markingTwiceKeepsASingleRow() {
            marks.mark(List.of(roadmapId));
            marks.mark(List.of(roadmapId));

            assertThat(jdbc.queryForObject("SELECT count(*) FROM graph_sync_pending WHERE roadmap_id = ?",
                    Integer.class, roadmapId)).isEqualTo(1);
        }

        @Test
        void hasNoMarkForARoadmapWithoutChanges() {
            assertThat(marks.of(roadmapId)).isEmpty();
        }
    }

    @Nested
    @DisplayName("clear")
    class Clear {

        @Test
        void clearsTheMarkThatWasCopied() {
            marks.mark(List.of(roadmapId));
            PendingMark copied = marks.of(roadmapId).orElseThrow();

            assertThat(marks.clear(copied)).isTrue();
            assertThat(marks.of(roadmapId)).isEmpty();
        }

        @Test
        @DisplayName("una marca nueva durante la copia sobrevive al clear de la anterior")
        void keepsAMarkThatWasMarkedAgainDuringTheCopy() {
            marks.mark(List.of(roadmapId));
            PendingMark copied = marks.of(roadmapId).orElseThrow();
            marks.mark(List.of(roadmapId));

            assertThat(marks.clear(copied)).isFalse();
            assertThat(marks.of(roadmapId)).hasValueSatisfying(mark ->
                    assertThat(mark.generation()).isEqualTo(copied.generation() + 1));
        }

        @Test
        @DisplayName("otra instancia que marca con el mismo instante no pierde su cambio")
        void anotherInstanceWithTheSameInstantKeepsItsMark() {
            marks.mark(List.of(roadmapId));
            PendingMark copied = marks.of(roadmapId).orElseThrow();
            // Otra réplica, con su propio GraphSyncMarks sobre la misma base, marca
            // el mismo roadmap en el mismo microsegundo: antes de V102, clear(copied)
            // borraba esa marca porque marked_at coincidía.
            markAs(otherInstance(), roadmapId, Timestamp.from(copied.markedAt()));

            assertThat(marks.clear(copied)).isFalse();
            assertThat(marks.of(roadmapId)).hasValueSatisfying(mark -> {
                assertThat(mark.markedAt()).isEqualTo(copied.markedAt());
                assertThat(mark.generation()).isEqualTo(copied.generation() + 1);
            });
        }

        @Test
        @DisplayName("dos instancias marcando a la vez con el mismo instante suben dos generaciones")
        void concurrentInstancesNeverShareAGeneration() throws Exception {
            marks.mark(List.of(roadmapId));
            PendingMark copied = marks.of(roadmapId).orElseThrow();
            Timestamp sameInstant = Timestamp.from(copied.markedAt());
            // Cada réplica escribe desde un request de la misma organización.
            UUID organization = OrganizationContext.requireCurrent();
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService replicas = Executors.newFixedThreadPool(2);
            try {
                List<Future<?>> writes = List.of(
                        replicas.submit(() -> OrganizationContext.withOrganization(organization,
                                () -> awaitAndMark(start, otherInstance(), sameInstant))),
                        replicas.submit(() -> OrganizationContext.withOrganization(organization,
                                () -> awaitAndMark(start, otherInstance(), sameInstant))));
                start.countDown();
                for (Future<?> write : writes) {
                    write.get(30, TimeUnit.SECONDS);
                }
            } finally {
                replicas.shutdownNow();
            }

            assertThat(marks.clear(copied)).isFalse();
            assertThat(marks.of(roadmapId)).hasValueSatisfying(mark ->
                    assertThat(mark.generation()).isEqualTo(copied.generation() + 2));
        }

        private void awaitAndMark(CountDownLatch start, GraphSyncMarks instance, Timestamp at) {
            try {
                start.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
            markAs(instance, roadmapId, at);
        }
    }

    /** Otra réplica del servicio: su propio almacén de marcas sobre la misma base. */
    private GraphSyncMarks otherInstance() {
        return new GraphSyncMarks(namedJdbc);
    }

    /**
     * Lo que hace {@link GraphChangeListener} en el commit de una edición, desde
     * otra instancia y con un instante dado.
     */
    private void markAs(GraphSyncMarks instance, UUID roadmap, Timestamp at) {
        transactions.executeWithoutResult(status -> {
            MapSqlParameterSource params = new MapSqlParameterSource("roadmapId", roadmap).addValue("markedAt", at);
            namedJdbc.update(instance.insertSql(), params);
            namedJdbc.update(GraphSyncMarks.TOUCH_SQL, params);
        });
    }

    @Nested
    @DisplayName("recordFailure y pending")
    class Failures {

        @Test
        void countsTheAttemptAndKeepsTheLastError() {
            marks.mark(List.of(roadmapId));

            marks.recordFailure(roadmapId, "Neo4j no responde");
            marks.recordFailure(roadmapId, "sigue caído");

            assertThat(marks.of(roadmapId).orElseThrow().attempts()).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT last_error FROM graph_sync_pending WHERE roadmap_id = ?",
                    String.class, roadmapId)).isEqualTo("sigue caído");
        }

        @Test
        void cutsAnErrorLongerThanTheColumn() {
            marks.mark(List.of(roadmapId));

            marks.recordFailure(roadmapId, "x".repeat(800));

            assertThat(jdbc.queryForObject("SELECT last_error FROM graph_sync_pending WHERE roadmap_id = ?",
                    String.class, roadmapId)).hasSize(500);
        }

        @Test
        void listsThePendingMarksOldestFirst() {
            UUID older = twoUnits(graph, roadmaps, UUID.randomUUID()).roadmapId();
            jdbc.update("UPDATE graph_sync_pending SET marked_at = TIMESTAMP '2000-01-01 00:00:00' "
                    + "WHERE roadmap_id = ?", older);
            marks.mark(List.of(roadmapId));

            assertThat(marks.pending(1)).extracting(PendingMark::roadmapId).containsExactly(older);
        }
    }

    @Test
    @DisplayName("usa ON CONFLICT en Postgres y MERGE en H2")
    void picksTheInsertForEachDatabase() {
        assertThat(GraphSyncMarks.insertSqlFor("PostgreSQL")).contains("ON CONFLICT");
        assertThat(GraphSyncMarks.insertSqlFor("H2")).startsWith("MERGE INTO");
        assertThat(marks.insertSql()).startsWith("MERGE INTO");
    }
}
