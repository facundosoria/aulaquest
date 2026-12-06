package com.utn.tpi.roadmap.bddgroups;

import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.inventory.EquipSummary;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedCourseSectionsClient;
import com.utn.tpi.roadmap.support.FixedCoursesMaterialClient;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.FixedParCatalogClient;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.util.UUID;

/**
 * Contexto Spring de los escenarios BDD por comisión (HU-44, T-44.6). Vive
 * fuera del paquete {@code bdd} a propósito: Cucumber escanea los subpaquetes
 * del glue, y una segunda {@code @CucumberContextConfiguration} ahí rompería
 * el resto de las suites. Este contexto prende {@code roadmap-by-group}, que es
 * un record inmutable y no se puede activar por escenario; las comisiones y las
 * restricciones de Courses son los dobles en memoria del perfil de test.
 */
@CucumberContextConfiguration
@SpringBootTest
@Import(GroupAccessBddSpringConfiguration.FixedDoubles.class)
class GroupAccessBddSpringConfiguration {

    /** Vidas disponibles de todo alumno: el gate por comisión no depende de ellas. */
    private static final int LIVES = 3;

    /** Dobles sin red de los clientes que el gate y el recorrido consultan. */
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
         * Motor que reconoce todo desafío como publicado.
         * @return el doble del catálogo del Motor
         */
        @Bean
        @Primary
        MotorCatalogClient fixedMotorCatalogClient() {
            return new FixedMotorCatalogClient();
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
                    throw new UnsupportedOperationException("El inventario no participa del gate por comisión");
                }

                @Override
                public void invalidateLives(UUID courseId, UUID studentId) {
                    // Doble fijo: no hay caché que invalidar.
                }
            };
        }

        /**
         * Parámetros de Backoffice fijos.
         * @return el doble del catálogo PAR
         */
        @Bean
        @Primary
        ParCatalogClient fixedParCatalogClient() {
            return new FixedParCatalogClient();
        }

        /**
         * Secciones de Courses fijas.
         * @return el doble del catálogo de secciones
         */
        @Bean
        @Primary
        CourseSectionsClient fixedCourseSectionsClient() {
            return new FixedCourseSectionsClient();
        }

        /**
         * Material de Courses fijo.
         * @return el doble del material
         */
        @Bean
        @Primary
        CoursesMaterialClient fixedCoursesMaterialClient() {
            return new FixedCoursesMaterialClient();
        }
    }
}
