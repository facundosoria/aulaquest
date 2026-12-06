package com.utn.tpi.roadmap.graph.config;

import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.graph.repositories.GraphNodeRepository;
import com.utn.tpi.roadmap.graph.repositories.GraphSectionRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.neo4j.health.Neo4jHealthIndicator;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.neo4j.core.transaction.Neo4jTransactionManager;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-16.3: JPA y Neo4j conviven en el mismo contexto sin pisarse las
 * transacciones. No necesita un Neo4j levantado: el driver no se conecta
 * hasta la primera consulta, y estos casos solo miran el cableado.
 */
@SpringBootTest
class GraphPersistenceConfigTest {

    @Autowired
    private ApplicationContext context;

    /** Qué administrador de transacciones toma cada store. */
    @Nested
    class TransactionManagers {

        /** El @Transactional sin calificar del código existente sigue siendo de JPA. */
        @Test
        void thePrimaryManagerIsJpa() {
            assertInstanceOf(JpaTransactionManager.class, context.getBean(PlatformTransactionManager.class));
        }

        /** El de Neo4j existe con su nombre, para los repositorios del módulo graph. */
        @Test
        void neo4jHasItsOwnManager() {
            Object manager = context.getBean(GraphPersistenceConfig.NEO4J_TRANSACTION_MANAGER);

            assertInstanceOf(Neo4jTransactionManager.class, manager);
        }

        /** Son exactamente dos: uno por store, sin el duplicado que crearía Boot. */
        @Test
        void thereIsOneManagerPerStore() {
            assertEquals(2, context.getBeansOfType(PlatformTransactionManager.class).size());
        }

        /** Una escritura de JPA dentro de una transacción del principal se confirma igual que antes. */
        @Test
        void jpaWritesStillCommitWithThePrimaryManager(@Autowired RoadmapRepository roadmaps) {
            TransactionTemplate tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            UUID course = UUID.randomUUID();

            RoadmapEntity saved = tx.execute(status -> {
                RoadmapEntity roadmap = new RoadmapEntity();
                roadmap.setCourseCohortId(course);
                roadmap.setPrimary(true);
                return roadmaps.save(roadmap);
            });

            assertTrue(roadmaps.findById(saved.getId()).isPresent());
        }
    }

    /** Qué repositorios registra cada store. */
    @Nested
    class Repositories {

        /** Los repositorios del módulo graph quedan registrados. */
        @Test
        void graphRepositoriesAreRegistered() {
            assertEquals(1, context.getBeansOfType(GraphSectionRepository.class).size());
            assertEquals(1, context.getBeansOfType(GraphNodeRepository.class).size());
        }

        /** Los de JPA no se duplican en Neo4j por estar los dos módulos de Spring Data. */
        @Test
        void jpaRepositoriesStayJpaOnly() {
            assertEquals(1, context.getBeansOfType(RoadmapRepository.class).size());
        }
    }

    /** La salud de Neo4j no entra en la del micro hasta T-16.2. */
    @Test
    void neo4jHealthIsOffByDefault() {
        assertTrue(context.getBeansOfType(Neo4jHealthIndicator.class).isEmpty());
    }
}
