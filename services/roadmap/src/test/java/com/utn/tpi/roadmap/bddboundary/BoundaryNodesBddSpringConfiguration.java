package com.utn.tpi.roadmap.bddboundary;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.EquipSummary;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.util.UUID;

/**
 * Contexto Spring de los escenarios del inicio y el fin (HU-64, T-64.1). Vive
 * fuera del paquete {@code bdd} porque prende {@code boundary-nodes}, un record
 * inmutable: en el contexto compartido cambiaría las unidades de las demás
 * suites, y Cucumber no admite dos {@code @CucumberContextConfiguration} en un
 * mismo glue.
 */
@CucumberContextConfiguration
@SpringBootTest(properties = {
    // H2 propia para aislar las suites BDD de nodos límite y validación de estructura.
    "spring.datasource.url=jdbc:h2:mem:roadmap-bddboundary;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Import(BoundaryNodesBddSpringConfiguration.FixedDoubles.class)
class BoundaryNodesBddSpringConfiguration {

    /** Vidas disponibles de todo alumno: el inicio y el fin no dependen de ellas. */
    private static final int LIVES = 3;

    /** Dobles sin red de los clientes que el editor y el progreso consultan. */
    @TestConfiguration
    static class FixedDoubles {

        /**
         * Profesor dueño de cualquier cohorte, para armar el roadmap por HTTP.
         * @return el doble de pertenencia
         */
        @Bean
        @Primary
        CohortOwnershipClient fixedOwnershipClient() {
            return new FixedOwnershipClient();
        }

        /**
         * Accounting con vidas libres para cualquier alumno.
         * @return el doble de inventario
         */
        @Bean
        @Primary
        InventoryClient fixedInventoryClient() {
            return new InventoryClient() {
                @Override
                public StudentLives fetchLives(UUID courseId, UUID studentId) {
                    return new StudentLives(courseId, studentId, LIVES, 0);
                }

                @Override
                public EquipSummary fetchEquipSummary(UUID courseId, UUID studentId) {
                    throw new UnsupportedOperationException("El inventario no participa del inicio y el fin");
                }

                @Override
                public void invalidateLives(UUID courseId, UUID studentId) {
                    // Doble fijo: no hay caché que invalidar.
                }
            };
        }
    }
}
