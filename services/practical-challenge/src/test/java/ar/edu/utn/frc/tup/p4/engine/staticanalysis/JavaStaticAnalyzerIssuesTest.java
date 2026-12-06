package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every static finding has to say where it is: file, method and line, plus a
 * category and a message the student can act on.
 */
class JavaStaticAnalyzerIssuesTest {

    private final JavaStaticAnalyzer analyzer = new JavaStaticAnalyzer();

    @Test
    void deepNestingPointsAtTheDeepestLineOfTheMethod() {
        StaticAnalysisReport report = analyze("""
                public class Main {

                    static int resolver(int value) {
                        int total = 0;
                        for (int i = 0; i < value; i++) {
                            if (value > 1) {
                                if (value > 2) {
                                    total += i;
                                }
                            }
                        }
                        return total;
                    }
                }
                """);

        FeedbackItem nesting = single(report.getComplexityIssues(), "NESTING");
        assertEquals("Main.java", nesting.file());
        assertEquals("resolver", nesting.method());
        assertEquals(7, nesting.line());
        assertEquals("En el método resolver(), línea 7: Se observaron 3 niveles de estructuras anidadas "
                + "(umbral de reporte: 3); considerá extraer una función o usar un retorno temprano para simplificar el flujo.",
                nesting.message());
        assertEquals("static.nesting", nesting.messageKey());
        assertEquals(List.of(3, 3), nesting.messageArgs());
        assertEquals(FeedbackSource.STATIC, nesting.source());
        assertEquals(FeedbackSeverity.WARNING, nesting.severity());
    }

    @Test
    void aMethodWithManyDecisionsIsReportedWhereItStarts() {
        StaticAnalysisReport report = analyze("""
                public class Main {

                    static boolean esValido(int a, int b, int c) {
                        if (a > 0 && b > 0 && c > 0) {
                            return true;
                        }
                        if (a < 0 || b < 0 || c < 0) {
                            return false;
                        }
                        return a == b;
                    }
                }
                """);

        FeedbackItem cyclomatic = single(report.getComplexityIssues(), "CYCLOMATIC");
        assertEquals("esValido", cyclomatic.method());
        assertEquals(3, cyclomatic.line());
        assertTrue(cyclomatic.message().startsWith("En el método esValido(), línea 3: Complejidad ciclomática 7, "
                + "con 6 puntos de decisión"));
        assertEquals("static.cyclomatic", cyclomatic.messageKey());
    }

    @Test
    void threeNestedLoopsAreReportedAtTheThirdOne() {
        StaticAnalysisReport report = analyze("""
                public class Main {

                    static int contar(int n) {
                        int total = 0;
                        for (int i = 0; i < n; i++) {
                            while (total < n) {
                                for (int k = 0; k < n; k++) {
                                    total++;
                                }
                            }
                        }
                        return total;
                    }
                }
                """);

        FeedbackItem loops = single(report.getComplexityIssues(), "TRIPLE_LOOP");
        assertEquals("contar", loops.method());
        assertEquals(7, loops.line());
        assertTrue(loops.message().contains("Se observaron 3 bucles anidados"));
        assertTrue(loops.message().contains("el AST por sí solo no determina el rendimiento"));
        assertFalse(loops.message().contains("n³"));
        assertEquals("static.tripleLoop", loops.messageKey());
    }

    @Test
    void namesThatBreakTheConventionOrSayNothingAreReportedWithTheirLine() {
        StaticAnalysisReport report = analyze("""
                public class Main {

                    static int Calcular(int valor) {
                        int Resto = valor % 2;
                        int tmp = Resto + 1;
                        int x = tmp;
                        for (int i = 0; i < 1; i++) {
                            x += i;
                        }
                        return x;
                    }
                }
                """);

        FeedbackItem method = single(report.getStyleIssues(), "NAMING", "Calcular");
        assertEquals(3, method.line());
        assertTrue(method.message().contains("El método 'Calcular' no sigue la convención camelCase"));
        FeedbackItem variable = single(report.getStyleIssues(), "NAMING", "Calcular", 4);
        assertTrue(variable.message().contains("La variable 'Resto'"));
        List<FeedbackItem> vague = report.getStyleIssues().stream()
                .filter(issue -> "NAME_NOT_DESCRIPTIVE".equals(issue.category()))
                .toList();
        assertEquals(List.of(5, 6), vague.stream().map(FeedbackItem::line).toList());
        assertTrue(vague.stream().allMatch(issue -> issue.severity() == FeedbackSeverity.INFO));
        assertTrue(vague.get(0).message().contains("la nota no cambia"));
    }

    @Test
    void vagueNamesDoNotCostPoints() {
        StaticAnalysisReport vague = analyze("""
                public class Main {
                    static int dos(int valor) {
                        int tmp = valor * 2;
                        return tmp;
                    }
                }
                """);

        assertEquals(0, vague.getStyleScore().compareTo(BigDecimal.valueOf(100)));
        assertEquals(1, vague.getStyleIssues().size());
    }

    @Test
    void aLongMethodIsReportedWithItsLengthAndLine() {
        StringBuilder body = new StringBuilder();
        for (int index = 0; index < 32; index++) {
            body.append("        total += ").append(index).append(";\n");
        }
        StaticAnalysisReport report = analyze("""
                public class Main {

                    static int larga() {
                        int total = 0;
                %s        return total;
                    }
                }
                """.formatted(body));

        FeedbackItem longMethod = single(report.getStyleIssues(), "LONG_METHOD");
        assertEquals("larga", longMethod.method());
        assertEquals(3, longMethod.line());
        assertTrue(longMethod.message().contains("el método tiene 36 líneas"));
    }

    @Test
    void aRepeatedTextIsReportedAtItsFirstOccurrence() {
        StaticAnalysisReport report = analyze("""
                public class Main {

                    static String saludo(boolean formal) {
                        if (formal) {
                            return "Buen día";
                        }
                        return "Buen día";
                    }
                }
                """);

        FeedbackItem duplicate = single(report.getStyleIssues(), "DUPLICATE_LITERAL");
        assertEquals("saludo", duplicate.method());
        assertEquals(5, duplicate.line());
        assertTrue(duplicate.message().contains("\"Buen día\" aparece 2 veces"));
    }

    @Test
    void withSeveralFilesTheMessageNamesTheFile() {
        SourceFile helper = SourceFile.builder().path("util/Helper.java").content("""
                public class Helper {
                    static int Doble(int valor) {
                        return valor * 2;
                    }
                }
                """).build();
        SourceFile main = SourceFile.builder().path("Main.java").content("public class Main {\n}\n").build();

        StaticAnalysisReport report = analyzer.analyze(List.of(main, helper));

        FeedbackItem naming = single(report.getStyleIssues(), "NAMING");
        assertEquals("Helper.java", naming.file());
        assertTrue(naming.message().startsWith("Helper.java: En el método Doble(), línea 2:"));
    }

    @Test
    void theLegacyFindingsAreTheSameMessagesAsTheIssues() {
        StaticAnalysisReport report = analyze("""
                public class Main {
                    static int Mala(int valor) {
                        return valor;
                    }
                }
                """);

        assertEquals(report.getStyleIssues().stream().map(FeedbackItem::message).toList(),
                report.getStyleFindings());
        assertEquals(List.of(), report.getComplexityIssues());
    }

    private StaticAnalysisReport analyze(String code) {
        return analyzer.analyze(List.of(SourceFile.builder().path("Main.java").content(code).build()));
    }

    private FeedbackItem single(List<FeedbackItem> issues, String category) {
        List<FeedbackItem> matching = issues.stream().filter(issue -> category.equals(issue.category())).toList();
        assertEquals(1, matching.size(), category + " in " + issues);
        return matching.get(0);
    }

    private FeedbackItem single(List<FeedbackItem> issues, String category, String method) {
        return issues.stream()
                .filter(issue -> category.equals(issue.category()) && method.equals(issue.method()))
                .findFirst().orElseThrow();
    }

    private FeedbackItem single(List<FeedbackItem> issues, String category, String method, int line) {
        return issues.stream()
                .filter(issue -> category.equals(issue.category()) && method.equals(issue.method())
                        && issue.line() == line)
                .findFirst().orElseThrow();
    }
}
