package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.summary.Notification;
import org.neo4j.driver.summary.ResultSummary;
import org.testcontainers.neo4j.Neo4jContainer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Neo4j warns (01N52) when a query names a property key that is not in the
 * database. The label of a link is optional, so a graph where no link ever
 * had one must still be readable without that warning.
 */
@DisplayName("Lectura de aristas sin la propiedad opcional label")
class Neo4jStructureLoaderWarningTest {

    private static final String ADMIN_PASSWORD = "demo-fxevCBrq9W-warning-test";

    private static final String UNKNOWN_PROPERTY_KEY = "Neo.ClientNotification.Statement.UnknownPropertyKeyWarning";

    private static Neo4jContainer neo4j;

    private static Driver driver;

    @BeforeAll
    static void startNeo4j() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
        neo4j = new Neo4jContainer(GraphNeo4jContainer.IMAGE).withAdminPassword(ADMIN_PASSWORD);
        neo4j.start();
        driver = GraphDatabase.driver(neo4j.getBoltUrl(), AuthTokens.basic("neo4j", ADMIN_PASSWORD));
    }

    @AfterAll
    static void stopNeo4j() {
        if (driver != null) {
            driver.close();
        }
        if (neo4j != null) {
            neo4j.stop();
        }
    }

    @Test
    @DisplayName("no emite el warning de Neo4j y conserva el label nulo")
    void readsTheOptionalLabelWithoutTheUnknownPropertyWarning() {
        String roadmapId = UUID.randomUUID().toString();
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("id", roadmapId);
        parameters.put("roadmap", roadmapId);
        parameters.put("cohort", UUID.randomUUID().toString());
        parameters.put("section", UUID.randomUUID().toString());
        parameters.put("node", UUID.randomUUID().toString());
        parameters.put("target", UUID.randomUUID().toString());
        parameters.put("link", UUID.randomUUID().toString());

        List<Record> links = new ArrayList<>();
        ResultSummary summary;
        try (Session session = driver.session()) {
            // Keep deletedAt known to Neo4j while the linked nodes remain active.
            session.run("CREATE (:Node {deletedAt: datetime()})").consume();
            session.run("""
                    CREATE (roadmap:Roadmap {id: $roadmap, courseCohortId: $cohort, archived: false})
                    CREATE (section:Section {id: $section, deletedAt: null})
                    CREATE (node:Node {id: $node, deletedAt: null})
                    CREATE (target:Node {id: $target, deletedAt: null})
                    CREATE (roadmap)-[:HAS_SECTION]->(section)
                    CREATE (section)-[:HAS_NODE]->(node)
                    CREATE (node)-[:RECOMMENDS {
                        id: $link, visible: true, createdAt: datetime()
                    }]->(target)
                    """, parameters).consume();

            Result result = session.run(Neo4jStructureLoader.LINKS, parameters);
            while (result.hasNext()) {
                links.add(result.next());
            }
            summary = result.consume();
        }

        assertThat(links).singleElement().satisfies(link -> {
            assertThat(link.get("label").isNull()).isTrue();
            assertThat(link.get("visible").asBoolean()).isTrue();
        });
        assertThat(summary.notifications())
                .extracting(Notification::code)
                .doesNotContain(UNKNOWN_PROPERTY_KEY);
    }
}
