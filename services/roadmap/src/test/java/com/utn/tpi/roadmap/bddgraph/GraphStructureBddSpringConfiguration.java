package com.utn.tpi.roadmap.bddgraph;

import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Contexto Spring de los escenarios BDD de la estructura en Neo4j (HT-16,
 * T-16.3), apuntado al Neo4j de Testcontainers. Vive fuera del paquete
 * {@code bdd} porque Cucumber escanea los subpaquetes del glue y una segunda
 * {@code @CucumberContextConfiguration} ahí rompería el resto de las suites.
 */
@CucumberContextConfiguration
@SpringBootTest
class GraphStructureBddSpringConfiguration {

    @DynamicPropertySource
    static void neo4jProperties(DynamicPropertyRegistry registry) {
        GraphNeo4jContainer.register(registry);
    }
}
