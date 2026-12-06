package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A style criterion that a rubric leaves out neither costs points nor
 * produces a finding, and the rest of the analysis does not change.
 */
class JavaStaticAnalyzerStyleChecksTest {

    private static final String SOLUTION = """
            public class Main {

                static String Greet(String name) {
                    int Count = 1;
                    int tmp = Count + 1;
                    String first = "hello world";
                    String second = "hello world";
                    return first + second + name + tmp;
                }

                static int total(int value) {
            """ + "        value += 1;\n".repeat(30) + """
                    return value;
                }
            }
            """;

    private final JavaStaticAnalyzer analyzer = new JavaStaticAnalyzer();

    @Test
    void withAllTheChecksTheResultIsTheOneOfTheAnalysisWithoutConfiguration() {
        StaticAnalysisReport plain = analyzer.analyze(files());
        StaticAnalysisReport all = analyzer.analyze(files(), StyleCheck.defaults());

        assertEquals(plain, all);
        assertEquals(new BigDecimal("67.00"), all.getStyleScore());
        assertEquals(Set.of("NAMING", "NAME_NOT_DESCRIPTIVE", "LONG_METHOD", "DUPLICATE_LITERAL"),
                categories(all));
    }

    @Test
    void withoutNamingNothingIsPenalizedOrReportedAboutConventions() {
        StaticAnalysisReport report = analyzer.analyze(files(), without(StyleCheck.NAMING));

        assertEquals(new BigDecimal("87.00"), report.getStyleScore());
        assertFalse(categories(report).contains("NAMING"));
        assertTrue(categories(report).contains("NAME_NOT_DESCRIPTIVE"));
        assertTrue(categories(report).contains("LONG_METHOD"));
        assertTrue(categories(report).contains("DUPLICATE_LITERAL"));
    }

    @Test
    void withoutLongMethodTheLengthIsNotPenalizedOrReported() {
        StaticAnalysisReport report = analyzer.analyze(files(), without(StyleCheck.LONG_METHOD));

        assertEquals(new BigDecimal("75.00"), report.getStyleScore());
        assertFalse(categories(report).contains("LONG_METHOD"));
        assertTrue(categories(report).contains("NAMING"));
        assertTrue(categories(report).contains("DUPLICATE_LITERAL"));
    }

    @Test
    void withoutDuplicateLiteralRepeatedTextIsNotPenalizedOrReported() {
        StaticAnalysisReport report = analyzer.analyze(files(), without(StyleCheck.DUPLICATE_LITERAL));

        assertEquals(new BigDecimal("72.00"), report.getStyleScore());
        assertFalse(categories(report).contains("DUPLICATE_LITERAL"));
        assertTrue(categories(report).contains("NAMING"));
        assertTrue(categories(report).contains("LONG_METHOD"));
    }

    @Test
    void withNoChecksOnlyTheInformativeFindingRemainsAndTheScoreIsFull() {
        StaticAnalysisReport report = analyzer.analyze(files(), EnumSet.noneOf(StyleCheck.class));

        assertEquals(new BigDecimal("100.00"), report.getStyleScore());
        assertEquals(Set.of("NAME_NOT_DESCRIPTIVE"), categories(report));
        assertEquals(report.getStyleIssues().stream().map(FeedbackItem::message).toList(),
                report.getStyleFindings());
    }

    @Test
    void theComplexityDimensionDoesNotDependOnTheStyleChecks() {
        StaticAnalysisReport all = analyzer.analyze(files(), StyleCheck.defaults());
        StaticAnalysisReport none = analyzer.analyze(files(), EnumSet.noneOf(StyleCheck.class));

        assertEquals(all.getComplexityScore(), none.getComplexityScore());
        assertEquals(all.getComplexityIssues(), none.getComplexityIssues());
    }

    @Test
    void theStoredFormOfTheChecksRoundTripsInCatalogOrder() {
        assertEquals("NAMING,LONG_METHOD,DUPLICATE_LITERAL", StyleCheck.toStored(StyleCheck.defaults()));
        assertEquals("", StyleCheck.toStored(Set.of()));
        assertEquals(Set.of(StyleCheck.LONG_METHOD, StyleCheck.NAMING), StyleCheck.fromStored("LONG_METHOD, NAMING"));
        assertEquals(Set.of(), StyleCheck.fromStored(""));
        assertEquals(Set.of(), StyleCheck.fromStored(null));
    }

    private static final String OPT_IN_SOLUTION = """
            import java.util.List;
            import java.util.Map;

            public class Main {

                static int compute(int value) {
                    int unused = 5;
                    try {
                        return value / 2;
                    } catch (Exception problem) {
                        System.out.println("failed");
                    }
                    try {
                        return value;
                    } catch (RuntimeException e) {
                    }
                    Map<String, String> table = null;
                    return table == null ? 0 : 1;
                }

                static void show() {
                    System.out.println("a");
                    System.err.println("b");
                }

                public static void main(String[] args) {
                    System.out.println("ok");
                }
            }
            """;

    @Test
    void theNewChecksAreOptInAndTheDefaultResultDoesNotChange() {
        StaticAnalysisReport byDefault = analyzer.analyze(optInFiles());
        StaticAnalysisReport original = analyzer.analyze(optInFiles(), StyleCheck.defaults());

        assertEquals(byDefault, original);
        assertEquals(new BigDecimal("100.00"), byDefault.getStyleScore());
        assertEquals(Set.of(StyleCheck.NAMING, StyleCheck.LONG_METHOD, StyleCheck.DUPLICATE_LITERAL),
                StyleCheck.defaults());
        assertEquals(7, StyleCheck.all().size());
    }

    @Test
    void unusedCodeReportsAnUnusedImportAndAnUnusedLocalButNotTheUsedOnes() {
        StaticAnalysisReport report = analyzer.analyze(optInFiles(), EnumSet.of(StyleCheck.UNUSED_CODE));

        List<FeedbackItem> issues = report.getStyleIssues();
        assertEquals(2, issues.size());
        assertTrue(issues.stream().allMatch(issue -> "UNUSED_CODE".equals(issue.category())));
        assertTrue(issues.stream().anyMatch(issue -> issue.message().contains("'List'")));
        assertTrue(issues.stream().anyMatch(issue -> issue.message().contains("'unused'")));
        assertFalse(issues.stream().anyMatch(issue -> issue.message().contains("'Map'")));
        assertEquals(new BigDecimal("90.00"), report.getStyleScore());
    }

    @Test
    void anImportOnlyUsedAsAnAnnotationIsNotUnused() {
        StaticAnalysisReport report = analyzer.analyze(
                List.of(file("import java.lang.annotation.Documented;\n@Documented\npublic @interface Marker { }\n")),
                EnumSet.of(StyleCheck.UNUSED_CODE));

        assertEquals(List.of(), report.getStyleIssues());
    }

    @Test
    void emptyAndBroadCatchesAreReportedEachOnce() {
        StaticAnalysisReport report = analyzer.analyze(optInFiles(), EnumSet.of(StyleCheck.EMPTY_OR_BROAD_CATCH));

        List<FeedbackItem> issues = report.getStyleIssues();
        assertEquals(2, issues.size());
        assertTrue(issues.stream().anyMatch(issue -> issue.message().contains("'Exception'")));
        assertTrue(issues.stream().anyMatch(issue -> issue.message().contains("vacío")));
        assertEquals(new BigDecimal("84.00"), report.getStyleScore());
    }

    @Test
    void aSpecificNonEmptyCatchIsNotReported() {
        StaticAnalysisReport report = analyzer.analyze(List.of(file("""
                public class Main {
                    static void run() {
                        try {
                            Integer.parseInt("x");
                        } catch (NumberFormatException | IllegalStateException problem) {
                            throw new IllegalArgumentException(problem);
                        }
                    }
                }
                """)), EnumSet.of(StyleCheck.EMPTY_OR_BROAD_CATCH));

        assertEquals(List.of(), report.getStyleIssues());
    }

    @Test
    void aBroadTypeInsideAMultiCatchIsReported() {
        StaticAnalysisReport report = analyzer.analyze(List.of(file("""
                public class Main {
                    static void run() {
                        try {
                            Integer.parseInt("x");
                        } catch (NumberFormatException | Exception problem) {
                            throw new IllegalArgumentException(problem);
                        }
                    }
                }
                """)), EnumSet.of(StyleCheck.EMPTY_OR_BROAD_CATCH));

        assertEquals(1, report.getStyleIssues().size());
    }

    @Test
    void consoleOutputIsReportedOncePerMethodOutsideMainWithItsCount() {
        StaticAnalysisReport report = analyzer.analyze(optInFiles(),
                EnumSet.of(StyleCheck.SYSTEM_OUT_OUTSIDE_MAIN));

        List<FeedbackItem> issues = report.getStyleIssues();
        assertEquals(2, issues.size());
        assertEquals(Set.of("compute", "show"), issues.stream().map(FeedbackItem::method).collect(Collectors.toSet()));
        assertTrue(issues.stream().filter(issue -> "show".equals(issue.method()))
                .allMatch(issue -> issue.message().contains("2 vez")));
        assertEquals(new BigDecimal("90.00"), report.getStyleScore());
    }

    @Test
    void consoleOutputInAConstructorIsReported() {
        StaticAnalysisReport report = analyzer.analyze(List.of(file("""
                public class Main {
                    Main() {
                        System.out.println("built");
                    }
                }
                """)), EnumSet.of(StyleCheck.SYSTEM_OUT_OUTSIDE_MAIN));

        assertEquals(1, report.getStyleIssues().size());
    }

    @Test
    void aClassWithMoreMethodsThanTheLimitIsReportedAndTheLimitItselfIsNot() {
        StaticAnalysisReport atLimit = analyzer.analyze(List.of(file(classWithMethods(15))),
                EnumSet.of(StyleCheck.LARGE_CLASS));
        StaticAnalysisReport overLimit = analyzer.analyze(List.of(file(classWithMethods(16))),
                EnumSet.of(StyleCheck.LARGE_CLASS));

        assertEquals(List.of(), atLimit.getStyleIssues());
        assertEquals(1, overLimit.getStyleIssues().size());
        FeedbackItem issue = overLimit.getStyleIssues().get(0);
        assertEquals("LARGE_CLASS", issue.category());
        assertTrue(issue.message().contains("'Big'"));
        assertTrue(issue.message().contains("16 métodos"));
        assertEquals(new BigDecimal("92.00"), overLimit.getStyleScore());
    }

    @Test
    void aClassWithMoreLinesThanTheLimitIsReported() {
        String body = "        value += 1;\n".repeat(300);
        StaticAnalysisReport report = analyzer.analyze(List.of(file(
                "public class Big {\n    static int run(int value) {\n" + body + "        return value;\n    }\n}\n")),
                EnumSet.of(StyleCheck.LARGE_CLASS));

        assertEquals(1, report.getStyleIssues().size());
    }

    @Test
    void everyNewCheckTogetherSumsTheirPenaltiesAndLeavesComplexityUntouched() {
        StaticAnalysisReport all = analyzer.analyze(optInFiles(), StyleCheck.all());
        StaticAnalysisReport original = analyzer.analyze(optInFiles(), StyleCheck.defaults());

        assertEquals(new BigDecimal("64.00"), all.getStyleScore());
        assertEquals(original.getComplexityScore(), all.getComplexityScore());
        assertEquals(original.getComplexityIssues(), all.getComplexityIssues());
    }

    @Test
    void theNewIdsRoundTripThroughTheStoredForm() {
        assertEquals(StyleCheck.all(), StyleCheck.fromStored(StyleCheck.toStored(StyleCheck.all())));
        assertTrue(StyleCheck.toStored(StyleCheck.all()).length() <= 255);
    }

    private static String classWithMethods(int count) {
        StringBuilder source = new StringBuilder("public class Big {\n");
        for (int index = 0; index < count; index++) {
            source.append("    static void method").append(index).append("() { }\n");
        }
        return source.append("}\n").toString();
    }

    private static SourceFile file(String content) {
        return SourceFile.builder().path("Main.java").content(content).build();
    }

    private static List<SourceFile> optInFiles() {
        return List.of(file(OPT_IN_SOLUTION));
    }

    private static Set<StyleCheck> without(StyleCheck check) {
        Set<StyleCheck> checks = StyleCheck.defaults();
        checks.remove(check);
        return checks;
    }

    private static Set<String> categories(StaticAnalysisReport report) {
        return report.getStyleIssues().stream().map(FeedbackItem::category).collect(Collectors.toSet());
    }

    private static List<SourceFile> files() {
        return List.of(SourceFile.builder().path("Main.java").content(SOLUTION).build());
    }
}
