package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.Set;

/** Current editor files and saved hidden-test snapshot for one preview. */
@Value
@Builder(toBuilder = true)
public class RefactoringPreviewRun {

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

    /** Web stack of the challenge, so a service never runs as a console. */
    private final String challengeStackId;

    /** Whether provisioning laid the project under its backend component root. */
    private final boolean componentsLayout;

    /** Folder of the project inside the editor snapshot, empty for the editor root. */
    private final String backendRoot;

    /**
     * Composition of the challenge at the pinned commits. A preview has
     * no publication, so this is where the stacks of a web challenge
     * come from; null when it could not be read.
     */
    private final CompositionDocument composition;

    /** Immutable template commit the draft is based on. */
    private final String templateCommitSha;

    /** Immutable hidden-tests commit. */
    private final String testsCommitSha;

    /** Where the executed tests come from. */
    @Builder.Default
    private final PreviewTestSource testSource = PreviewTestSource.SAVED;

    /** Refactoring policy of an unsaved draft, null when the saved policy applies. */
    private final String draftPolicy;

    /** Style checks of the pinned rubric; null for legacy callers. */
    private final Set<StyleCheck> styleChecks;

    /** Non-test source files of the editor snapshot. */
    private final List<WorkspaceFile> files;

    /**
     * Correlation key carried through the sandbox event.
     * @return stable preview correlation key
     */
    public String correlationKey() {
        return RefactoringPreviewRunner.CORRELATION_PREFIX + previewId;
    }
}
