package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.net.URI;
import java.util.Optional;

/**
 * Beans of the internal demo mode. Every one of them exists only with
 * {@code app.demo.enabled=true}; the regular beans stay untouched and remain
 * the default, so with the flag off nothing here is even instantiated. The
 * replacements of the existing beans are {@link Primary}.
 */
@Configuration
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public class DemoConfiguration {

    /**
     * Organization the demo course configuration points at.
     */
    private static final String DEMO_ORGANIZATION = "demo-org";

    /**
     * Base url of the fake Git host.
     */
    private static final String DEMO_BASE_URL = "demo://git";

    /**
     * In-memory Git provider that replaces GitHub.
     * @param properties the workspace Git properties, for the editor root
     * @return the demo Git provider
     */
    @Bean
    public GitProviderPort demoGitProviderAdapter(WorkspaceGitProperties properties) {
        String editorRoot = properties.getEditorRoot();
        return new DemoGitProviderAdapter(editorRoot == null || editorRoot.isBlank() ? "template" : editorRoot);
    }

    /**
     * Course configuration that points every course at the demo provider.
     * @return the demo course Git configuration
     */
    @Bean
    @Primary
    public CourseGitConfigPort demoCourseGitConfig() {
        GitCourseConfig config = new GitCourseConfig(GitProviderType.LOCAL, DEMO_ORGANIZATION, DEMO_BASE_URL);
        return new CourseGitConfigPort() {
            @Override
            public Optional<GitCourseConfig> findByCourseId(String courseId) {
                return Optional.of(config);
            }

            @Override
            public Optional<GitCourseConfig> findByCohortId(String cohortId) {
                return Optional.of(config);
            }
        };
    }

    /**
     * Institutional template configuration of the demo mode. It is an explicit demo
     * double, not a production fallback: the whole class exists only when
     * {@code app.demo.enabled=true}.
     * @return the LOCAL institutional template configuration
     */
    @Bean
    @Primary
    public OrganizationGitRepositoryConfigPort demoOrganizationGitRepositoryConfig() {
        OrganizationGitRepositoryConfig config = new OrganizationGitRepositoryConfig(GitProviderType.LOCAL,
                DEMO_ORGANIZATION, URI.create(DEMO_BASE_URL), 1L);
        return organizationId -> config;
    }

    /**
     * Event publisher that only logs, instead of publishing to Kafka.
     * @return the no-op publisher
     */
    @Bean
    @Primary
    public EventPublisher demoEventPublisher() {
        return new DemoEventPublisher();
    }

    /**
     * Tutor with prepared Socratic answers, instead of the external LLM.
     * @return the canned tutor client
     */
    @Bean
    @Primary
    public TutorMessageClient demoTutorMessageClient() {
        return new DemoTutorMessageClient();
    }

    /**
     * Filter that authenticates the seeded demo student, with no gateway.
     * @return the demo identity filter
     */
    @Bean
    public DemoIdentityFilter demoIdentityFilter() {
        return new DemoIdentityFilter();
    }

    /**
     * Keeps the demo identity filter out of the servlet container: it only
     * runs where the security chain places it, before the identity filter.
     * @param filter the demo identity filter
     * @return the disabled registration
     */
    @Bean
    public FilterRegistrationBean<DemoIdentityFilter> demoIdentityFilterRegistration(DemoIdentityFilter filter) {
        FilterRegistrationBean<DemoIdentityFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * CORS policy that lets the Tauri app (served from localhost) call the demo API.
     * @return the CORS configuration source
     */
    @Bean
    public DemoCorsConfigurationSource demoCorsConfigurationSource() {
        return new DemoCorsConfigurationSource();
    }
}
