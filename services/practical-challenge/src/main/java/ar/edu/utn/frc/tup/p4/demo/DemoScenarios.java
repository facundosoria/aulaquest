package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;
import java.util.Optional;

/**
 * Ready-made solutions of the demo challenge, each one written to trigger a
 * different kind of feedback, so a developer can see every path of the
 * correction from the front without writing the code by hand.
 */
@SuppressWarnings("PMD.CommentSize")
final class DemoScenarios {

    /**
     * Imports every scenario shares.
     */
    private static final String IMPORTS = """
            import java.util.Arrays;
            import java.util.Scanner;

            """;

    /**
     * The {@code main} every scenario shares: it reads the numbers and prints {@code sumaPares}.
     */
    private static final String MAIN = """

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
     * The scenarios, in the order the front lists them.
     */
    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("clean", "Solución correcta y limpia",
                    "Usa un stream y pasa todos los casos.",
                    "COMPLETED, PASSED: «¡Pasaste los 4 casos de prueba!» y sin hallazgos de código.",
                    solution("""
                                public static int sumaPares(int[] numeros) {
                                    return Arrays.stream(numeros).filter(numero -> numero % 2 == 0).sum();
                                }
                            """)),
            new Scenario("static-findings", "Correcta pero enredada",
                    "Pasa todos los casos, pero con tres bucles anidados, mucho anidamiento, "
                            + "una condición redundante y nombres mal elegidos.",
                    "COMPLETED con hallazgos estáticos con línea y método: anidamiento, complejidad ciclomática, "
                            + "tres bucles anidados, nombre fuera de camelCase y nombre poco descriptivo.",
                    solution("""
                                public static int sumaPares(int[] numeros) {
                                    int tmp = 0;
                                    for (int i = 0; i < numeros.length; i++) {
                                        int Resto = numeros[i] % 2;
                                        if (Resto == 0) {
                                            if (numeros[i] > 0 || numeros[i] < 0 || numeros[i] == 0) {
                                                for (int j = 0; j < 1; j++) {
                                                    for (int k = 0; k < 1; k++) {
                                                        tmp = tmp + numeros[i];
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    return tmp;
                                }
                            """)),
            new Scenario("no-compile", "No compila",
                    "Usa una variable que no existe y asigna un entero a un String.",
                    "NO_COMPILE: dos errores del compilador con archivo, línea y columna, en español.",
                    solution("""
                                public static int sumaPares(int[] numeros) {
                                    int suma = 0;
                                    String texto = suma;
                                    for (int numero : numeros) {
                                        if (numero % 2 == 0) {
                                            suma += numero;
                                        }
                                    }
                                    return total;
                                }
                            """)),
            new Scenario("runtime-error", "Se rompe con la lista vacía",
                    "Lee numeros[0] sin comprobar que haya elementos.",
                    "COMPLETED con «Tiró ArrayIndexOutOfBoundsException en la línea N (método sumaPares())» "
                            + "al correr «caso: lista vacía»; los otros casos pasan.",
                    solution("""
                                public static int sumaPares(int[] numeros) {
                                    int suma = numeros[0] % 2 == 0 ? numeros[0] : 0;
                                    for (int i = 1; i < numeros.length; i++) {
                                        if (numeros[i] % 2 == 0) {
                                            suma += numeros[i];
                                        }
                                    }
                                    return suma;
                                }
                            """)),
            new Scenario("failed-cases", "Falla con los negativos",
                    "Solo suma los pares positivos.",
                    "COMPLETED con «No pasó el caso «caso: números negativos».», sin ningún valor esperado "
                            + "(el veredicto depende del umbral de correctitud del perfil).",
                    solution("""
                                public static int sumaPares(int[] numeros) {
                                    int suma = 0;
                                    for (int numero : numeros) {
                                        if (numero > 0 && numero % 2 == 0) {
                                            suma += numero;
                                        }
                                    }
                                    return suma;
                                }
                            """)));

    private DemoScenarios() {
    }

    static List<Scenario> all() {
        return SCENARIOS;
    }

    static Optional<Scenario> find(String id) {
        return SCENARIOS.stream().filter(scenario -> scenario.id().equals(id)).findFirst();
    }

    private static String solution(String sumaPares) {
        return IMPORTS + "public class Main {\n\n" + sumaPares + MAIN;
    }

    /**
     * A solution to try and what its correction should show.
     *
     * @param id stable identifier used in the URL
     * @param title short name
     * @param description what the code does wrong, for the developer
     * @param expectedFeedback what the correction should show
     * @param solution the content of the student's {@code Main.java}
     */
    record Scenario(String id, String title, String description, String expectedFeedback, String solution) {

        WorkspaceFile file(String editorRoot) {
            String root = editorRoot == null || editorRoot.isBlank() ? "template" : editorRoot;
            return new WorkspaceFile(root + "/starter/Main.java", solution);
        }
    }
}
