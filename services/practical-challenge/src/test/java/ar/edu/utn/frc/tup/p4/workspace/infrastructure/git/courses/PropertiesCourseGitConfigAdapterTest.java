package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.courses;

import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.UnsupportedProviderException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PropertiesCourseGitConfigAdapterTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesCourseGitConfigAdapter.class)
            .withBean(WorkspaceGitProperties.class);

    @Test
    void isNotTheDefaultAdapterWhenNoSourceIsSelected() {
        runner.run(context -> assertThat(context).doesNotHaveBean(CourseGitConfigPort.class));
    }

    @Test
    void isRegisteredOnlyWhenPropertiesIsExplicitOutsideProduction() {
        runner.withPropertyValues("spring.profiles.active=dev", "app.git.course-source=properties", "app.git.properties-fixture-enabled=true")
                .run(context -> assertThat(context).hasSingleBean(CourseGitConfigPort.class));
    }

    @Test
    void isNeverRegisteredInProductionEvenWhenPropertiesIsSelected() {
        runner.withPropertyValues("spring.profiles.active=prod", "app.git.course-source=properties", "app.git.properties-fixture-enabled=true")
                .run(context -> assertThat(context).doesNotHaveBean(CourseGitConfigPort.class));
    }

    @Test
    void isNeverRegisteredWhenProductionIsCombinedWithDev() {
        runner.withPropertyValues("spring.profiles.active=prod,dev", "app.git.course-source=properties",
                "app.git.properties-fixture-enabled=true")
                .run(context -> assertThat(context).doesNotHaveBean(CourseGitConfigPort.class));
    }

    @Test
    void isNotRegisteredWhenNormalWiringSelectsCourses() {
        runner.withPropertyValues("app.git.course-source=courses")
                .run(context -> assertThat(context).doesNotHaveBean(CourseGitConfigPort.class));
    }

    @Test
    void isNotRegisteredInANormalProfileEvenWhenPropertiesIsSelected() {
        runner.withPropertyValues("app.git.course-source=properties")
                .run(context -> assertThat(context).doesNotHaveBean(CourseGitConfigPort.class));
    }

    @Test
    void isRegisteredWhenTheExplicitFixtureMarkerIsSet() {
        runner.withPropertyValues("app.git.course-source=properties", "app.git.properties-fixture-enabled=true")
                .run(context -> assertThat(context).hasSingleBean(CourseGitConfigPort.class));
    }

    @Test
    void buildsCourseConfigFromProperties() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.getGithub().setOrganization("utn-frc");
        properties.getGithub().setBaseUrl("https://api.github.com");
        PropertiesCourseGitConfigAdapter adapter = new PropertiesCourseGitConfigAdapter(properties);

        Optional<GitCourseConfig> result = adapter.findByCourseId("course-1");

        assertThat(result).isPresent();
        assertThat(result.get().providerType()).isEqualTo(GitProviderType.GITHUB);
        assertThat(result.get().organizationOrGroup()).isEqualTo("utn-frc");
        assertThat(result.get().baseUrl()).isEqualTo("https://api.github.com");
    }

    @Test
    void buildsCohortConfigFromProperties() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.getGithub().setOrganization("utn-frc");
        properties.getGithub().setBaseUrl("https://api.github.com");
        PropertiesCourseGitConfigAdapter adapter = new PropertiesCourseGitConfigAdapter(properties);

        Optional<GitCourseConfig> result = adapter.findByCohortId("cohort-1");

        assertThat(result).isPresent();
        assertThat(result.get().providerType()).isEqualTo(GitProviderType.GITHUB);
        assertThat(result.get().organizationOrGroup()).isEqualTo("utn-frc");
        assertThat(result.get().baseUrl()).isEqualTo("https://api.github.com");
    }

    @Test
    void raisesUnsupportedProviderForUnknownType() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setDefaultProvider("bitkeeper");
        PropertiesCourseGitConfigAdapter adapter = new PropertiesCourseGitConfigAdapter(properties);

        assertThatThrownBy(() -> adapter.findByCourseId("course-1"))
                .isInstanceOf(UnsupportedProviderException.class);
    }

    @Test
    void defaultsToGithubWhenProviderIsBlank() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setDefaultProvider(" ");
        PropertiesCourseGitConfigAdapter adapter = new PropertiesCourseGitConfigAdapter(properties);

        assertThat(adapter.findByCourseId("course-1")).get()
                .extracting(GitCourseConfig::providerType)
                .isEqualTo(GitProviderType.GITHUB);
    }
}
