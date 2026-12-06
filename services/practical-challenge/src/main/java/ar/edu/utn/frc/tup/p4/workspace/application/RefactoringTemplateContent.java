package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.refactoring.domain.InvalidRefactoringPolicyException;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicyParser;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.List;

/**
 * Type-specific content rule of a refactoring challenge. It starts from the
 * ordinary Java workspace layout and adds the hidden policy manifest. The rule
 * only reads the files of the template; it never runs them.
 */
final class RefactoringTemplateContent {

    /** Hidden policy manifest, relative to the editor root. */
    static final String POLICY_FILE = ChallengeTemplateContent.TESTS_DIRECTORY + "/refactoring.yml";

    /** Policy manifest as the tests branch stores it. */
    private static final String POLICY_BRANCH_FILE = "refactoring.yml";

    private RefactoringTemplateContent() {
    }

    /**
     * Lists the missing pieces of a refactoring template.
     * @param editorRoot the configured editor root
     * @param mainFiles the main branch files
     * @param hiddenFiles the hidden branch files
     * @param layout the slots of the challenge language
     * @return the missing pieces, empty when the content is complete
     */
    static List<String> missing(String editorRoot, List<WorkspaceFile> mainFiles, List<WorkspaceFile> hiddenFiles,
            ProjectLayout layout) {
        List<String> missing = new ArrayList<>(
                ChallengeTemplateContent.missing(editorRoot, mainFiles, hiddenFiles, layout));
        String editorPath = ChallengeTemplateContent.path(editorRoot, POLICY_FILE);
        // The hidden tests branch is authoritative when both copies exist; a
        // main-branch copy is only the legacy fallback. The baseline resolves
        // the policy in the same order, so authoring and grading cannot pick
        // different thresholds.
        WorkspaceFile policyFile = find(hiddenFiles, POLICY_FILE)
                .or(() -> find(hiddenFiles, POLICY_BRANCH_FILE))
                .or(() -> find(mainFiles, editorPath))
                .orElse(null);
        if (policyFile == null || policyFile.content() == null || policyFile.content().isBlank()) {
            missing.add(editorPath);
            return List.copyOf(missing);
        }
        try {
            RefactoringPolicyParser.parse(policyFile.content());
        } catch (InvalidRefactoringPolicyException invalid) {
            missing.add(editorPath);
        }
        return List.copyOf(missing);
    }

    private static java.util.Optional<WorkspaceFile> find(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path())).findFirst();
    }
}
