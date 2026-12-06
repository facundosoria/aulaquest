package ar.edu.utn.frc.tup.p4.criteria.check.csharp;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** The C# adapters over tree-sitter: a clean project and one known violation per criterion, exact results. */
class CSharpCriteriaTest {

    private static final String CLEAN = """
            using System;
            using System.Collections.Generic;

            namespace Clean
            {
                public sealed class Inventory
                {
                    private readonly List<string> products = new List<string>();

                    public Inventory(bool strict)
                    {
                        Strict = strict;
                    }

                    public bool Strict { get; }

                    public void Add(string product)
                    {
                        if (product == null)
                        {
                            throw new ArgumentNullException(nameof(product));
                        }
                        products.Add(product);
                    }

                    public int Count()
                    {
                        return products.Count;
                    }
                }
            }
            """;

    private static final String SHORT_FUNCTIONS = """
            namespace Challenge
            {
                public class Calculator
                {
                    public int Compute(int alpha, int beta, int gamma, int delta, int epsilon, int zeta)
                    {
                        int result = 0;
                        if (alpha > 0)
                        {
                            if (beta > 0)
                            {
                                if (gamma > 0)
                                {
                                    if (delta > 0)
                                    {
                                        result = alpha + beta + gamma + delta;
                                    }
                                }
                            }
                        }
                        return result + epsilon + zeta;
                    }
                }
            }
            """;

    private static final String NAMING = """
            namespace Challenge
            {
                public class shape
                {
                    public string name;

                    public void Compute_Value(int a)
                    {
                        int Value = a;
                    }
                }
            }
            """;

    private static final String DEAD_CODE = """
            namespace Challenge
            {
                public class Worker
                {
                    private int counter;
                    private readonly string label = "idle";

                    private void UnusedHelper()
                    {
                        int wasted = 1;
                    }

                    public void Run(int input)
                    {
                        int doubled = input * 2;
                    }
                }
            }
            """;

    private static final String ERRORS = """
            using System;

            namespace Challenge
            {
                public class Runner
                {
                    public void Run(int value)
                    {
                        try
                        {
                            value = value + 1;
                        }
                        catch
                        {
                        }

                        try
                        {
                            value = value - 1;
                        }
                        catch
                        {
                            value = 0;
                        }

                        try
                        {
                            value = value * 2;
                        }
                        catch (Exception problem)
                        {
                            throw new InvalidOperationException("failed");
                        }

                        throw new Exception("boom");
                    }
                }
            }
            """;

    private static final String DEBUG_CODE = """
            using System;
            using System.Diagnostics;

            namespace Challenge
            {
                public class Printer
                {
                    public static void Main(string[] args)
                    {
                        Console.WriteLine(args.Length);
                        Debug.WriteLine("starting");
                    }

                    public void Report(int value)
                    {
                        Console.WriteLine(value);
                    }
                }
            }
            """;

    private static final String RESPONSIBILITY = """
            namespace Challenge
            {
                public class Kitchen
                {
                    private int pots;
                    private int pans;
                    private int plates;
                    private int cups;

                    public void Wash() { }

                    public void Dry() { }

                    public void Stack() { }

                    public void Store() { }

                    public void Cook() { }
                }
            }
            """;

    private static final String OOP = """
            namespace Challenge
            {
                public interface IShape
                {
                    double Area();
                }

                public abstract class Shape : IShape
                {
                    public abstract double Area();
                }

                public sealed class Square : Shape
                {
                    public override double Area()
                    {
                        return 1;
                    }
                }
            }
            """;

    private static final String TESTS = """
            using Microsoft.VisualStudio.TestTools.UnitTesting;

            namespace Challenge
            {
                [TestClass]
                public class SquareTests
                {
                    [TestMethod]
                    public void AreaIsOne()
                    {
                        Assert.AreEqual(1, 1);
                    }

                    [TestMethod]
                    public void AreaIsPositive()
                    {
                    }

                    public void Helper()
                    {
                    }
                }
            }
            """;

    private final CriteriaConfiguration config = new CriteriaConfiguration();

    @Test
    void theCleanProjectScoresOneHundredWithoutEvidence() {
        for (CriterionCheck check : criteria()) {
            CriterionOutcome outcome = run(check, List.of(file("src/Inventory.cs", CLEAN)), Map.of());

            assertThat(outcome.status()).as(check.descriptor().id()).isEqualTo(CriterionStatus.COMPLETED);
            assertThat(outcome.score()).as(check.descriptor().id()).isEqualByComparingTo("100.00");
            assertThat(outcome.evidence()).as(check.descriptor().id()).isEmpty();
            assertThat(outcome.tool()).isEqualTo(CSharpProject.TOOL);
            assertThat(outcome.toolVersion()).isEqualTo(CSharpProject.version());
        }
    }

    @Test
    void shortFunctionsFlagsTheParametersAndTheNesting() {
        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), List.of(file("src/Calc.cs", SHORT_FUNCTIONS)),
                Map.of());

        assertThat(outcome.measures()).containsEntry("functions", "1")
                .containsEntry("functions_over_a_limit", "1");
        assertThat(outcome.score()).isEqualByComparingTo("0.00");
        assertThat(rules(outcome)).containsExactly("parameter_count", "nesting_depth");
        assertThat(summary(outcome)).containsExactly(
                "src/Calc.cs:5 parameter_count La función 'Compute' recibe 6 parámetros (máximo 4)",
                "src/Calc.cs:14 nesting_depth La función 'Compute' anida 4 niveles de control (máximo 3)");
    }

    @Test
    void shortFunctionsCountsStatementsAndComplexityAgainstTheLimits() {
        assertThat(run(config.shortFunctionsCriterion(), List.of(file("src/Calc.cs", SHORT_FUNCTIONS)),
                Map.of("max_params", 6, "max_nesting", 4)).score()).isEqualByComparingTo("100.00");

        CriterionOutcome strict = run(config.shortFunctionsCriterion(), List.of(file("src/Calc.cs", SHORT_FUNCTIONS)),
                Map.of("max_params", 6, "max_nesting", 4, "max_statements", 4, "max_complexity", 3));

        assertThat(strict.score()).isEqualByComparingTo("0.00");
        assertThat(rules(strict)).containsExactly("statement_count", "cyclomatic_complexity");
    }

    @Test
    void clearNamingFlagsConventionsAndShortNames() {
        CriterionOutcome outcome = run(config.clearNamingCriterion(), List.of(file("src/Shape.cs", NAMING)), Map.of());

        assertThat(outcome.measures()).containsEntry("declarations", "5")
                .containsEntry("declarations_with_a_problem", "4");
        assertThat(rules(outcome)).containsExactly("naming_convention", "naming_convention", "short_name",
                "naming_convention");
        assertThat(summary(outcome)).containsExactly(
                "src/Shape.cs:3 naming_convention El nombre 'shape' no sigue la convención (PascalCase para tipos)",
                "src/Shape.cs:7 naming_convention El nombre 'Compute_Value' no sigue la convención (PascalCase para "
                        + "métodos)",
                "src/Shape.cs:7 short_name El nombre 'a' es demasiado corto (mínimo 3 caracteres)",
                "src/Shape.cs:9 naming_convention El nombre 'Value' no sigue la convención (camelCase)");
        assertThat(outcome.score()).isEqualByComparingTo("20.00");

        Map<String, Object> lenient = Map.of("allowed_short_names", List.of("a"), "check_conventions", false);
        assertThat(run(config.clearNamingCriterion(), List.of(file("src/Shape.cs", NAMING)), lenient).score())
                .isEqualByComparingTo("100.00");
    }

    @Test
    void deadCodeIsPartialAndFindsUnusedFieldsVariablesMethodsAndParameters() {
        CriterionOutcome outcome = run(config.noDeadCodeCriterion(), List.of(file("src/Worker.cs", DEAD_CODE)),
                Map.of());

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(outcome.measures()).containsEntry("declarations", "6").containsEntry("unused", "5");
        assertThat(rules(outcome)).containsExactly("unused_field", "unused_field", "unused_method", "unused_variable",
                "unused_variable");
        assertThat(summary(outcome)).containsExactly(
                "src/Worker.cs:5 unused_field El atributo privado 'counter' nunca se usa",
                "src/Worker.cs:6 unused_field El atributo privado 'label' nunca se usa",
                "src/Worker.cs:8 unused_method El método privado 'UnusedHelper' nunca se llama",
                "src/Worker.cs:10 unused_variable La variable local 'wasted' nunca se usa",
                "src/Worker.cs:15 unused_variable La variable local 'doubled' nunca se usa");
        assertThat(outcome.score()).isEqualByComparingTo("16.67");
        assertThat(outcome.interpretation()).anyMatch(line -> line.contains("Cobertura parcial"));
    }

    @Test
    void errorHandlingFindsEmptyBroadLostCauseAndGenericThrows() {
        CriterionOutcome outcome = run(config.errorHandlingCriterion(), List.of(file("src/Runner.cs", ERRORS)),
                Map.of());

        assertThat(outcome.coverage()).isEqualTo(Applicability.APPLICABLE);
        assertThat(outcome.measures()).containsEntry("violations", "6");
        assertThat(rules(outcome)).containsExactly("catch_generic", "empty_catch", "catch_generic", "catch_generic",
                "preserve_stack_trace", "generic_throw");
        assertThat(outcome.score()).isEqualByComparingTo("0.00");
        assertThat(summary(outcome)).contains(
                "src/Runner.cs:13 catch_generic Un catch sin tipo captura cualquier excepción",
                "src/Runner.cs:13 empty_catch El bloque catch está vacío: el error se ignora en silencio",
                "src/Runner.cs:32 preserve_stack_trace Se lanza una excepción nueva sin pasarle la original como "
                        + "causa",
                "src/Runner.cs:35 generic_throw Se lanza una excepción genérica (throw new Exception); usá un tipo "
                        + "más específico");
    }

    @Test
    void errorHandlingFollowsTheParametersThatAreSwitchedOn() {
        List<SourceFile> files = List.of(file("src/Runner.cs", ERRORS));

        assertThat(run(config.errorHandlingCriterion(), files, Map.of("forbid_empty_catch", false,
                "forbid_catch_generic", false, "keep_stack_trace", false, "forbid_generic_throws", false)).status())
                .isEqualTo(CriterionStatus.NOT_APPLICABLE);
        CriterionOutcome onlyThrows = run(config.errorHandlingCriterion(), files,
                Map.of("forbid_empty_catch", false, "forbid_catch_generic", false, "keep_stack_trace", false));
        assertThat(rules(onlyThrows)).containsExactly("generic_throw");
        assertThat(onlyThrows.score()).isEqualByComparingTo("75.00");
    }

    @Test
    void debugCodeAcceptsTheOutputOfMainByDefault() {
        List<SourceFile> files = List.of(file("src/Printer.cs", DEBUG_CODE));

        CriterionOutcome lenient = run(config.noDebugCodeCriterion(), files, Map.of());
        assertThat(lenient.measures()).containsEntry("violations", "1");
        assertThat(rules(lenient)).containsExactly("console_output");
        assertThat(lenient.score()).isEqualByComparingTo("90.00");

        CriterionOutcome strict = run(config.noDebugCodeCriterion(), files, Map.of("allow_in_main", false));
        assertThat(strict.measures()).containsEntry("violations", "3");
        assertThat(rules(strict)).containsExactly("console_output", "debug_output", "console_output");
        assertThat(strict.score()).isEqualByComparingTo("70.00");
        assertThat(summary(strict)).contains(
                "src/Printer.cs:11 debug_output Quedó una escritura de depuración (Debug.WriteLine)");
    }

    @Test
    void singleResponsibilityIsPartialAndCountsMethodsAndFields() {
        CriterionOutcome outcome = run(config.singleResponsibilityCriterion(),
                List.of(file("src/Kitchen.cs", RESPONSIBILITY)), Map.of("max_methods", 3, "max_fields", 3));

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(outcome.measures()).containsEntry("classes", "1").containsEntry("classes_over_a_limit", "1");
        assertThat(rules(outcome)).containsExactly("too_many_methods", "too_many_fields");
        assertThat(outcome.score()).isEqualByComparingTo("0.00");
    }

    @Test
    void inheritanceIsPartialAndSeparatesInterfacesFromBases() {
        CriterionOutcome outcome = run(config.inheritancePolymorphismCriterion(), List.of(file("src/Shapes.cs", OOP)),
                Map.of("min_interfaces", 1, "min_abstract_classes", 1, "min_subclasses", 2,
                        "min_implementations", 1));

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(outcome.measures()).containsEntry("interfaces", "1").containsEntry("abstract_classes", "1")
                .containsEntry("subclasses", "1").containsEntry("implementations", "1");
        assertThat(outcome.score()).isEqualByComparingTo("87.50");
        assertThat(rules(outcome)).containsExactly("minimum_not_met");
        assertThat(summary(outcome)).containsExactly(
                "null:null minimum_not_met Se pedían al menos 2 clases que heredan de otra y hay 1");
        assertThat(config.inheritancePolymorphismCriterion().descriptor()
                .supportFor(ProgrammingLanguage.CSHARP).reason()).contains("interfaz");
    }

    @Test
    void studentTestsCountMSTestAttributes() {
        CriterionOutcome outcome = run(config.studentTestsCriterion(), List.of(file("src/SquareTests.cs", TESTS)),
                Map.of());

        assertThat(outcome.measures()).containsEntry("tests", "2").containsEntry("test_files", "1");
        assertThat(outcome.score()).isEqualByComparingTo("66.67");
        assertThat(rules(outcome)).containsExactly("minimum_not_met");

        assertThat(run(config.studentTestsCriterion(), List.of(file("src/SquareTests.cs", TESTS)),
                Map.of("min_tests", 2)).score()).isEqualByComparingTo("100.00");
    }

    @Test
    void aFileWithSyntaxErrorsLeavesTheCriterionPendingInsteadOfScoringIt() {
        List<SourceFile> files = List.of(file("src/Broken.cs",
                "namespace Broken\n{\n    public class Main\n    {\n        public void Run(int value)\n        {\n"
                        + "            int broken = ;\n        }\n    }\n}\n"));

        assertThat(CSharpProject.of(files).files()).singleElement()
                .satisfies(parsed -> assertThat(parsed.hasErrors()).isTrue());

        for (CriterionCheck check : criteria()) {
            assertThatCode(() -> run(check, files, Map.of())).as(check.descriptor().id()).doesNotThrowAnyException();
            CriterionOutcome outcome = run(check, files, Map.of());
            assertThat(outcome.status()).as(check.descriptor().id()).isEqualTo(CriterionStatus.PENDING);
            assertThat(outcome.score()).as(check.descriptor().id()).isNull();
            assertThat(outcome.reason()).as(check.descriptor().id()).contains("Broken.cs");
        }
    }

    @Test
    void aProjectWithoutCSharpDoesNotApply() {
        List<SourceFile> readme = List.of(file("README.md", "# hello"), file("Project.csproj", "<Project />"));

        for (CriterionCheck check : config.allChecks()) {
            assertThat(run(check, readme, Map.of()).status()).as(check.descriptor().id())
                    .isEqualTo(CriterionStatus.NOT_APPLICABLE);
        }
    }

    @Test
    void aProjectOverTheLimitsIsPending() {
        List<SourceFile> huge = new ArrayList<>();
        for (int index = 0; index <= CSharpProject.MAX_FILES; index++) {
            huge.add(file("F" + index + ".cs", "public class F" + index + " { }\n"));
        }

        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), huge, Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.score()).isNull();
        assertThat(outcome.reason()).contains(String.valueOf(CSharpProject.MAX_FILES));
    }

    @Test
    void aFileOverTheLimitIsPending() {
        String big = "public class Big { public void Run() { }\n//" + "x".repeat(CSharpProject.MAX_FILE_CHARACTERS)
                + "\n}\n";

        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), List.of(file("src/Big.cs", big)), Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.score()).isNull();
    }

    @Test
    void theSameInputGivesTheSameOutcomeWhateverTheFileOrder() {
        List<SourceFile> files = List.of(file("src/Runner.cs", ERRORS), file("src/Worker.cs", DEAD_CODE),
                file("src/Printer.cs", DEBUG_CODE));
        List<SourceFile> reversed = new ArrayList<>(files);
        java.util.Collections.reverse(reversed);

        for (CriterionCheck check : config.allChecks()) {
            assertThat(run(check, reversed, Map.of())).as(check.descriptor().id())
                    .isEqualTo(run(check, files, Map.of()));
        }
    }

    @Test
    void theTextCountAndProjectStructureCriteriaWorkForCSharp() {
        List<SourceFile> files = List.of(file("src/Program.cs", "public class Program { }\n"
                + "// Console.WriteLine(\"commented\");\n"));

        CriterionOutcome codeOnly = run(config.textCountCriterion(), files,
                Map.of("pattern", "Console.WriteLine", "max_count", 0, "include_comments", false));
        assertThat(codeOnly.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(codeOnly.measures()).containsEntry("count", "0").containsEntry("files_counted", "1");

        CriterionOutcome withComments = run(config.textCountCriterion(), files,
                Map.of("pattern", "Console.WriteLine", "max_count", 0, "include_comments", true));
        assertThat(withComments.measures()).containsEntry("count", "1");

        CriterionOutcome structure = run(config.projectStructureCriterion(), files,
                Map.of("required_files", List.of("src/*.cs"), "forbidden_files", List.of("bin/")));
        assertThat(structure.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(structure.score()).isEqualByComparingTo("100.00");
    }

    @Test
    void theCatalogAnnouncesWhatCSharpCoversAndLeavesJavaAndJavaScriptUntouched() {
        assertThat(config.shortFunctionsCriterion().descriptor().supportFor(ProgrammingLanguage.CSHARP)
                .applicability()).isEqualTo(Applicability.APPLICABLE);
        assertThat(config.noDeadCodeCriterion().descriptor().supportFor(ProgrammingLanguage.CSHARP)
                .applicability()).isEqualTo(Applicability.PARTIAL);
        assertThat(config.noDuplicatedCodeCriterion().descriptor().supportFor(ProgrammingLanguage.CSHARP)
                .applicability()).isEqualTo(Applicability.APPLICABLE);
        assertThat(config.textCountCriterion().descriptor().supportFor(ProgrammingLanguage.CSHARP)
                .applicability()).isEqualTo(Applicability.APPLICABLE);
        assertThat(config.projectStructureCriterion().descriptor().supportFor(ProgrammingLanguage.CSHARP)
                .applicability()).isEqualTo(Applicability.APPLICABLE);
        // TypeScript tiene lector ahora, pero una rúbrica guardada antes (sin revisión) lo sigue viendo sin soporte.
        assertThat(config.shortFunctionsCriterion().descriptor().supportFor(ProgrammingLanguage.TYPESCRIPT, null)
                .applicability()).isEqualTo(Applicability.NOT_APPLICABLE);
        assertThat(config.shortFunctionsCriterion().descriptor().supportFor(ProgrammingLanguage.JAVA)
                .applicability()).isEqualTo(Applicability.APPLICABLE);
    }

    private List<CriterionCheck> criteria() {
        return List.of(config.shortFunctionsCriterion(), config.singleResponsibilityCriterion(),
                config.clearNamingCriterion(), config.noDeadCodeCriterion(), config.errorHandlingCriterion(),
                config.noDebugCodeCriterion());
    }

    private CriterionOutcome run(CriterionCheck check, List<SourceFile> files, Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        return check.evaluate(new CheckInput(ProgrammingLanguage.CSHARP, files, params));
    }

    private List<String> rules(CriterionOutcome outcome) {
        return outcome.evidence().stream().map(evidence -> evidence.rule()).toList();
    }

    private List<String> summary(CriterionOutcome outcome) {
        return outcome.evidence().stream()
                .map(evidence -> evidence.file() + ":" + evidence.line() + " " + evidence.rule() + " "
                        + evidence.message()).toList();
    }

    private SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
