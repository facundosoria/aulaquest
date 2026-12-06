package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;

/**
 * Content of the seeded demo challenge, {@code sumaPares(int[])}, laid out
 * the way a professor authors a template: statement, starter and public
 * tests under the editor root. The program reads the numbers of one line from
 * the standard input and prints what {@code sumaPares} returns, which is the
 * contract the local runner checks each case against.
 */
final class DemoChallengeContent {

    /**
     * Statement of the challenge, in Markdown.
     */
    static final String STATEMENT = """
            # Suma de pares

            Implementá el método `sumaPares(int[] numeros)`, que recibe un arreglo de enteros y devuelve \
            la suma de todos los números **pares** que contiene.

            ## Ejemplos

            | Entrada          | Resultado |
            | ---------------- | --------- |
            | `{1, 2, 3, 4}`   | `6`       |
            | `{5, 7, 9}`      | `0`       |
            | `{}`             | `0`       |

            ## Consideraciones

            - Un arreglo vacío suma `0`.
            - Los números negativos también pueden ser pares.
            - Solo tenés que completar `sumaPares`: el `main` ya lee los números y muestra el resultado.
            """;

    /**
     * Starter code the student receives.
     */
    static final String STARTER = """
            import java.util.Arrays;
            import java.util.Scanner;

            public class Main {

                // Devuelve la suma de los números pares del arreglo
                public static int sumaPares(int[] numeros) {
                    // Escribí tu solución acá
                    return 0;
                }

                public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    String line = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
                    int[] numeros = line.isEmpty()
                            ? new int[0]
                            : Arrays.stream(line.split("\\\\s+")).mapToInt(Integer::parseInt).toArray();
                    System.out.println(sumaPares(numeros));
                }
            }
            """;

    /**
     * JUnit test source of the public cases: each one calls {@code Main.sumaPares}
     * directly and asserts the sum it returns.
     */
    static final String PUBLIC_TESTS = """
            import static org.junit.jupiter.api.Assertions.assertEquals;

            import org.junit.jupiter.api.DisplayName;
            import org.junit.jupiter.api.Test;

            class SumaParesTest {

                @Test
                @DisplayName("caso: pares e impares mezclados")
                void paresEImparesMezclados() {
                    assertEquals(6, Main.sumaPares(new int[] {1, 2, 3, 4}));
                }

                @Test
                @DisplayName("caso: solo números impares")
                void soloImpares() {
                    assertEquals(0, Main.sumaPares(new int[] {5, 7, 9}));
                }

                @Test
                @DisplayName("caso: números negativos")
                void negativos() {
                    assertEquals(6, Main.sumaPares(new int[] {-4, -3, 7, 10}));
                }

                @Test
                @DisplayName("caso: lista vacía")
                void listaVacia() {
                    assertEquals(0, Main.sumaPares(new int[] {}));
                }
            }
            """;

    private DemoChallengeContent() {
    }

    /**
     * Builds the files of the template under the given editor root.
     * @param editorRoot the editor root of the workspace module
     * @return the statement, the starter and the public JUnit tests
     */
    static List<WorkspaceFile> templateFiles(String editorRoot) {
        return List.of(
                new WorkspaceFile(editorRoot + "/consigna.md", STATEMENT),
                new WorkspaceFile(editorRoot + "/starter/Main.java", STARTER),
                new WorkspaceFile(editorRoot + "/tests/public/SumaParesTest.java", PUBLIC_TESTS));
    }
}
