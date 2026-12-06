package com.utn.tpi.roadmap.bddrulecache;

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
 * Contexto Spring de los escenarios de la caché de reglas (HT-18, T-18.4).
 * Vive fuera del paquete {@code bdd} porque usa la caché, y Cucumber no admite
 * dos {@code @CucumberContextConfiguration} en un glue.
 */
@CucumberContextConfiguration
@SpringBootTest
@Import(RuleCacheBddSpringConfiguration.FixedDoubles.class)
class RuleCacheBddSpringConfiguration {

    /** Vidas disponibles de todo alumno: la caché no depende de ellas. */
    private static final int LIVES = 3;

    /** Dobles sin red de los clientes que consultan el editor y el avance. */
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
                    throw new UnsupportedOperationException("El inventario no participa de la caché de reglas");
                }

                @Override
                public void invalidateLives(UUID courseId, UUID studentId) {
                    // Doble fijo: no hay caché que invalidar.
                }
            };
        }
    }
}
