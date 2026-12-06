package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.FilterRegistrationBean;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Unit tests for {@link DemoConfiguration} bean wiring. */
class DemoConfigurationTest {

    private final DemoConfiguration config = new DemoConfiguration();

    @Test
    void demoGitProviderAdapterReturnsNonNull() {
        var properties = new WorkspaceGitProperties();
        properties.setEditorRoot("/tmp/demo");

        var provider = config.demoGitProviderAdapter(properties);

        assertThat(provider).isNotNull();
    }

    @Test
    void demoCourseGitConfigReturnsLocalConfig() {
        var port = config.demoCourseGitConfig();

        Optional<GitCourseConfig> byCourse = port.findByCourseId("any-course");
        Optional<GitCourseConfig> byCohort = port.findByCohortId("any-cohort");

        assertThat(byCourse).isPresent();
        assertThat(byCourse.get().providerType()).isEqualTo(GitProviderType.LOCAL);
        assertThat(byCourse.get().organizationOrGroup()).isEqualTo("demo-org");
        assertThat(byCourse.get().baseUrl()).isEqualTo("demo://git");

        assertThat(byCohort).isPresent();
        assertThat(byCohort.get().providerType()).isEqualTo(GitProviderType.LOCAL);
    }

    @Test
    void demoEventPublisherReturnsNonNull() {
        assertThat(config.demoEventPublisher()).isNotNull();
    }

    @Test
    void demoTutorMessageClientReturnsNonNull() {
        assertThat(config.demoTutorMessageClient()).isNotNull();
    }

    @Test
    void demoIdentityFilterReturnsNonNull() {
        assertThat(config.demoIdentityFilter()).isNotNull();
    }

    @Test
    void demoIdentityFilterRegistrationIsDisabled() {
        var filter = config.demoIdentityFilter();

        var registration = config.demoIdentityFilterRegistration(filter);

        assertThat(registration).isNotNull();
        assertThat(registration.isEnabled()).isFalse();
    }

    @Test
    void demoCorsConfigurationSourceReturnsNonNull() {
        assertThat(config.demoCorsConfigurationSource()).isNotNull();
    }
}
