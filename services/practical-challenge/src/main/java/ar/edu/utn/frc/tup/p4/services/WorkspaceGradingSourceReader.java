package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSourceReader;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Reads grading source through the existing submission reader.
 *
 * <p>The reader applies the editor root, protected path exclusions and size budget, so
 * hidden files, credentials, test sources and binaries never reach the evaluator. The
 * evaluator uses the system entry point because no end-user caller is involved.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class WorkspaceGradingSourceReader implements GradingSourceReader {

    /** Reused bounded submission reader. */
    private final AttemptSubmissionQueryService submissions;

    @Override
    public List<SourceFile> read(String attemptId, String submittedSha) {
        var files = submissions.filesForEvaluation(attemptId);
        if (!files.submittedSha().equals(submittedSha)) {
            throw new IllegalStateException("The frozen submission changed while reading its source");
        }
        return files.files().stream().map(file -> SourceFile.builder()
                .path(file.path()).content(file.content()).build()).toList();
    }
}
