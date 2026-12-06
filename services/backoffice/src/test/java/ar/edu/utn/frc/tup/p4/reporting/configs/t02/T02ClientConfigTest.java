package ar.edu.utn.frc.tup.p4.reporting.configs.t02;

import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.configs.T01ClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.impl.FailClosedTeacherMembershipAdapter;
import ar.edu.utn.frc.tup.p4.reporting.services.access.impl.T02TeacherMembershipAdapter;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.CohortLivesConfigPort;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl.GlobalCohortLivesConfigAdapter;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl.GlobalLivesConfigReader;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl.T02CohortLivesConfigAdapter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Binding tests of the T02 membership configuration: the flag chooses between the
 * fail-closed adapter and the real one, a missing service client fails the startup
 * naming the property, and invalid settings never start.
 */
@Tag("unit")
@DisplayName("T02ClientConfig")
class T02ClientConfigTest {

    private static final String ENABLED = "reporting.access.t02-membership-enabled=true";
    private static final String CLIENT_ID = "app.integration.service-client.client-id=backoffice-service";
    private static final String CLIENT_SECRET = "app.integration.service-client.client-secret=test-secret";
    private static final String COURSE_CONFIG_ENABLED = "reporting.access.t02-course-config-enabled=true";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withUserConfiguration(ManagedRestClientBuilders.class, T01ClientConfig.class, ServiceTokenConfig.class,
                    T02ClientConfig.class, FailClosedTeacherMembershipAdapter.class, T02TeacherMembershipAdapter.class)
            .withBean(GlobalParameterService.class, () -> mock(GlobalParameterService.class))
            .withUserConfiguration(GlobalLivesConfigReader.class, GlobalCohortLivesConfigAdapter.class,
                    T02CohortLivesConfigAdapter.class);

    @Test
    @DisplayName("Without the flag there is no T02 RestClient and the fail-closed adapter answers")
    void context_flagMissing_keepsFailClosedAdapterAndNoT02Client() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(T02ClientConfig.T02_REST_CLIENT);
            assertThat(context).hasSingleBean(TeacherMembershipPort.class);
            assertThat(context.getBean(TeacherMembershipPort.class)).isInstanceOf(FailClosedTeacherMembershipAdapter.class);
        });
    }

    @Test
    @DisplayName("With the flag on and a provisioned service client the T02 adapter replaces the fail-closed one")
    void context_flagOnWithServiceClient_createsT02ClientAndAdapter() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, CLIENT_ID, CLIENT_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean(T02ClientConfig.T02_REST_CLIENT);
            assertThat(context).hasSingleBean(TeacherMembershipPort.class);
            assertThat(context.getBean(TeacherMembershipPort.class)).isInstanceOf(T02TeacherMembershipAdapter.class);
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
                    .rootCause().hasMessageContaining("app.integration.service-client.client-id");
        });
    }

    @Test
    @DisplayName("Without settings the client points at course-service with the membership scope")
    void properties_noSettings_useTheCourseServiceDefaults() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            T02ClientProperties properties = context.getBean(T02ClientProperties.class);
            assertThat(properties.getBasePath()).isEqualTo("/api/course");
            assertThat(properties.getAudience()).isEqualTo("course-service");
            assertThat(properties.getMembershipScope()).isEqualTo("course.teaching-membership.read");
            assertThat(properties.getTeacherRoles()).containsExactly("GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY");
            assertThat(properties.getConnectTimeoutMs()).isEqualTo(2_000L);
            assertThat(properties.getReadTimeoutMs()).isEqualTo(2_500L);
            assertThat(properties.getMaxReadAttempts()).isEqualTo(2);
            assertThat(properties.getRetryBackoffMs()).isEqualTo(200L);
        });
    }

    @Test
    @DisplayName("The teacher roles are read from a comma separated list")
    void properties_teacherRolesList_areBound() {
        // GIVEN
        ApplicationContextRunner custom = runner.withPropertyValues("app.integration.t02.teacher-roles=PROFESSOR,GESTOR");

        // WHEN
        custom.run(context -> {
            // THEN
            List<String> roles = context.getBean(T02ClientProperties.class).getTeacherRoles();
            assertThat(roles).containsExactly("PROFESSOR", "GESTOR");
        });
    }

    @Test
    @DisplayName("A blank membership scope fails the startup")
    void properties_blankMembershipScope_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("app.integration.t02.membership-scope=");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }

    @Test
    @DisplayName("Zero read attempts fails the startup")
    void properties_zeroReadAttempts_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("app.integration.t02.max-read-attempts=0");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }

    @Test
    @DisplayName("A negative retry pause fails the startup")
    void properties_negativeRetryBackoff_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("app.integration.t02.retry-backoff-ms=-1");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }

    @Test
    @DisplayName("A zero read timeout fails the startup")
    void properties_zeroReadTimeout_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("app.integration.t02.read-timeout-ms=0");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }

    @Test
    @DisplayName("An empty list of teacher roles fails the startup")
    void properties_emptyTeacherRoles_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("app.integration.t02.teacher-roles=");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }

    @Test
    @DisplayName("Without the course config flag there is no T02 configuration client and the global adapter answers")
    void context_courseConfigFlagMissing_keepsGlobalAdapterAndNoClient() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(T02ClientConfig.T02_COURSE_CONFIG_REST_CLIENT);
            assertThat(context).hasSingleBean(CohortLivesConfigPort.class);
            assertThat(context.getBean(CohortLivesConfigPort.class)).isInstanceOf(GlobalCohortLivesConfigAdapter.class);
        });
    }

    @Test
    @DisplayName("With the course config flag on the T02 adapter answers and the membership stays fail-closed")
    void context_courseConfigFlagOn_createsOnlyTheConfigurationClient() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(COURSE_CONFIG_ENABLED, CLIENT_ID, CLIENT_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean(T02ClientConfig.T02_COURSE_CONFIG_REST_CLIENT);
            assertThat(context).doesNotHaveBean(T02ClientConfig.T02_REST_CLIENT);
            assertThat(context.getBean(CohortLivesConfigPort.class)).isInstanceOf(T02CohortLivesConfigAdapter.class);
            assertThat(context.getBean(TeacherMembershipPort.class)).isInstanceOf(FailClosedTeacherMembershipAdapter.class);
        });
    }

    @Test
    @DisplayName("With both T02 flags on each adapter gets its own client")
    void context_bothFlagsOn_createsBothClientsAndAdapters() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, COURSE_CONFIG_ENABLED, CLIENT_ID,
                CLIENT_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean(T02ClientConfig.T02_REST_CLIENT);
            assertThat(context).hasBean(T02ClientConfig.T02_COURSE_CONFIG_REST_CLIENT);
            assertThat(context.getBean(CohortLivesConfigPort.class)).isInstanceOf(T02CohortLivesConfigAdapter.class);
            assertThat(context.getBean(TeacherMembershipPort.class)).isInstanceOf(T02TeacherMembershipAdapter.class);
        });
    }

    @Test
    @DisplayName("With the course config flag on but no service secret the startup fails naming the flag")
    void context_courseConfigFlagOnWithoutSecret_failsStartup() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(COURSE_CONFIG_ENABLED, CLIENT_ID);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .rootCause().hasMessageContaining("reporting.access.t02-course-config-enabled");
        });
    }

    @Test
    @DisplayName("Without settings the cohort configuration uses the assumed path and scope")
    void properties_noSettings_useTheAssumedCourseConfigDefaults() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            T02ClientProperties properties = context.getBean(T02ClientProperties.class);
            assertThat(properties.getCourseConfigPath()).isEqualTo("/course-cohorts/{courseCohortId}/configuration");
            assertThat(properties.getCourseConfigScope()).isEqualTo("course.parameters.read");
        });
    }

    @Test
    @DisplayName("The path written as in application.properties keeps its URI variable after the placeholder")
    void properties_courseConfigPathPlaceholder_keepsUriVariable() {
        // GIVEN
        ApplicationContextRunner custom = runner.withPropertyValues("app.integration.t02.course-config-path="
                + "${T02_COURSE_CONFIG_PATH_UNSET:/course-cohorts/{courseCohortId}/configuration}");

        // WHEN
        custom.run(context -> {
            // THEN
            assertThat(context.getBean(T02ClientProperties.class).getCourseConfigPath())
                    .isEqualTo("/course-cohorts/{courseCohortId}/configuration");
        });
    }

    @Test
    @DisplayName("A blank cohort configuration scope fails the startup")
    void properties_blankCourseConfigScope_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("app.integration.t02.course-config-scope=");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }
}
