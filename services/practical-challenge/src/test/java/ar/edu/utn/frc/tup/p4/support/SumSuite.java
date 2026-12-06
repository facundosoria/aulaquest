package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import java.util.List;

/**
 * JUnit suite of a "sum two integers" challenge, for tests that run a real
 * solution through the local runner. Each case feeds the input to the
 * solution's {@code Main.main} through standard input and checks what it prints.
 */
public final class SumSuite {

    /**
     * Path of the suite in the runnable project, as the instructor test provider maps it.
     */
    public static final String PATH = "src/test/java/SumTest.java";

    /**
     * Source of the suite: two cases, {@code 2 3} gives {@code 5} and {@code 10 20} gives {@code 30}.
     */
    public static final String SOURCE = """
            import static org.junit.jupiter.api.Assertions.assertEquals;

            import java.io.ByteArrayInputStream;
            import java.io.ByteArrayOutputStream;
            import java.io.InputStream;
            import java.io.PrintStream;
            import java.nio.charset.StandardCharsets;

            import org.junit.jupiter.api.DisplayName;
            import org.junit.jupiter.api.Test;

            class SumTest {

                private static String run(String input) throws Exception {
                    InputStream originalIn = System.in;
                    PrintStream originalOut = System.out;
                    ByteArrayOutputStream captured = new ByteArrayOutputStream();
                    try {
                        System.setIn(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)));
                        System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
                        Main.main(new String[0]);
                    } finally {
                        System.setIn(originalIn);
                        System.setOut(originalOut);
                    }
                    return captured.toString(StandardCharsets.UTF_8).strip();
                }

                @Test
                @DisplayName("caso: dos números chicos")
                void dosNumerosChicos() throws Exception {
                    assertEquals("5", run("2 3"));
                }

                @Test
                @DisplayName("caso: dos números grandes")
                void dosNumerosGrandes() throws Exception {
                    assertEquals("30", run("10 20"));
                }
            }
            """;

    private SumSuite() {
    }

    /**
     * The suite as the test files of a challenge.
     * @return the one test file of the suite
     */
    public static List<FileContent> testFiles() {
        return List.of(FileContent.builder().path(PATH).content(SOURCE).build());
    }
}