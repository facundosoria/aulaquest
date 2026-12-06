package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringComparison;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicy;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The refactoring analyzer over the composed Spring Boot layout, where the module lives under
 * {@code components/api} and the private tests under {@code tests/}. It uses the ticket-price exercise
 * of the prepared sample: a correct starter that is repetitive and deeply nested, a behavior-preserving
 * refactoring of it (checked against the sample's 11 regression tests with Maven) and the policy the
 * sample ships.
 *
 * <p>It answers whether the policy is reachable in that layout: which files are measured, whether the
 * minimum improvement is achievable whatever sits next to the exercise, and what the analyzer does with
 * a refactoring that is otherwise correct.</p>
 */
class RefactoringAnalyzerComposedLayoutTest {

    private static final String MODULE = "components/api/";
    private static final String PRICER_PATH = MODULE + "src/main/java/ar/edu/utn/tickets/TicketPricer.java";
    private static final String APPLICATION_PATH = MODULE + "src/main/java/ar/edu/utn/Application.java";
    private static final String EXAMPLE_PATH =
            MODULE + "examples/src/main/java/ar/edu/utn/example/ExampleController.java";

    /** The policy the prepared sample ships in {@code tests/refactoring.yml}. */
    private static final String POLICY = """
            schema_version: 1
            type: REFACTORING
            behavior:
              require_all_regression_tests_pass: true
            maintainability:
              require_improvement: true
              complexity:
                min_improvement_pct: 25
              style:
                max_regression_pct: 0
            """;

    private static final String STARTER = """
            package ar.edu.utn.tickets;

            public final class TicketPricer {

                private TicketPricer() {
                }

                public static int priceCents(int age, boolean student, boolean weekend, boolean member) {
                    if (age < 0) {
                        throw new IllegalArgumentException("The age cannot be negative");
                    }
                    int price;
                    if (age < 12) {
                        if (weekend) {
                            if (member) {
                                price = 600 + 100 - 100;
                            } else {
                                price = 600 + 100;
                            }
                        } else {
                            if (member) {
                                price = 600 - 100;
                            } else {
                                price = 600;
                            }
                        }
                    } else if (age >= 65) {
                        if (weekend) {
                            if (member) {
                                price = 800 + 100 - 100;
                            } else {
                                price = 800 + 100;
                            }
                        } else {
                            if (member) {
                                price = 800 - 100;
                            } else {
                                price = 800;
                            }
                        }
                    } else if (student) {
                        if (weekend) {
                            if (member) {
                                price = 900 + 200 - 100;
                            } else {
                                price = 900 + 200;
                            }
                        } else {
                            if (member) {
                                price = 900 - 100;
                            } else {
                                price = 900;
                            }
                        }
                    } else {
                        if (weekend) {
                            if (member) {
                                price = 1200 + 200 - 100;
                            } else {
                                price = 1200 + 200;
                            }
                        } else {
                            if (member) {
                                price = 1200 - 100;
                            } else {
                                price = 1200;
                            }
                        }
                    }
                    return price;
                }
            }
            """;

    /** Same prices as the starter: it passes the 11 regression tests of the sample. */
    private static final String REFACTORED = """
            package ar.edu.utn.tickets;

            public final class TicketPricer {

                private static final int memberDiscountCents = 100;

                private TicketPricer() {
                }

                public static int priceCents(int age, boolean student, boolean weekend, boolean member) {
                    if (age < 0) {
                        throw new IllegalArgumentException("The age cannot be negative");
                    }
                    int price = basePriceCents(age, student) + (weekend ? weekendSurchargeCents(age) : 0);
                    return member ? price - memberDiscountCents : price;
                }

                private static int basePriceCents(int age, boolean student) {
                    if (age < 12) {
                        return 600;
                    }
                    if (age >= 65) {
                        return 800;
                    }
                    return student ? 900 : 1200;
                }

                private static int weekendSurchargeCents(int age) {
                    return age < 12 || age >= 65 ? 100 : 200;
                }
            }
            """;

    private static final String APPLICATION = """
            package ar.edu.utn;

            import org.springframework.boot.SpringApplication;
            import org.springframework.boot.autoconfigure.SpringBootApplication;

            @SpringBootApplication
            public class Application {

                public static void main(String[] args) {
                    SpringApplication.run(Application.class, args);
                }
            }
            """;

    private static final String EXAMPLE = """
            package ar.edu.utn.example;

            import org.springframework.http.ResponseEntity;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.RequestParam;
            import org.springframework.web.bind.annotation.RestController;

            import java.util.Map;

            @RestController
            public class ExampleController {

                @GetMapping("/example/echo")
                public ResponseEntity<Map<String, String>> echo(@RequestParam(defaultValue = "hello") String message) {
                    return ResponseEntity.ok(Map.of("example", message));
                }
            }
            """;

    private final RefactoringAnalyzer analyzer = new RefactoringAnalyzer(new StaticAnalyzerRegistry());

    private static WorkspaceFile file(String path, String content) {
        return new WorkspaceFile(path, content);
    }

    private static List<WorkspaceFile> tree(String pricer, WorkspaceFile... around) {
        List<WorkspaceFile> files = new ArrayList<>();
        files.add(file(PRICER_PATH, pricer));
        files.addAll(List.of(around));
        return files;
    }

    private RefactoringMetrics measure(List<WorkspaceFile> files) {
        return analyzer.metrics(files).orElseThrow();
    }

    private RefactoringPolicy samplePolicy() {
        return analyzer.policy(List.of(file("tests/refactoring.yml", POLICY))).orElseThrow();
    }

    private static BigDecimal improvement(RefactoringMetrics before, RefactoringMetrics after) {
        return RefactoringComparison.complexityImprovementPct(before.complexityScore(), after.complexityScore());
    }

    private static BigDecimal styleRegression(RefactoringMetrics before, RefactoringMetrics after) {
        return RefactoringComparison.styleRegressionPct(before.styleScore(), after.styleScore());
    }

    @Test
    void theSamplePolicyReadsAsTheSampleShipsIt() {
        RefactoringPolicy policy = samplePolicy();

        assertThat(policy.minComplexityImprovementPct()).isEqualByComparingTo("25");
        assertThat(policy.maxStyleRegressionPct()).isEqualByComparingTo("0");
    }

    @Test
    void theStarterIsMeasuredAndLeavesRoomToImproveUnderTheComponentFolder() {
        RefactoringMetrics starter = measure(tree(STARTER, file(APPLICATION_PATH, APPLICATION)));

        assertThat(starter.complexityIssueCount()).isPositive();
        assertThat(starter.maxNestingDepth()).isGreaterThan(3);
        assertThat(starter.complexityScore()).isLessThan(BigDecimal.valueOf(50));
    }

    @Test
    void aBehaviorPreservingRefactoringMeetsTheSamplePolicy() {
        List<WorkspaceFile> around = List.of(file(APPLICATION_PATH, APPLICATION));
        RefactoringMetrics before = measure(tree(STARTER, around.toArray(WorkspaceFile[]::new)));
        RefactoringMetrics after = measure(tree(REFACTORED, around.toArray(WorkspaceFile[]::new)));
        RefactoringPolicy policy = samplePolicy();

        assertThat(improvement(before, after)).isGreaterThanOrEqualTo(policy.minComplexityImprovementPct());
        assertThat(styleRegression(before, after)).isLessThanOrEqualTo(policy.maxStyleRegressionPct());
        assertThat(after.maxNestingDepth()).isLessThan(before.maxNestingDepth());
    }

    @Test
    void theMinimumImprovementIsReachableWhateverSitsNextToTheExercise() {
        List<List<WorkspaceFile>> neighbours = List.of(
                List.of(),
                List.of(file(APPLICATION_PATH, APPLICATION)),
                List.of(file(APPLICATION_PATH, APPLICATION), file(EXAMPLE_PATH, EXAMPLE)));
        BigDecimal minimum = samplePolicy().minComplexityImprovementPct();

        for (List<WorkspaceFile> around : neighbours) {
            RefactoringMetrics before = measure(tree(STARTER, around.toArray(WorkspaceFile[]::new)));
            RefactoringMetrics after = measure(tree(REFACTORED, around.toArray(WorkspaceFile[]::new)));

            assertThat(improvement(before, after))
                    .as("improvement with %d sibling file(s)", around.size())
                    .isGreaterThanOrEqualTo(minimum);
        }
    }

    @Test
    void theBaselineScoreDependsOnTheFilesAroundTheExercise() {
        RefactoringMetrics alone = measure(tree(STARTER));
        RefactoringMetrics withApplication = measure(tree(STARTER, file(APPLICATION_PATH, APPLICATION)));
        RefactoringMetrics withExample = measure(
                tree(STARTER, file(APPLICATION_PATH, APPLICATION), file(EXAMPLE_PATH, EXAMPLE)));

        // The complexity is averaged per file, so every trivial source that is not a test raises the
        // starter's score and the examples folder of the template counts like any other source.
        assertThat(alone.complexityScore()).isLessThan(withApplication.complexityScore());
        assertThat(withApplication.complexityScore()).isLessThan(withExample.complexityScore());
    }

    @Test
    void visibleTestsHiddenTestsAndTheReferenceNeverChangeTheMetrics() {
        List<WorkspaceFile> bare = tree(STARTER, file(APPLICATION_PATH, APPLICATION));
        List<WorkspaceFile> withTests = new ArrayList<>(bare);
        withTests.add(file(MODULE + "src/test/java/ar/edu/utn/visible/TicketPricerVisibleTest.java",
                "class TicketPricerVisibleTest { void a() { if (true) { if (true) { if (true) { } } } } }"));
        withTests.add(file("tests/src/test/java/ar/edu/utn/hidden/TicketPriceTableTest.java",
                "class TicketPriceTableTest { void a() { if (true) { if (true) { } } } }"));
        withTests.add(file("tests/reference/ar/edu/utn/tickets/TicketPricer.java", REFACTORED));
        withTests.add(file("tests/grading.yml", "schemaVersion: 1"));
        withTests.add(file(MODULE + "README.md", "# Statement"));

        assertThat(measure(withTests)).isEqualTo(measure(bare));
    }

    @Test
    void anUpperCaseConstantRegressesTheStyleAndMissesTheZeroRegressionPolicy() {
        String conventional = REFACTORED.replace("memberDiscountCents", "MEMBER_DISCOUNT_CENTS");
        List<WorkspaceFile> around = List.of(file(APPLICATION_PATH, APPLICATION));
        RefactoringMetrics before = measure(tree(STARTER, around.toArray(WorkspaceFile[]::new)));
        RefactoringMetrics camelCase = measure(tree(REFACTORED, around.toArray(WorkspaceFile[]::new)));
        RefactoringMetrics upperCase = measure(tree(conventional, around.toArray(WorkspaceFile[]::new)));

        // Standard Java naming for a constant is flagged by the analyzer's camelCase rule, so a correct
        // refactoring that extracts one loses style points under a policy that allows no regression.
        assertThat(upperCase.styleIssueCount()).isGreaterThan(camelCase.styleIssueCount());
        assertThat(styleRegression(before, upperCase)).isGreaterThan(samplePolicy().maxStyleRegressionPct());
        assertThat(styleRegression(before, camelCase)).isLessThanOrEqualTo(samplePolicy().maxStyleRegressionPct());
        assertThat(improvement(before, upperCase)).isGreaterThanOrEqualTo(samplePolicy().minComplexityImprovementPct());
    }

    @Test
    void anUnchangedSubmissionShowsNoImprovement() {
        List<WorkspaceFile> files = tree(STARTER, file(APPLICATION_PATH, APPLICATION));
        RefactoringMetrics before = measure(files);

        assertThat(improvement(before, measure(files))).isEqualByComparingTo("0");
        assertThat(improvement(before, measure(files))).isLessThan(samplePolicy().minComplexityImprovementPct());
    }
}
