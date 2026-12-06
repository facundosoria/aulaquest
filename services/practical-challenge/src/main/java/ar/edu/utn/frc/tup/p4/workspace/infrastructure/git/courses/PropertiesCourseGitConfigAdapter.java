package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.courses;

import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.UnsupportedProviderException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

/**
 * Explicit local/demo/test {@link CourseGitConfigPort} implementation: builds
 * from {@link WorkspaceGitProperties}; disabled in production, active only
 * with {@code app.git.course-source=properties} and the explicit
 * {@code app.git.properties-fixture-enabled=true} marker. No credentials.
 */
@Component
@Profile("!prod")
@ConditionalOnExpression("'${app.git.course-source:}' == 'properties' "
        + "&& ${app.git.properties-fixture-enabled:false}")
public class PropertiesCourseGitConfigAdapter implements CourseGitConfigPort {

    /**
     * Module properties that provide the organization and the base URL.
     */
    private final WorkspaceGitProperties properties;

    /**
     * Creates the adapter on top of the module properties.
     * @param gitProperties the workspace Git properties
     */
    public PropertiesCourseGitConfigAdapter(WorkspaceGitProperties gitProperties) {
        this.properties = gitProperties;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<GitCourseConfig> findByCourseId(String courseId) {
        return Optional.of(configured());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<GitCourseConfig> findByCohortId(String cohortId) {
        return Optional.of(configured());
    }

    private GitCourseConfig configured() {
        GitProviderType providerType = resolveProviderType(properties.getDefaultProvider());
        return new GitCourseConfig(providerType, properties.getGithub().getOrganization(),
                properties.getGithub().getBaseUrl());
    }

    private GitProviderType resolveProviderType(String value) {
        if (value == null || value.isBlank()) {
            return GitProviderType.GITHUB;
        }
        try {
            return GitProviderType.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new UnsupportedProviderException("Unknown Git provider type configured for the course", e);
        }
    }
}
