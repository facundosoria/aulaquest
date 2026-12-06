package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftLayout;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of the files of an editor preview, read with the TypeScript layout. */
class PreviewFileValidationTypeScriptTest {

    private static final DraftLayout TS = DraftLayout.of(TypeScriptProjectLayout.INSTANCE);

    private static final WorkspaceFile SOURCE = new WorkspaceFile("src/index.ts", "export const a = 1;");
    private static final WorkspaceFile VISIBLE = new WorkspaceFile("visible/index.test.ts", "it('a', () => {});");

    @Test
    void acceptsADraftThatHasATypeScriptSource() {
        assertThatCode(() -> PreviewFileValidation.validate(TS, List.of(SOURCE, VISIBLE),
                PreviewTestSource.DRAFT, true)).doesNotThrowAnyException();
    }

    @Test
    void asksForTypeScriptSourcesNotForJavaOnes() {
        List<WorkspaceFile> javaOnly = List.of(new WorkspaceFile("src/Main.java", "class Main {}"));

        assertThatThrownBy(() -> PreviewFileValidation.validate(TS, javaOnly, PreviewTestSource.DRAFT, true))
                .isInstanceOfSatisfying(BugFixBaselineException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE);
                    assertThat(failure).hasMessageContaining("Preview requires TypeScript source files");
                });
    }

    @Test
    void keepsTheJavaMessageForAJavaProject() {
        List<WorkspaceFile> typeScriptOnly = List.of(SOURCE);

        assertThatThrownBy(() -> PreviewFileValidation.validate(typeScriptOnly, PreviewTestSource.DRAFT, true))
                .hasMessageContaining("Preview requires Java source files");
    }

    @Test
    void aSavedTestPreviewMustLeaveOutTheVisibleTestsOfTheLanguage() {
        assertThatThrownBy(() -> PreviewFileValidation.validate(TS, List.of(SOURCE, VISIBLE),
                PreviewTestSource.SAVED, true))
                .isInstanceOfSatisfying(BugFixBaselineException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED));
    }

    @Test
    void aSavedTestPreviewAcceptsTheProductionFilesAlone() {
        assertThatCode(() -> PreviewFileValidation.validate(TS, List.of(SOURCE), PreviewTestSource.SAVED, true))
                .doesNotThrowAnyException();
    }

    @Test
    void stillRefusesUnsafePathsInTheTypeScriptLayout() {
        assertThatThrownBy(() -> PreviewFileValidation.validate(TS,
                List.of(new WorkspaceFile("../src/index.ts", "x")), PreviewTestSource.DRAFT, true))
                .isInstanceOfSatisfying(BugFixBaselineException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID));
    }
}
