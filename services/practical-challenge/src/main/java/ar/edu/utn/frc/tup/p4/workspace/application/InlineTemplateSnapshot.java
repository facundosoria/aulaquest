package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;

/**
 * The template content of an inline challenge, read at fixed versions.
 * @param mainCommitSha the version of the main branch that was read
 * @param testsCommitSha the version of the tests branch, which holds the key, or the branch name when
 *        the challenge records no commit for it
 * @param mainFiles the files of the main branch, shown to the student
 * @param hiddenFiles the files of the hidden branch, never shown to the student
 * @param mainSource the language main source, read when the key names none
 */
@SuppressWarnings({"PMD.UnusedAssignment", "PMD.CommentSize"})
public record InlineTemplateSnapshot(String mainCommitSha, String testsCommitSha,
        List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles, String mainSource) {

    /**
     * Creates the snapshot with immutable copies of its files.
     * @param mainCommitSha the version of the main branch
     * @param testsCommitSha the version of the tests branch
     * @param mainFiles the files of the main branch
     * @param hiddenFiles the files of the hidden branch
     * @param mainSource the main source of the challenge language, Java's when null
     */
    public InlineTemplateSnapshot {
        mainFiles = mainFiles == null ? List.of() : List.copyOf(mainFiles);
        hiddenFiles = hiddenFiles == null ? List.of() : List.copyOf(hiddenFiles);
        mainSource = mainSource == null ? JavaProjectLayout.INSTANCE.mainSource() : mainSource;
    }

    /**
     * Creates the snapshot of a Java challenge whose tests commit was not read.
     * @param initialSha the version of the main branch
     * @param initialMain the files of the main branch
     * @param initialHidden the files of the hidden branch
     */
    public InlineTemplateSnapshot(String initialSha, List<WorkspaceFile> initialMain,
            List<WorkspaceFile> initialHidden) {
        this(initialSha, null, initialMain, initialHidden, null);
    }

    /**
     * Creates the snapshot of a challenge whose tests commit was not read.
     * @param mainSha the version of the main branch
     * @param main the files of the main branch
     * @param hidden the files of the hidden branch
     * @param source the main source of the challenge language
     */
    public InlineTemplateSnapshot(String mainSha, List<WorkspaceFile> main, List<WorkspaceFile> hidden,
            String source) {
        this(mainSha, null, main, hidden, source);
    }
}
