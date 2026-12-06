package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The compiler evidence of a plan attempt that never produced a criterion score. */
class CompilationFailureFeedbackTest {

    @Test
    void aDiagnosticWithPositionPointsAtTheStudentFileLineAndColumn() {
        var stored = stored("Main.java:14:9: error: ';' expected");

        var items = CompilationFailureFeedback.of(stored).orElseThrow();

        assertThat(items).hasSize(1);
        FeedbackItem item = items.getFirst();
        assertThat(item.source()).isEqualTo(FeedbackSource.COMPILE);
        assertThat(item.category()).isEqualTo("COMPILE_ERROR");
        assertThat(item.severity()).isEqualTo(FeedbackSeverity.ERROR);
        assertThat(item.file()).isEqualTo("Main.java");
        assertThat(item.line()).isEqualTo(14);
        assertThat(item.column()).isEqualTo(9);
        assertThat(item.message()).contains("Main.java").contains("14");
    }

    @Test
    void aDiagnosticWithoutPositionKeepsWhatTheCompilerSaidWithoutInventingAPlace() {
        var stored = stored("error: cannot find symbol");

        var items = CompilationFailureFeedback.of(stored).orElseThrow();

        assertThat(items).hasSize(1);
        assertThat(items.getFirst().category()).isEqualTo("COMPILE_UNKNOWN");
        assertThat(items.getFirst().file()).isNull();
        assertThat(items.getFirst().line()).isNull();
        assertThat(items.getFirst().column()).isNull();
        assertThat(items.getFirst().message()).contains("cannot find symbol");
    }

    @Test
    void severalDiagnosticsBecomeSeveralLocatedItemsInCompilerOrder() {
        var stored = stored(String.join("\n",
                "src/Main.java:3:5: error: ';' expected",
                "symbol:   class Foo",
                "src/Helper.java:20:1: error: cannot find symbol"));

        var items = CompilationFailureFeedback.of(stored).orElseThrow();

        assertThat(items).extracting(FeedbackItem::file).containsExactly("Main.java", "Helper.java");
        assertThat(items).extracting(FeedbackItem::line).containsExactly(3, 20);
        assertThat(items.getFirst().column()).isEqualTo(5);
    }

    @Test
    void aRunWithoutACompilerErrorProducesNoFailureAtAll() {
        assertThat(CompilationFailureFeedback.of(stored(null))).isEmpty();
        assertThat(CompilationFailureFeedback.of(stored("   "))).isEmpty();
        assertThat(CompilationFailureFeedback.of(null)).isEmpty();
    }

    private static StoredRunnerResult stored(String compilationError) {
        return new StoredRunnerResult(compilationError, List.of(), null, null, false, List.of(), List.of());
    }
}
