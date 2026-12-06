package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every style criterion of the C# analyzer, with C# conventions: PascalCase types, methods and properties,
 * camelCase parameters, locals and fields, console output outside {@code Main} and MSTest-free samples.
 */
class CSharpStaticAnalyzerStyleChecksTest {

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
    void everyCheckPassesOnIdiomaticCSharp() {
        StaticAnalysisReport report = analyze(WELL_FORMED_SOURCE, StyleCheck.all());

        assertThat(report.getStyleIssues()).isEmpty();
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    @Test
    void namingAppliesTheConventionOfEachDeclarationKind() {
        String source = """
                public class badName
                {
                    private int BadField = 1;

                    public int badProperty { get; set; }

                    public void badMethod(int BadParameter)
                    {
                        int BadLocal = BadParameter + BadField + badProperty;
                        System.Console.WriteLine(BadLocal);
                    }
                }
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.NAMING);

        assertThat(report.getStyleIssues()).hasSize(6)
                .allSatisfy(item -> assertThat(item.category()).isEqualTo(CSharpStaticAnalyzer.CATEGORY_NAMING));
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(40));
    }

    @Test
    void namingDoesNotCountWhenTheRubricDoesNotSelectIt() {
        String source = """
                public class badName
                {
                    public void badMethod() { }
                }
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.LONG_METHOD);

        assertThat(report.getStyleIssues()).isEmpty();
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    @Test
    void aMethodOverThirtyLinesIsReported() {
        StringBuilder source = new StringBuilder("public class Long\n{\n    public void TooLong()\n    {\n");
        for (int index = 0; index < 31; index++) {
            source.append("        int value").append(index).append(" = ").append(index).append(";\n");
        }
        source.append("    }\n}\n");

        StaticAnalysisReport report = analyze(source.toString(), StyleCheck.LONG_METHOD);

        assertThat(report.getStyleIssues()).singleElement()
                .satisfies(item -> assertThat(item.category()).isEqualTo(CSharpStaticAnalyzer.CATEGORY_LONG_METHOD));
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(92));
    }

    @Test
    void aRepeatedLiteralIsReportedOnceAndShortLiteralsAreIgnored() {
        String source = """
                public class Duplicates
                {
                    public void First()
                    {
                        Log("duplicated");
                        Log("ab");
                    }

                    public void Second()
                    {
                        Log("duplicated");
                    }

                    private void Log(string text)
                    {
                        System.Console.WriteLine(text);
                    }
                }
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.DUPLICATE_LITERAL);

        assertThat(report.getStyleIssues()).singleElement().satisfies(item -> {
            assertThat(item.category()).isEqualTo(CSharpStaticAnalyzer.CATEGORY_DUPLICATE_LITERAL);
            assertThat(item.message()).contains("duplicated").contains("2");
        });
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(95));
    }

    @Test
    void aDeclaredVariableThatIsNeverReadIsReported() {
        String source = """
                public class Unused
                {
                    public int Compute(int value)
                    {
                        int unused = value;
                        int used = value;
                        return used;
                    }
                }
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.UNUSED_CODE);

        assertThat(report.getStyleIssues()).singleElement().satisfies(item -> {
            assertThat(item.category()).isEqualTo(CSharpStaticAnalyzer.CATEGORY_UNUSED_CODE);
            assertThat(item.message()).contains("unused");
        });
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(95));
    }

    @Test
    void emptyBroadAndCatchAllBlocksAreReportedAndASpecificCatchIsNot() {
        String source = """
                public class Catches
                {
                    public void Run()
                    {
                        try { Run(); } catch { }
                        try { Run(); } catch (System.Exception ex) { Handle(ex); }
                        try { Handle(""); } catch (InvalidOperationException ex) { }
                        try { Handle(""); } catch (FormatException ex) { Handle(ex); }
                    }

                    private void Handle(object value) { }
                }
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.EMPTY_OR_BROAD_CATCH);

        assertThat(report.getStyleIssues()).hasSize(3)
                .allSatisfy(item -> assertThat(item.category())
                        .isEqualTo(CSharpStaticAnalyzer.CATEGORY_BAD_CATCH));
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(76));
    }

    @Test
    void consoleOutputOutsideMainIsReportedOncePerMethod() {
        String source = """
                public class Printing
                {
                    public static void Main()
                    {
                        System.Console.WriteLine("allowed");
                    }

                    public void Report()
                    {
                        Console.Write("a");
                        System.Console.Error.WriteLine("b");
                    }
                }
                """;

        StaticAnalysisReport report = analyze(source, StyleCheck.SYSTEM_OUT_OUTSIDE_MAIN);

        assertThat(report.getStyleIssues()).singleElement().satisfies(item -> {
            assertThat(item.category()).isEqualTo(CSharpStaticAnalyzer.CATEGORY_CONSOLE);
            assertThat(item.method()).isEqualTo("Report");
            assertThat(item.message()).contains("2");
        });
        assertThat(report.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(95));
    }

    @Test
    void aTypeWithTooManyMethodsIsReportedButAnInterfaceIsNot() {
        StringBuilder source = new StringBuilder("public class Huge\n{\n");
        for (int index = 0; index < 16; index++) {
            source.append("    public void Method").append(index).append("() { }\n");
        }
        source.append("}\n");

        StaticAnalysisReport classReport = analyze(source.toString(), StyleCheck.LARGE_CLASS);
        assertThat(classReport.getStyleIssues()).singleElement()
                .satisfies(item -> assertThat(item.category()).isEqualTo(CSharpStaticAnalyzer.CATEGORY_LARGE_CLASS));
        assertThat(classReport.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(92));

        StringBuilder contract = new StringBuilder("public interface IBig\n{\n");
        for (int index = 0; index < 20; index++) {
            contract.append("    void Method").append(index).append("();\n");
        }
        contract.append("}\n");

        StaticAnalysisReport interfaceReport = analyze(contract.toString(), StyleCheck.LARGE_CLASS);
        assertThat(interfaceReport.getStyleIssues()).isEmpty();
        assertThat(interfaceReport.getStyleScore()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    private static StaticAnalysisReport analyze(String content, Set<StyleCheck> checks) {
        SourceFile file = SourceFile.builder().path("src/Exercise/Solution.cs").content(content).build();
        return new CSharpStaticAnalyzer().analyze(List.of(file), checks);
    }

    private static StaticAnalysisReport analyze(String content, StyleCheck... checks) {
        return analyze(content, Set.of(checks));
    }
}
