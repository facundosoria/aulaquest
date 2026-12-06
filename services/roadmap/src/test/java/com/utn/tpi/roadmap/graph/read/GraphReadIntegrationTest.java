package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.GraphSyncSchedulingConfig;
import com.utn.tpi.roadmap.graph.sync.GraphSyncTrigger;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import com.utn.tpi.roadmap.support.TypedRelationFixtures.TwoUnits;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relation;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * T-18.6 de punta a punta con la lectura siempre activa: se lee de Neo4j de
 * verdad, una edición se ve enseguida aunque la copia no haya salido y
 * Neo4j caído o vacío nunca le llega al usuario. Sin Docker, se salta.
 */
@SpringBootTest(properties = {
    "app.graph.resilience.timeout=30s",
    "app.features.graph-sync.retry-delay-ms=3600000",
    "app.features.graph-sync.retry-initial-delay-ms=3600000",
    "app.features.graph-sync.reconcile-delay-ms=3600000"
})
@DisplayName("Lectura desde Neo4j")
class GraphReadIntegrationTest {

    @Autowired
    private GraphService graph;

    @Autowired
    private TypedRelationService relations;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private RoadmapResolver resolver;

    @Autowired
    private GraphSyncTrigger trigger;

    @Autowired
    private GraphSyncMarks marks;

    @Autowired
    private Neo4jClient neo4j;

    /** Sin copias inmediatas: cada test decide cuándo se copia. */
    @MockitoBean(name = GraphSyncSchedulingConfig.EXECUTOR)
    private TaskExecutor immediateCopies;

    /** Lectura real de Neo4j, que un test hace fallar. */
    @MockitoSpyBean
    private Neo4jStructureLoader loader;

    private TwoUnits roadmap;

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
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
        relations.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to"));
        trigger.syncNow(roadmap.roadmapId());
    }

    @AfterEach
    void restoreRequest() {
        RequestContextHolder.setRequestAttributes(previousRequest);
    }

    private RoadmapResponse read() {
        return graph.getRoadmap(resolver.ofRoadmap(roadmap.roadmapId()));
    }

    private NodeResponse loopsIn(RoadmapResponse response) {
        return response.sections().stream().flatMap(section -> section.nodes().stream())
                .filter(node -> node.id().equals(roadmap.loops())).findFirst().orElseThrow();
    }

    private void removeOnlyInNeo4j(UUID nodeId) {
        neo4j.query("MATCH (n:Node {id: $id}) DETACH DELETE n").bind(nodeId.toString()).to("id").run();
    }

    @Nested
    @DisplayName("se lee de Neo4j")
    class FromNeo4j {

        @Test
        void aTopicRemovedOnlyInNeo4jIsNoLongerListed() {
            assertThat(marks.of(roadmap.roadmapId())).isEmpty();
            removeOnlyInNeo4j(roadmap.loops());

            assertThat(read().sections().get(0).nodes()).extracting(NodeResponse::id)
                    .contains(roadmap.variables())
                    .doesNotContain(roadmap.loops());
        }

        @Test
        void aRelationRemovedOnlyInNeo4jIsNoLongerListed() {
            neo4j.query("MATCH ()-[relation:RELATED_TO]->() DELETE relation").run();

            assertThat(relations.list(roadmap.roadmapId())).isEmpty();
        }
    }

    @Nested
    @DisplayName("lo recién escrito")
    class ReadYourWrites {

        @Test
        void anEditIsSeenRightAwayBeforeTheCopy() {
            graph.updateAvailability(roadmap.loops(), false);

            assertThat(marks.of(roadmap.roadmapId())).isPresent();
            assertThat(loopsIn(read()).available()).isFalse();
            assertThat(neo4j.query("MATCH (n:Node {id: $id}) RETURN n.available")
                    .bind(roadmap.loops().toString()).to("id").fetchAs(Boolean.class).one()).contains(true);
        }

        @Test
        void afterTheCopyTheEditIsReadFromNeo4j() {
            graph.updateAvailability(roadmap.loops(), false);
            trigger.syncNow(roadmap.roadmapId());
            removeOnlyInNeo4j(roadmap.variables());

            RoadmapResponse response = read();

            assertThat(loopsIn(response).available()).isFalse();
            assertThat(response.sections().get(0).nodes()).extracting(NodeResponse::id)
                    .doesNotContain(roadmap.variables());
        }
    }

    @Nested
    @DisplayName("se lee de Postgres")
    class FromPostgres {

        @Test
        void whenNeo4jFailsTheUserStillGetsTheRoadmap() {
            doThrow(new IllegalStateException("Neo4j no responde")).when(loader).load(any());

            assertThat(read().sections().get(0).nodes()).extracting(NodeResponse::id)
                    .contains(roadmap.variables(), roadmap.loops());
            assertThat(relations.list(roadmap.roadmapId())).hasSize(1);
        }

        @Test
        void aRoadmapThatWasNeverCopiedIsReadFromPostgres() {
            GraphNeo4jContainer.emptyGraph(neo4j);

            assertThat(read().sections()).hasSize(2);
            assertThat(relations.hiddenTypes(roadmap.roadmapId()).hiddenTypes()).isEmpty();
        }

        // Ninguna edición vive sólo en Neo4j: aunque se pierda todo lo
        // copiado (o se apague la lectura), Postgres tiene cada cambio.
        @Test
        void losingNeo4jLosesNoEdit() {
            graph.updateAvailability(roadmap.loops(), false);
            trigger.syncNow(roadmap.roadmapId());
            GraphNeo4jContainer.emptyGraph(neo4j);

            assertThat(loopsIn(read()).available()).isFalse();
            assertThat(relations.list(roadmap.roadmapId())).hasSize(1);
        }
    }
}
