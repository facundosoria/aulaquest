package com.utn.tpi.roadmap.bddgraphview;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * Contexto Spring de los escenarios del grafo (HT-18, T-18.5). Vive fuera del
 * paquete {@code bdd} porque ese contexto prende {@code roadmap-by-group}: la
 * consulta del alumno llamaría a Courses por sus comisiones, que ahí no tiene
 * doble. Cucumber no admite dos {@code @CucumberContextConfiguration} en un glue.
 */
@CucumberContextConfiguration
@SpringBootTest
@Import(GraphViewBddSpringConfiguration.FixedDoubles.class)
class GraphViewBddSpringConfiguration {

    /** Dobles sin red de los clientes que consulta el editor. */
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
    }
}
