package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.graph.sync.GraphSyncSchedulingConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Contexto base compartido para los tests del módulo graph que corren contra
 * un Neo4j real de Testcontainers. Al heredar esta clase, comparten la misma
 * definición de contexto de Spring Boot evitando recargar el contexto por cada
 * suite.
 *
 * <p>La copia inmediata a Neo4j queda apagada (ejecutor mockeado): cada
 * escritura por los servicios encola una copia en el hilo {@code graph-sync-},
 * que corría a la vez que el {@code projector.project(...)} del test (deadlocks,
 * relaciones duplicadas) o escribía después del {@link #emptyGraph()} del caso
 * siguiente. Estos tests proyectan a mano; la copia inmediata se prueba en
 * {@code GraphSyncTriggerTest} y en la suite BDD de sincronización.</p>
 */
@SpringBootTest
public abstract class Neo4jSpringTest {

    /** Cliente de Neo4j para consultas Cypher directas. */
    @Autowired
    protected Neo4jClient neo4j;

    /** Copias inmediatas apagadas: el test decide cuándo proyectar. */
    @MockitoBean(name = GraphSyncSchedulingConfig.EXECUTOR)
    protected TaskExecutor immediateCopies;

    @DynamicPropertySource
    static void neo4jProperties(DynamicPropertyRegistry registry) {
        GraphNeo4jContainer.register(registry);
    }

    @BeforeAll
    static void requireDocker() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
    }

    @BeforeEach
    void emptyGraph() {
        GraphNeo4jContainer.emptyGraph(neo4j);
    }
}
