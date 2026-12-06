package com.utn.tpi.roadmap.bddread;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.graph.sync.GraphSyncSchedulingConfig;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.task.TaskExecutor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Contexto Spring de los escenarios de la lectura desde Neo4j (HT-18,
 * T-18.6): la copia y la lectura siempre activas, y sin copias inmediatas para
 * que cada escenario decida cuándo se copia.
 */
@CucumberContextConfiguration
@SpringBootTest(properties = {
    "app.features.graph-sync.retry-delay-ms=3600000",
    "app.features.graph-sync.retry-initial-delay-ms=3600000",
    "app.features.graph-sync.reconcile-delay-ms=3600000"
})
@Import(GraphReadBddSpringConfiguration.FixedDoubles.class)
class GraphReadBddSpringConfiguration {

    /** Copias inmediatas apagadas: el escenario copia con «los cambios ya copiados». */
    @MockitoBean(name = GraphSyncSchedulingConfig.EXECUTOR)
    private TaskExecutor immediateCopies;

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
