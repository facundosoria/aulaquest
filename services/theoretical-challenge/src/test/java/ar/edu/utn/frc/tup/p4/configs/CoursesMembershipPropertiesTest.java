package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU23 (#4809): el path, la audiencia y el scope de la consulta de pertenencia son los del contrato de
 * Cursos, y una configuracion invalida frena el arranque nombrando la propiedad.
 */
class CoursesMembershipPropertiesTest {

    /** Solo el binding de las properties, sin el resto de la aplicacion. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CoursesMembershipProperties.class)
    static class Binding {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class)
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    @DisplayName("HU23 #4809: application.properties apunta al endpoint de pertenencia de Cursos con su scope y audiencia")
    void applicationPropertiesFollowTheCoursesContract() {
        runner.run(context -> {
            final CoursesMembershipProperties properties = context.getBean(CoursesMembershipProperties.class);
            assertEquals("/api/course/course-cohorts/{cohortId}/membership", properties.path());
            assertEquals(new ServiceTokenGrant("course-service", "course.enrollment.read"), properties.grant());
        });
    }

    @ParameterizedTest(name = "{0}={1} no arranca")
    @CsvSource({
        "path, /api/course/course-cohorts/membership",
        "path, api/course/course-cohorts/{cohortId}/membership",
        "audience, ' '",
        "scope, ' '"
    })
    @DisplayName("HU23 #4809: un valor invalido frena el arranque nombrando la propiedad")
    void invalidValueStopsTheStartup(final String property, final String value) {
        runner.withPropertyValues("app.clients.courses.membership." + property + "=" + value)
                .run(context -> {
                    final Throwable failure = context.getStartupFailure();
                    assertNotNull(failure);
                    Throwable cause = failure;
                    while (cause.getCause() != null) {
                        cause = cause.getCause();
                    }
                    assertTrue(cause.getMessage().contains("app.clients.courses.membership." + property),
                            cause.getMessage());
                });
    }
}
