package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the local runner for real (it needs a JDK, like the engine does): the
 * solution is compiled with the instructor's JUnit suite and the suite runs in
 * a subprocess. It checks what comes back for each kind of outcome.
 */
class LocalRunnerClientTest {

    private static final String SECRET = "SECRET-EXPECTED-42";

    private final LocalRunnerClient runner = new LocalRunnerClient();

    @Test
    void aCompilerErrorComesAsFileLineColumnAndMessageWithoutTheTempPath() {
        RunnerResult result = runner.run(List.of(main("""
                public class Main {
                    public static void main(String[] args) {
                        int total = "texto";
                        System.out.println(total);
                    }
                }
                """)), List.of(), null);

        assertTrue(result.hasCompilationError());
        assertEquals("Main.java:3:21: error: incompatible types: String cannot be converted to int",
                result.getCompilationError());
        assertFalse(result.getCompilationError().contains("engine-local-run"));
    }

    @Test
    void anExceptionKeepsItsTypeAndTheLineOfTheStudentsFile() {
        RunnerResult result = runner.run(List.of(main("""
                public class Main {
                    static int divide(int a, int b) {
                        return a / b;
                    }
                }
                """)), List.of(suite("""
                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.DisplayName;
                import org.junit.jupiter.api.Test;

                class SolveTest {

                    @Test
                    @DisplayName("caso: dividir por cero")
                    void dividirPorCero() {
                        assertEquals(0, Main.divide(1, 0));
                    }
                }
                """)), null);

        CaseResult crashed = result.getCases().get(0);
        assertFalse(crashed.isPassed());
        assertEquals(CaseFailureKind.EXCEPTION, crashed.getFailureKind());
        assertEquals("ArithmeticException", crashed.getExceptionType());
        assertEquals("Main.java", crashed.getErrorFile());
        assertEquals("divide", crashed.getErrorMethod());
        assertEquals(3, crashed.getErrorLine());
        assertEquals("dividirPorCero", crashed.getDisplayName());
    }

    @Test
    void aWrongAnswerIsNamedButNotExplained() {
        RunnerResult result = runner.run(List.of(main("""
                public class Main {
                    static String respuesta() {
                        return "otra cosa";
                    }
                }
                """)), List.of(suite("""
                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.DisplayName;
                import org.junit.jupiter.api.Test;

                class SolveTest {

                    @Test
                    @DisplayName("caso: respuesta")
                    void respuesta() {
                        assertEquals("SECRET-EXPECTED-42", Main.respuesta());
                    }
                }
                """)), null);

        CaseResult wrong = result.getCases().get(0);
        assertFalse(wrong.isPassed());
        assertEquals(CaseFailureKind.WRONG_OUTPUT, wrong.getFailureKind());
        assertNull(wrong.getExceptionType());
        assertFalse(wrong.toString().contains(SECRET));
    }

    @Test
    void aPassingCaseHasNoFailureKind() {
        RunnerResult result = runner.run(List.of(main("""
                public class Main {
                    static String saludo() {
                        return "ok";
                    }
                }
                """)), List.of(suite("""
                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.DisplayName;
                import org.junit.jupiter.api.Test;

                class SolveTest {

                    @Test
                    @DisplayName("caso: ok")
                    void saludo() {
                        assertEquals("ok", Main.saludo());
                    }
                }
                """)), null);

        assertTrue(result.getCases().get(0).isPassed());
        assertNull(result.getCases().get(0).getFailureKind());
    }

    private SourceFile main(String content) {
        return SourceFile.builder().path("Main.java").content(content).build();
    }

    private FileContent suite(String content) {
        return FileContent.builder().path("src/test/java/SolveTest.java").content(content).build();
    }
}