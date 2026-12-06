package ar.edu.utn.frc.tup.p4.reporting.configs.t02;

import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.configs.T01ClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNameClients;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNamesClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.services.CourseOrganizationVerifier;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.CohortCourseOrganizationVerifier;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.UnverifiedCourseOrganizationVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding tests of the course verification of the organization summary: it
 * is its own wiring, independent of reporting.export.names-enabled.
 */
@Tag("unit")
@DisplayName("CourseVerificationConfig")
class CourseVerificationConfigTest {

    private static final String MODE = "reporting.organization-summary.course-verification=";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withUserConfiguration(ManagedRestClientBuilders.class, T01ClientConfig.class, ServiceTokenConfig.class,
                    T02ClientConfig.class, ExportNamesClientConfig.class, CourseVerificationConfig.class)
            .withPropertyValues("reporting.export.names-enabled=false");

    @Test
    @DisplayName("By default it enforces, with the names flag off and no names clients")
    void context_defaultMode_enforcesWithoutTheNamesFlag() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(ExportNameClients.class);
            assertThat(context).hasSingleBean(CourseOrganizationVerifier.class);
            assertThat(context.getBean(CourseOrganizationVerifier.class))
                    .isInstanceOf(CohortCourseOrganizationVerifier.class);
        });
    }

    @Test
    @DisplayName("Enforce without a service secret still starts: each check fails closed with 503")
    void context_enforceWithoutSecret_starts() {
        // GIVEN / WHEN
        runner.withPropertyValues(MODE + "enforce").run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CourseOrganizationVerifier.class))
                    .isInstanceOf(CohortCourseOrganizationVerifier.class);
        });
    }

    @Test
    @DisplayName("Mode off wires the verifier that never calls Courses")
    void context_modeOff_wiresTheUnverifiedVerifier() {
        // GIVEN / WHEN
        runner.withPropertyValues(MODE + "off").run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(CourseOrganizationVerifier.class);
            assertThat(context.getBean(CourseOrganizationVerifier.class))
                    .isInstanceOf(UnverifiedCourseOrganizationVerifier.class);
        });
    }

    @Test
    @DisplayName("An unknown mode never starts")
    void context_unknownMode_failsStartup() {
        // GIVEN / WHEN
        runner.withPropertyValues(MODE + "maybe").run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }
}
