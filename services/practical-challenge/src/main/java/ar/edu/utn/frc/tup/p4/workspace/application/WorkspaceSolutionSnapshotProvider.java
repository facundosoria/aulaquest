package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.sweeper.SolutionSnapshotProvider;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Adapter of {@link SolutionSnapshotProvider} over the Git workspace: reads
 * the frozen, delivered commit of an attempt ({@code submittedSha}), the same
 * commit {@link ar.edu.utn.frc.tup.p4.services.SubmitService} reads the
 * complete tree from for the first evaluation. This is the implementation
 * {@code docs/app_doc/engine.md} documented as pending: without it, the
 * sweeper could still reconcile the runs the sandbox knows, but every
 * re-dispatch of a correction with no run id counted as a failed retry.
 *
 * <p>Never throws: without a delivered commit yet, or when the read itself
 * fails, it answers empty, so the sweeper treats it as "cannot re-dispatch
 * this one right now" and leaves the correction for the next sweep instead of
 * failing the whole run.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class WorkspaceSolutionSnapshotProvider implements SolutionSnapshotProvider {

    /**
     * Attempt repository, used to resolve the frozen, delivered commit.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Reads the files of the delivered commit.
     */
    private final WorkspaceService workspaceService;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<List<SourceFile>> findFiles(String attemptId) {
        Optional<AttemptEntity> attempt = attemptRepository.findById(attemptId);
        if (attempt.isEmpty() || attempt.get().getSubmittedSha() == null) {
            log.warn("Attempt {} has no delivered commit yet; its solution cannot be read", attemptId);
            return Optional.empty();
        }
        try {
            List<WorkspaceFile> files = workspaceService.getFilesForAttempt(attemptId,
                    attempt.get().getSubmittedSha());
            return Optional.of(files.stream()
                    .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build())
                    .toList());
        } catch (RuntimeException failure) {
            log.warn("The delivered solution of attempt {} could not be read", attemptId, failure);
            return Optional.empty();
        }
    }
}
