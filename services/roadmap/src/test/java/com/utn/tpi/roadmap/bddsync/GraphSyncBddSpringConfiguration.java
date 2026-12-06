package com.utn.tpi.roadmap.bddsync;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Contexto Spring de los escenarios de la copia a Neo4j (HT-18, T-18.3): el
 * editor escribe en H2 y el proyector copia al Neo4j de Testcontainers. Vive en
 * su propio paquete porque prende {@code graph-sync}, un record inmutable que
 * cambiaría las otras suites. El respaldo programado queda casi quieto: los
 * escenarios lo corren a mano para no depender del reloj.
 */
@CucumberContextConfiguration
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:graph-sync-bdd;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.features.graph-sync.retry-delay-ms=3600000",
    "app.features.graph-sync.retry-initial-delay-ms=3600000",
    // H2 propia para que rebuild y reconcile no copien ni comparen roadmaps de otras suites.
    "spring.datasource.url=jdbc:h2:mem:roadmap-graphsync;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Import(GraphSyncBddSpringConfiguration.FixedDoubles.class)
class GraphSyncBddSpringConfiguration {

    @DynamicPropertySource
    static void neo4jProperties(DynamicPropertyRegistry registry) {
        GraphNeo4jContainer.register(registry);
    }

    /** Dobles sin red de los clientes que el editor consulta. */
    @TestConfiguration
    static class FixedDoubles {

        /**
         * Profesor dueño de cualquier cohorte, para editar por HTTP.
         * @return el doble de pertenencia
         */
        @Bean
        @Primary
        CohortOwnershipClient fixedOwnershipClient() {
            return new FixedOwnershipClient();
        }
    }
}
