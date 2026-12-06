package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Reads the public composition of a refactoring challenge at the commits its run is pinned to. A baseline and a
 * preview have no publication, so this is the only place the component stacks of a web challenge can come from;
 * it reads the immutable commits the run already stored, so a restart derives the same stacks again and nothing
 * extra is persisted.
 */
@SuppressWarnings("PMD.CommentSize")
public final class TemplateComposition {

    private TemplateComposition() {
    }

    /**
     * Reads {@code .tpi/composition.json} of the template at the given commits.
     * @param workspace the template reader, may be null in a unit-built service
     * @param challengeId the challenge
     * @param templateCommitSha the template commit of the run
     * @param testsCommitSha the tests commit of the run
     * @return the composition, empty when the template, the file or the reader is unavailable
     */
    public static Optional<CompositionDocument> read(WorkspaceService workspace, String challengeId,
            String templateCommitSha, String testsCommitSha) {
        if (workspace == null || challengeId == null || challengeId.isBlank()) {
            return Optional.empty();
        }
        try {
            InlineTemplateSnapshot snapshot = workspace.readInlineTemplate(challengeId, templateCommitSha,
                    testsCommitSha);
            if (snapshot == null || snapshot.mainFiles() == null) {
                return Optional.empty();
            }
            return snapshot.mainFiles().stream()
                    .filter(file -> file != null && CompositionDocument.PATH.equals(file.path())
                            && file.content() != null)
                    .findFirst()
                    .map(file -> CompositionParser.parsePublic(
                            file.content().getBytes(StandardCharsets.UTF_8)).document());
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }
}
