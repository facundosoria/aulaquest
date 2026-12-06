package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Complexity, nesting and antipattern metrics of the C# analyzer, plus what it does with source it cannot
 * read: it never throws and never invents a score.
 */
class CSharpStaticAnalyzerTest {

    private static final String METRICS_SOURCE = """
            public class Metrics
            {
                public void Simple()
                {
                    int value = 1;
                }

                public void Branchy(int value)
                {
                    if (value > 0) { }
                    if (value > 1) { }
                    if (value > 2) { }
                    if (value > 3) { }
                    if (value > 4) { }
                }

                public void Deep(int[][] values)
                {
                    foreach (int[] row in values)
                    {
                        for (int i = 0; i < row.Length; i++)
                        {
                            while (i > 0)
                            {
                                System.Console.WriteLine("deep");
                            }
                        }
                    }
                }
            }
            """;

    private static final String WELL_FORMED_SOURCE = """
            namespace Demo;

            public sealed class Greeter
            {
                private const string Prefix = "hello";
                private readonly int _count;

                public Greeter(int count)
                {
                    _count = count;
                }

                public string Describe(string name) => Prefix + name + _count;

                public static void Main()
                {
                    System.Console.WriteLine(new Greeter(1).Describe("you"));
                }
            }
            """;

    @Test
    void declaresItsLanguageAndCatalog() {
        CSharpStaticAnalyzer analyzer = new CSharpStaticAnalyzer();

        assertThat(analyzer.language()).isEqualTo(ProgrammingLanguage.CSHARP);
        assertThat(analyzer.styleCatalog()).containsExactly(StyleCheck.values());
        assertThat(analyzer.defaultStyleChecks()).containsExactly(StyleCheck.NAMING, StyleCheck.LONG_METHOD,
                StyleCheck.DUPLICATE_LITERAL);
        assertThat(analyzer.hasCalibratedPerformance()).isFalse();
    }

    @Test
    void measuresCyclomaticComplexityNestingAndTheTripleLoopAntipattern() {
        StaticAnalysisReport report = analyze(METRICS_SOURCE);

        assertThat(report.isParseFailure()).isFalse();
        assertThat(report.getUnavailableReason()).isNull();
        assertThat(report.getMaxNestingDepth()).isEqualTo(3);
        assertThat(report.getCyclomaticComplexity()).isEqualTo(3);
        assertThat(report.getComplexityScore()).isEqualByComparingTo(BigDecimal.valueOf(59.98));
        assertThat(report.getComplexityIssues()).extracting(FeedbackItem::category)
                .containsExactlyInAnyOrder(CSharpStaticAnalyzer.CATEGORY_NESTING,
                        CSharpStaticAnalyzer.CATEGORY_CYCLOMATIC, CSharpStaticAnalyzer.CATEGORY_TRIPLE_LOOP);
        assertThat(report.getComplexityFindings()).hasSize(3);
    }

    @Test
    void aStraightLineSolutionScoresFullComplexityAndStyle() {
        StaticAnalysisReport report = analyze(WELL_FORMED_SOURCE);

        assertThat(report.getComplexityScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
        assertThat(report.getCyclomaticComplexity()).isEqualTo(1);
        assertThat(report.getMaxNestingDepth()).isZero();
        assertThat(report.getComplexityIssues()).isEmpty();
        assertThat(report.getStyleIssues()).isEmpty();
    }

    @Test
    void aFileScopedNamespaceAndTopLevelStatementsAreReadAsTheEntryPoint() {
        String source = """
                namespace Exercise;

                public static class Solution
                {
                    public static int Add(int left, int right) => left + right;
                }

                int top = Solution.Add(1, 2);
                System.Console.WriteLine(top);
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.all());

        assertThat(report.isParseFailure()).isFalse();
        assertThat(report.getStyleIssues()).isEmpty();
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    @Test
    void topLevelStatementsAreMeasuredAsTheImplicitEntryPoint() {
        String source = """
                int total = 0;
                for (int index = 0; index < 10; index++)
                {
                    if (index > 2)
                    {
                        total++;
                    }
                }
                System.Console.WriteLine(total);
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.all());

        assertThat(report.getMaxNestingDepth()).isEqualTo(2);
        assertThat(report.getCyclomaticComplexity()).isEqualTo(3);
        assertThat(report.getComplexityScore()).isEqualByComparingTo(BigDecimal.valueOf(72));
        assertThat(report.getStyleIssues()).isEmpty();
    }

    @Test
    void topLevelTripleLoopsAreReportedAsTheAntipattern() {
        String source = """
                for (int first = 0; first < 3; first++)
                {
                    for (int second = 0; second < 3; second++)
                    {
                        for (int third = 0; third < 3; third++)
                        {
                            System.Console.WriteLine(first + second + third);
                        }
                    }
                }
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.all());

        assertThat(report.getComplexityIssues()).extracting(FeedbackItem::category)
                .contains(CSharpStaticAnalyzer.CATEGORY_TRIPLE_LOOP);
    }

    @Test
    void nonCSharpFilesAreIgnored() {
        List<SourceFile> files = List.of(
                source("src/Exercise/Exercise.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\"></Project>"),
                source("README.md", "# C#"),
                source("src/Exercise/Solution.cs", WELL_FORMED_SOURCE));

        CSharpStaticAnalyzer analyzer = new CSharpStaticAnalyzer();
        StaticAnalysisReport report = analyzer.analyze(files, StyleCheck.all());

        assertThat(report.getComplexityScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    @Test
    void invalidSourceIsNotApplicableInsteadOfAnInventedScore() {
        StaticAnalysisReport report = analyze("public class Broken { public void Run( { }");

        assertThat(report.isParseFailure()).isTrue();
        assertThat(report.getUnavailableReason()).isNotBlank();
        assertThat(report.getComplexityScore()).isNull();
        assertThat(report.getStyleScore()).isNull();
        assertThat(report.getComplexityIssues()).singleElement()
                .satisfies(item -> assertThat(item.category())
                        .isEqualTo(CSharpStaticAnalyzer.CATEGORY_ANALYSIS_UNAVAILABLE));
    }

    @Test
    void hostileSourceNeverThrowsAndNeverGetsAScore() {
        List<String> hostile = List.of(
                "}{ ][ random bytes \u0000\u0001 not C# at all",
                "public class A { void B() { if ( } }",
                "class C { string s = \"unterminated; }");

        for (String source : hostile) {
            StaticAnalysisReport report = analyze(source);
            assertThat(report.getUnavailableReason()).as("source: %s", source).isNotNull();
            assertThat(report.getComplexityScore()).isNull();
            assertThat(report.getStyleScore()).isNull();
        }
    }

    @Test
    void aSolutionWithoutCSharpSourceIsNotApplicableWithAReason() {
        CSharpStaticAnalyzer analyzer = new CSharpStaticAnalyzer();

        StaticAnalysisReport noFiles = analyzer.analyze(List.of());
        StaticAnalysisReport onlyProject = analyzer.analyze(List.of(source("src/Exercise/Exercise.csproj", "<Project/>")));

        assertThat(noFiles.getUnavailableReason()).isNotBlank();
        assertThat(onlyProject.getUnavailableReason()).isNotBlank();
        assertThat(noFiles.getComplexityScore()).isNull();
        assertThat(onlyProject.getStyleScore()).isNull();
    }

    @Test
    void tooManyFilesAreNotApplicableInsteadOfAScore() {
        List<SourceFile> files = new ArrayList<>();
        for (int index = 0; index <= ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject.MAX_FILES;
                index++) {
            files.add(source("src/File" + index + ".cs", "public class File" + index + " { }"));
        }

        StaticAnalysisReport report = new CSharpStaticAnalyzer().analyze(files);

        assertThat(report.getUnavailableReason()).contains("C# files");
        assertThat(report.getComplexityScore()).isNull();
    }

    @Test
    void aFileOverTheSizeLimitIsNotApplicableInsteadOfAScore() {
        String huge = "a".repeat(ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp.CSharpProject
                .MAX_FILE_CHARACTERS + 1);

        StaticAnalysisReport report = analyze(huge);

        assertThat(report.getUnavailableReason()).contains("characters");
        assertThat(report.getStyleScore()).isNull();
    }

    @Test
    void aRuntimeFailureOfTheGrammarIsReportedAsNotApplicable() {
        StaticAnalysisReport report = new CSharpStaticAnalyzer().analyze(null);

        assertThat(report.getUnavailableReason()).isNotBlank();
        assertThat(report.getComplexityScore()).isNull();
    }

    private static StaticAnalysisReport analyze(String content, StyleCheck... checks) {
        return analyze(List.of(source("src/Exercise/Solution.cs", content)), checks);
    }

    private static StaticAnalysisReport analyze(List<SourceFile> files, StyleCheck... checks) {
        return new CSharpStaticAnalyzer().analyze(files, checks.length == 0 ? StyleCheck.defaults()
                : Set.of(checks));
    }

    private static StaticAnalysisReport analyze(String content, Set<StyleCheck> checks) {
        return analyze(List.of(source("src/Exercise/Solution.cs", content)), checks.toArray(StyleCheck[]::new));
    }

    private static SourceFile source(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
