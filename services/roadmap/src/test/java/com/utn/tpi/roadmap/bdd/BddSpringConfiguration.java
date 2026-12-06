package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryProperties;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedCourseSectionsClient;
import com.utn.tpi.roadmap.support.FixedCoursesMaterialClient;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.FixedParCatalogClient;
import com.utn.tpi.roadmap.support.InventoryHttpScenario;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * Arranque de Spring para los escenarios Cucumber (HU-05 T-05.3, HU-01 T-01.6).
 * Mismo contexto que el resto de la suite: H2 con las migraciones reales.
 */
@CucumberContextConfiguration
@SpringBootTest
@Import(BddSpringConfiguration.FixedDoubles.class)
class BddSpringConfiguration {

    /**
     * Dobles fijos de los clientes externos: los pasos Cucumber no procesan
     * {@code @MockitoBean} y los reales (pendientes) bloquearían al editor.
     * Cada escenario fija el comportamiento que necesita en su {@code @Before}
     * o en el Dado correspondiente.
     */
    @TestConfiguration
    static class FixedDoubles {

        /**
         * Pertenencia mutable por escenario.
         * @return doble de dueño de cohorte
         */
        @Bean
        @Primary
        CohortOwnershipClient fixedOwnershipClient() {
            return new FixedOwnershipClient();
        }

        /**
         * Catálogo mutable por escenario.
         * @return doble del catálogo del Motor
         */
        @Bean
        @Primary
        MotorCatalogClient fixedMotorCatalogClient() {
            return new FixedMotorCatalogClient();
        }

        /**
         * Informa que los intentos comunes aún arriesgan vida en escenarios BDD.
         * @return cliente Motor de stakes sin llamadas de red
         */
        @Bean
        @Primary
        MotorAttemptStakesClient fixedMotorAttemptStakesClient() {
            return new MotorAttemptStakesClient() {
                @Override
                public java.util.List<Boolean> lifeAtStake(java.util.UUID courseCohortId,
                                                           java.util.UUID studentId,
                                                           java.util.List<StakeQuery> challenges) {
                    return java.util.Collections.nCopies(challenges.size(), true);
                }

                @Override
                public java.util.List<Boolean> lifeAtStakeInBatch(java.util.UUID courseCohortId,
                                                                  java.util.UUID studentId,
                                                                  java.util.List<StakeQuery> challenges) {
                    return java.util.Collections.nCopies(challenges.size(), true);
                }
            };
        }

        /**
         * Accounting guionado por escenario (T-09.5): el bean es el cliente
         * HTTP real; los pasos programan vidas, saldo e ítems sin red.
         * @param properties configuración externa del cliente
         * @return escenario de inventario del contexto BDD
         */
        @Bean
        InventoryHttpScenario inventoryHttpScenario(InventoryProperties properties) {
            return new InventoryHttpScenario(properties);
        }

        /**
         * Cliente de Inventario que usan los servicios en los escenarios:
         * el real, servido por el escenario guionado.
         * @param scenario Accounting guionado del escenario
         * @return cliente de disponibilidad de vidas e inventario
         */
        @Bean
        @Primary
        InventoryClient scenarioInventoryClient(InventoryHttpScenario scenario) {
            return scenario.client();
        }

        /**
         * Curva PAR-09 mutable para los escenarios de nivel (HU-38).
         * @return doble de los parámetros de Backoffice
         */
        @Bean
        @Primary
        ParCatalogClient fixedParCatalogClient() {
            return new FixedParCatalogClient();
        }

        /**
         * Secciones de Courses mutables para los escenarios de sincronización (HU-36).
         * @return doble del listado de secciones
         */
        @Bean
        @Primary
        CourseSectionsClient fixedCourseSectionsClient() {
            return new FixedCourseSectionsClient();
        }

        /**
         * Material de Courses mutable para los escenarios de HU-46.
         * @return doble del lote de material
         */
        @Bean
        @Primary
        CoursesMaterialClient fixedCoursesMaterialClient() {
            return new FixedCoursesMaterialClient();
        }
    }
}
