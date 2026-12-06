package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import lombok.Builder;
import lombok.Value;

import java.util.List;

/** Current editor files and saved hidden-test snapshot for one preview. */
@SuppressWarnings("PMD.CommentSize")
@Value
@Builder(toBuilder = true)
public class BugFixPreviewRun {

    /** Stable preview identifier. */
    private final String previewId;
    /** Challenge being authored. */
    private final String challengeId;
    /** Immutable source repository location. */
    private final String repositoryUrl;
    /** Owning course identifier. */
    private final String courseId;
    /** Optional course cohort used for Git configuration. */
    private final String courseCohortId;
    /** Challenge creator identifier. */
    private final String creatorId;
    /** Authoritative challenge programming language. */
    private final ProgrammingLanguage language;
    /** Web stack of the challenge; read at dispatch, never stored. */
    private final String challengeStackId;
    /**
     * Template commit of the challenge when the preview was requested. It is stored with the preview, so a dispatch
     * reads the composition at the commit of the request; only a preview stored before this was captured falls back
     * to the commit of the challenge at dispatch.
     */
    private final String templateCommitSha;
    /**
     * Composition of the challenge: the one in the submitted draft, else the one at the saved commits. A preview has
     * no publication, so this is where the stacks of a web challenge come from; null when it could not be read.
     */
    private final CompositionDocument composition;
    /** Immutable hidden-tests commit. */
    private final String testsCommitSha;
    /** Files of the editor snapshot: sources only, or the complete draft. */
    private final List<WorkspaceFile> files;
    /** Where the executed tests come from. */
    @Builder.Default
    private final PreviewTestSource testSource = PreviewTestSource.SAVED;
    /** SHA-256 of the submitted snapshot, for draft previews. */
    private final String snapshotDigest;
    /** Fully qualified private test classes of a draft snapshot. */
    private final List<String> privateTestClasses;

    /**
     * Correlation key carried through the sandbox event.
     * @return stable preview correlation key
     */
    public String correlationKey() {
        return BugFixPreviewRunner.CORRELATION_PREFIX + previewId;
    }
}
