package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.Optional;

/**
 * Resolves read availability without contacting Git or reconstructing legacy
 * identity.
 */
@Component
@RequiredArgsConstructor
public class SubmissionReadPolicy {
    /** Authorized cohort provider configuration without credential material. */
    private final CourseGitConfigPort courseConfig;
    /** Configured provider adapters reused for submission reads. */
    private final GitProviderFactory providers;
    /** Typed workspace settings including bounded submission review limits. */
    private final WorkspaceGitProperties properties;

    /**
     * Resolves availability without contacting Git or rebuilding legacy identity.
     * @param attempt the authorized stored attempt
     * @return the authorized read result
     */
    public Optional<GitCourseConfig> configuration(AttemptEntity attempt) {
        if (attempt.getSubmissionDatetime() == null || attempt.getSubmittedSha() == null
                || !attempt.getSubmittedSha().matches("[0-9a-fA-F]{40}")
                || !present(attempt.getRepositoryUrl()) || !present(attempt.getStudentId())
                || !present(attempt.getStudentLegajo()) || !present(attempt.getAuthorLogin())
                || !present(attempt.getAuthorEmail())) {
            return Optional.empty();
        }
        try {
            EditorRootPath.resolve(properties);
            return CourseGitConfigResolver.resolve(courseConfig, attempt.getCourseCohortId())
                    .filter(config -> providers.getProvider(config.providerType()).supportsSubmissionRead());
        } catch (WorkspaceException | IllegalStateException unavailable) {
            return Optional.empty();
        }
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
