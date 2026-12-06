package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PreviewFileValidationTest {

    @Test
    void missingSourceIsContentIncompleteRatherThanAnExecutedInvalidVerdict() {
        assertCode(List.of(), PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE);
        assertCode(List.of(new WorkspaceFile("README.md", "readme")),
                PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE);
    }

    @Test
    void unsafePathsHaveTheirOwnCode() {
        assertCode(List.of(new WorkspaceFile("../Main.java", "class Main {}")),
                PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID);
    }

    @Test
    void byteAndFileLimitsHaveTheirOwnCode() {
        assertCode(List.of(new WorkspaceFile("Main.java", "x".repeat(512 * 1024 + 1))),
                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_TOO_LARGE);
        assertCode(java.util.stream.IntStream.range(0, 101)
                .mapToObj(index -> new WorkspaceFile("File" + index + ".java", "class C {}"))
                .toList(), PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_TOO_LARGE);
    }

    private static void assertCode(List<WorkspaceFile> files, PracticalErrorCode code) {
        assertThatThrownBy(() -> PreviewFileValidation.validate(files, PreviewTestSource.DRAFT, true))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> org.assertj.core.api.Assertions.assertThat(failure.getCode()).isEqualTo(code));
    }
}
