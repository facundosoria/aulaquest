package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.CSharpStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringComparison;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The metrics of a C# refactoring project, measured by the real analyzer over the sources of the console layout only.
 * The starter and the reference are the ones of the sample the authoring editor loads (the ticket price table), so
 * this is the proof that its policy can be met.
 */
class RefactoringAnalyzerCSharpTest {

    private static final RefactoringAnalyzer ANALYZER = new RefactoringAnalyzer(
            new RefactoringStaticAnalysis(List.of(new CSharpStaticAnalyzer())));

    /** Threshold of the sample policy: {@code maintainability.complexity.min_improvement_pct}. */
    private static final BigDecimal MIN_IMPROVEMENT_PCT = BigDecimal.valueOf(25);

    private static final String SOURCE_PATH = "src/Exercise/TicketPricer.cs";

    private static final String STARTER = starter();

    private static final String REFERENCE = """
            namespace Exercise;

            // Reference refactoring: same prices, one base price and two adjustments.
            public static class TicketPricer
            {
                private const int ChildAgeLimit = 12;
                private const int SeniorAge = 65;
                private const int MemberDiscountCents = 100;

                public static int PriceCents(int age, bool student, bool weekend, bool member)
                {
                    if (age < 0)
                    {
                        throw new ArgumentException("The age cannot be negative", nameof(age));
                    }
                    var price = BasePriceCents(age, student);
                    if (weekend)
                    {
                        price += WeekendSurchargeCents(age);
                    }
                    return member ? price - MemberDiscountCents : price;
                }

                private static int BasePriceCents(int age, bool student)
                {
                    if (age < ChildAgeLimit)
                    {
                        return 600;
                    }
                    if (age >= SeniorAge)
                    {
                        return 800;
                    }
                    return student ? 900 : 1200;
                }

                private static bool HasReducedFare(int age) => age < ChildAgeLimit || age >= SeniorAge;

                private static int WeekendSurchargeCents(int age) => HasReducedFare(age) ? 100 : 200;
            }
            """;

    private static final String NESTED_TEST = """
            namespace Exercise.Hidden;

            public sealed class TicketPriceTableTests
            {
                public void Nested()
                {
                    if (true) { if (true) { if (true) { if (true) { } } } }
                }
            }
            """;

    private static String starter() {
        StringBuilder source = new StringBuilder("""
                namespace Exercise;

                // Prices a ticket in cents. The behavior is correct; the code is the part that has to improve.
                public static class TicketPricer
                {
                    // Returns the price of a ticket. A negative age is rejected.
                    public static int PriceCents(int age, bool student, bool weekend, bool member)
                    {
                        if (age < 0)
                        {
                            throw new ArgumentException("The age cannot be negative", nameof(age));
                        }
                        int price;
                        if (member)
                        {
                            if (weekend)
                            {
                                price = ListPriceCents(age, student, true) - 100;
                            }
                            else
                            {
                                price = ListPriceCents(age, student, false) - 100;
                            }
                        }
                        else
                        {
                            if (weekend)
                            {
                                price = ListPriceCents(age, student, true);
                            }
                            else
                            {
                                price = ListPriceCents(age, student, false);
                            }
                        }
                        return price;
                    }

                    // Price before the member discount.
                    private static int ListPriceCents(int age, bool student, bool weekend)
                    {
                        int price;
                """);
        source.append(category("if (age < 12)", 600, 100));
        source.append(category("else if (age >= 65)", 800, 100));
        source.append(category("else if (student)", 900, 200));
        source.append(category("else", 1200, 200));
        source.append("        return price;\n    }\n}\n");
        return source.toString();
    }

    private static String category(String condition, int base, int surcharge) {
        return """
                        %1$s
                        {
                            if (weekend)
                            {
                                price = %2$d + %3$d;
                            }
                            else
                            {
                                price = %2$d;
                            }
                        }
                """.formatted(condition, base, surcharge);
    }

    private static Optional<RefactoringMetrics> metrics(WorkspaceFile... files) {
        return ANALYZER.metrics(ProgrammingLanguage.CSHARP, CSharpProjectLayout.INSTANCE, StyleCheck.defaults(),
                List.of(files));
    }

    private static RefactoringMetrics measured(String source, WorkspaceFile... extra) {
        List<WorkspaceFile> files = new ArrayList<>(List.of(new WorkspaceFile(SOURCE_PATH, source)));
        files.addAll(List.of(extra));
        return metrics(files.toArray(WorkspaceFile[]::new)).orElseThrow();
    }

    @Test
    void measuresTheStarterOfTheSample() {
        RefactoringMetrics starter = measured(STARTER);

        assertThat(starter.complexityScore()).isNotNull();
        assertThat(starter.styleScore()).isNotNull();
        assertThat(starter.maxNestingDepth()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void theUnchangedStarterDoesNotMeetThePolicy() {
        RefactoringMetrics starter = measured(STARTER);

        assertThat(RefactoringComparison.complexityImprovementPct(starter.complexityScore(),
                starter.complexityScore())).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void theReferenceOfTheSampleMeetsItsPolicyWithoutAStyleRegression() {
        RefactoringMetrics starter = measured(STARTER);
        RefactoringMetrics reference = measured(REFERENCE);

        assertThat(RefactoringComparison.complexityImprovementPct(starter.complexityScore(),
                reference.complexityScore())).isGreaterThanOrEqualTo(MIN_IMPROVEMENT_PCT);
        assertThat(RefactoringComparison.styleRegressionPct(starter.styleScore(), reference.styleScore()))
                .isLessThanOrEqualTo(BigDecimal.ZERO);
    }

    @Test
    void theBaselineOfTheSampleLeavesRoomToMeasureAnImprovement() {
        // A baseline clamped at zero would turn any change into a huge percentage (the denominator floor is one).
        assertThat(measured(STARTER).complexityScore()).isEqualByComparingTo("35.00");
        assertThat(measured(REFERENCE).complexityScore()).isEqualByComparingTo("80.00");
    }

    @Test
    void testsReferenceAndBuildFilesDoNotChangeTheMetrics() {
        RefactoringMetrics alone = measured(STARTER);

        assertThat(measured(STARTER,
                new WorkspaceFile("visible/TicketPricerTests.cs", NESTED_TEST),
                new WorkspaceFile("tests/hidden/TicketPriceTableTests.cs", NESTED_TEST),
                new WorkspaceFile("tests/reference/TicketPricer.cs", REFERENCE),
                new WorkspaceFile("src/Exercise/Exercise.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\" />"),
                new WorkspaceFile("src/Exercise/packages.lock.json", "{}"),
                new WorkspaceFile("global.json", "{}"))).isEqualTo(alone);
    }

    @Test
    void aProjectWithNoCSharpSourceHasNoMetricsInsteadOfAPerfectScore() {
        assertThat(metrics(new WorkspaceFile("visible/TicketPricerTests.cs", NESTED_TEST),
                new WorkspaceFile("tests/hidden/TicketPriceTableTests.cs", NESTED_TEST))).isEmpty();
    }

    @Test
    void aSourceWithSyntaxErrorsHasNoMetrics() {
        assertThat(metrics(new WorkspaceFile(SOURCE_PATH, "namespace Exercise; public class { int ( }")))
                .isEmpty();
    }
}
