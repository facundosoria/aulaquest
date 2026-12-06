package com.utn.tpi.roadmap.graph.config;

import com.utn.tpi.roadmap.graph.repositories.GraphSectionRepository;
import jakarta.persistence.EntityManagerFactory;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.neo4j.core.DatabaseSelectionProvider;
import org.springframework.data.neo4j.core.transaction.Neo4jTransactionManager;
import org.springframework.data.neo4j.repository.config.EnableNeo4jRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;

/**
 * Convivencia de JPA (estado del alumno) y Neo4j (estructura, DEC-016).
 */
@Configuration(proxyBeanMethods = false)
@EnableNeo4jRepositories(
        basePackageClasses = GraphSectionRepository.class,
        transactionManagerRef = GraphPersistenceConfig.NEO4J_TRANSACTION_MANAGER)
public class GraphPersistenceConfig {

    // Spring Boot declara un transactionManager por store con
    // @ConditionalOnMissingBean: gana el primero que se registra y el otro
    // queda sin transacciones propias. Hoy gana JPA, así que los repositorios
    // de Neo4j usarían el de JPA. Por eso se declaran los dos:
    // - "transactionManager" (JPA) sigue siendo el principal: lo toma todo
    //   @Transactional sin calificar del código existente.
    // - "neo4jTransactionManager" lo usan los repositorios del módulo graph y
    //   los servicios que escriban en Neo4j.

    /** Nombre del administrador de transacciones de Neo4j. */
    public static final String NEO4J_TRANSACTION_MANAGER = "neo4jTransactionManager";

    /**
     * Transacciones de JPA: el principal, igual que el que crearía Boot.
     *
     * @param entityManagerFactory fábrica de JPA de Postgres
     * @param customizers personalizaciones de spring.transaction.*
     * @return el administrador de transacciones de JPA
     */
    @Bean(name = "transactionManager")
    @Primary
    public JpaTransactionManager transactionManager(EntityManagerFactory entityManagerFactory,
                                                    ObjectProvider<TransactionManagerCustomizers> customizers) {
        JpaTransactionManager manager = new JpaTransactionManager(entityManagerFactory);
        customizers.ifAvailable(c -> c.customize(manager));
        return manager;
    }

    /**
     * Transacciones de Neo4j para el módulo graph.
     *
     * @param driver driver de Neo4j (spring.neo4j.*)
     * @param databaseSelection base de Neo4j a la que apuntan las sesiones
     * @param customizers personalizaciones de spring.transaction.*
     * @return el administrador de transacciones de Neo4j
     */
    @Bean(name = NEO4J_TRANSACTION_MANAGER)
    public Neo4jTransactionManager neo4jTransactionManager(Driver driver,
                                                           DatabaseSelectionProvider databaseSelection,
                                                           ObjectProvider<TransactionManagerCustomizers> customizers) {
        Neo4jTransactionManager manager = Neo4jTransactionManager.with(driver)
                .withDatabaseSelectionProvider(databaseSelection)
                .build();
        customizers.ifAvailable(c -> c.customize(manager));
        return manager;
    }
}
