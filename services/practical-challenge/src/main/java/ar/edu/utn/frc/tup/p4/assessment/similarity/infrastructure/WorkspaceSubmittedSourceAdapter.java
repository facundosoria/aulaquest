package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SubmittedSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceText;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the frozen commit of an attempt and its starter through the existing workspace reader, which already
 * limits the editor root and leaves out the hidden tests. The commit is the frozen one, and the attempt must
 * belong to the organization of the job, so a pair never reads another organization's repository. The starter is
 * read at the sanitized template commit pinned in the attempt's template binding, the certified one it received.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class WorkspaceSubmittedSourceAdapter implements SubmittedSourcePort {

    /** Attempts, loaded with their challenge. */
    private final AttemptJpaRepository attempts;

    /** The template facts pinned for each attempt. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /** Workspace reader; absent where no Git provider is configured. */
    private final ObjectProvider<WorkspaceService> workspace;

    /**
     * Creates the adapter.
     * @param attemptRepository attempts
     * @param bindingRepository template facts pinned for each attempt
     * @param workspaceService workspace reader
     */
    public WorkspaceSubmittedSourceAdapter(AttemptJpaRepository attemptRepository,
            AttemptTemplateBindingJpaRepository bindingRepository, ObjectProvider<WorkspaceService> workspaceService) {
        this.attempts = attemptRepository;
        this.bindings = bindingRepository;
        this.workspace = workspaceService;
    }

    @Override
    public Optional<Sources> read(String attemptId, UUID organizationId) {
        WorkspaceService service = workspace.getIfAvailable();
        if (service == null) {
            return Optional.empty();
        }
        Optional<AttemptEntity> attempt = attempts.findByIdWithChallenge(attemptId)
                .filter(found -> organizationId.equals(found.getOrganizationId()))
                .filter(found -> found.getSubmittedSha() != null);
        if (attempt.isEmpty()) {
            return Optional.empty();
        }
        String certified = bindings.findById(attemptId).map(WorkspaceSubmittedSourceAdapter::certifiedSha)
                .orElse(null);
        return Optional.of(new Sources(texts(service.getFrozenSubmissionFiles(attempt.get())),
                texts(service.getStarterFilesForAttempt(attempt.get(), certified))));
    }

    private static String certifiedSha(AttemptTemplateBindingEntity binding) {
        return binding.getSanitizedTemplateCommitSha() != null ? binding.getSanitizedTemplateCommitSha()
                : binding.getTemplateCommitSha();
    }

    private static List<SourceText> texts(List<WorkspaceFile> files) {
        return files.stream().map(file -> new SourceText(file.path(), file.content())).toList();
    }
}
