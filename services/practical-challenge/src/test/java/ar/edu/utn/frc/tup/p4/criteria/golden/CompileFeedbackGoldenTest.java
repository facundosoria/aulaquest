package ar.edu.utn.frc.tup.p4.criteria.golden;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackInput;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fija lo que ve el alumno cuando no compila, por lenguaje: la salida del compilador de cada toolchain y el
 * feedback que sale de ella. Es la base del relevamiento de errores de compilación.
 */
class CompileFeedbackGoldenTest {

    private final FeedbackGenerator generator = new FeedbackGenerator();

    @Test
    void theCompilerOutputOfEachLanguageKeepsItsFeedback() {
        Map<String, String> outputs = new LinkedHashMap<>();
        outputs.put("java", "src/main/java/Main.java:7: error: ';' expected\n        int total = 1\n"
                + "                     ^\n1 error\n");
        outputs.put("java-symbol", "Main.java:12: error: cannot find symbol\n        total++;\n        ^\n"
                + "  symbol:   variable total\n  location: class Main\n1 error\n");
        outputs.put("csharp", "Program.cs(7,22): error CS1002: ; expected [/work/App.csproj]\n"
                + "Program.cs(9,5): error CS0103: The name 'total' does not exist in the current context "
                + "[/work/App.csproj]\n");
        outputs.put("javascript", "/work/src/app.js:7\n  const total = ;\n                ^\n"
                + "SyntaxError: Unexpected token ';'\n    at wrapSafe (node:internal/modules/cjs/loader:1469:18)\n");
        outputs.put("typescript", "src/app/students.component.ts(12,5): error TS2304: Cannot find name 'total'.\n"
                + "src/app/students.component.ts(20,9): error TS1005: ';' expected.\n");
        StringBuilder text = new StringBuilder();
        outputs.forEach((name, output) -> {
            text.append("== ").append(name).append('\n');
            for (FeedbackItem item : generator.generateItems(FeedbackInput.builder()
                    .status(EngineResultStatus.NO_COMPILE).dimensionResults(List.of()).testsTotal(0)
                    .compilationError(output).build())) {
                text.append(item.severity()).append(" | ").append(item.category()).append(" | key=")
                        .append(item.messageKey()).append(" | file=").append(item.file()).append(" | line=")
                        .append(item.line()).append(" | ").append(item.message()).append('\n');
            }
        });
        GoldenFiles.assertMatches("compile-feedback.txt", text.toString());
    }
}
