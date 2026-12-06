package ar.edu.utn.frc.tup.p4.reporting.configs.names;

import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.configs.T01ClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01UsersClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.DirectoryExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.NoOpExportNameResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Binding tests of the export names configuration (#254): the flag chooses between
 * the neutral labels and the real lookup, a missing service client fails the startup
 * naming the property, and invalid settings never start.
 */
@Tag("unit")
@DisplayName("ExportNamesClientConfig")
class ExportNamesClientConfigTest {

    private static final String ENABLED = ExportNamesClientConfig.ENABLED_PROPERTY + "=true";
    private static final String CLIENT_ID = "app.integration.service-client.client-id=backoffice-service";
    private static final String CLIENT_SECRET = "app.integration.service-client.client-secret=test-secret";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(CourseOrganizationRepository.class, () -> mock(CourseOrganizationRepository.class))
            .withUserConfiguration(ManagedRestClientBuilders.class, T01ClientConfig.class, ServiceTokenConfig.class,
                    T02ClientConfig.class, ExportNamesClientConfig.class, NoOpExportNameResolver.class,
                    DirectoryExportNameResolver.class);

    @Test
    @DisplayName("Without the flag there are no clients and the neutral resolver answers")
    void context_flagMissing_keepsTheNeutralResolver() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(ExportNameClients.class);
            assertThat(context).doesNotHaveBean(DirectoryExportNameResolver.class);
            assertThat(context.getBean(ExportNameResolver.class)).isInstanceOf(NoOpExportNameResolver.class);
        });
    }

    @Test
    @DisplayName("With the flag on and a provisioned service client the real lookup is the one injected")
    void context_flagOnWithServiceClient_injectsTheDirectoryResolver() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, CLIENT_ID, CLIENT_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(ExportNameClients.class);
            assertThat(context.getBean(ExportNameResolver.class)).isInstanceOf(DirectoryExportNameResolver.class);
        });
    }

    @Test
    @DisplayName("With the flag on but no service secret the startup fails naming the property")
    void context_flagOnWithoutSecret_failsStartup() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, CLIENT_ID);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .rootCause().hasMessageContaining("app.integration.service-client.client-id")
                    .hasMessageContaining(ExportNamesClientConfig.ENABLED_PROPERTY);
        });
    }

    @Test
    @DisplayName("Without settings the lookup asks Users for by-ids in batches of 200 and Courses for the cohort")
    void properties_noSettings_useTheContractDefaults() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            ExportNamesProperties properties = context.getBean(ExportNamesProperties.class);
            assertThat(properties.getUsersDirectoryScope()).isEqualTo("users.directory.by-ids");
            assertThat(properties.getUsersDirectoryPath()).isEqualTo("/by-ids");
            assertThat(properties.getUsersBatchSize()).isEqualTo(200);
            assertThat(properties.getCohortScope()).isEqualTo("course.cohorts.read");
            assertThat(properties.getCohortPath()).isEqualTo("/course-cohorts/{courseCohortId}");
            // Where Users lives, its audience and the timeouts are the shared T01 settings
            T01UsersClientProperties users = context.getBean(T01UsersClientProperties.class);
            assertThat(users.getBasePath()).isEqualTo("/api/users");
            assertThat(users.getAudience()).isEqualTo("users-service");
            assertThat(users.getConnectTimeoutMs()).isEqualTo(2_000L);
            assertThat(users.getReadTimeoutMs()).isEqualTo(3_000L);
        });
    }

    @Test
    @DisplayName("A batch larger than the 200 ids Users accepts never starts")
    void properties_batchOverTheUsersLimit_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues(
                "app.integration.export-names.users-batch-size=201");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }
}
