package ar.edu.utn.frc.tup.p4.criteria.check.js;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The JavaScript adapters over tree-sitter: a clean project and one with known violations, exact results. */
class JsCriteriaTest {

    private static final String APP = "src/app.js";
    private static final String MAIN = "src/main.js";

    private static final String CLEAN_INVENTORY = """
            export class Inventory {
              constructor() {
                this.products = [];
              }

              add(product) {
                if (!product) {
                  throw new Error('The product needs a name');
                }
                this.products.push(product);
              }

              count() {
                return this.products.length;
              }
            }

            export function describeAll(items) {
              return items.map((item) => item.name).join(';');
            }
            """;

    private static final String CLEAN_MAIN = """
            import { Inventory, describeAll } from './inventory.js';

            const inventory = new Inventory();
            inventory.add({ name: 'pencil' });
            export const total = inventory.count();
            export const text = describeAll([{ name: 'a' }]);
            """;

    private static final String VIOLATIONS = """
            import { unusedHelper } from './helper.js';
            import fs from 'fs';
            const tmp = 5;
            function compute(a, b, c, d, e, f) {
              var r = 0;
              if (a > 0) {
                if (b > 0) {
                  if (c > 0) {
                    if (d > 0) {
                      r = a + b + c + d;
                    }
                  }
                }
              }
              console.log('debug', r);
              return r;
            }
            function BadName() {
            }
            function neverCalled() {
              return fs;
            }
            try {
              compute(1, 2, 3, 4, 5, 6);
            } catch (error) {
            }
            class shape {
              area() {
                throw 'not implemented';
              }
            }
            compute(1, 2, 3, 4, 5, 6);
            """;

    private final CriteriaConfiguration config = new CriteriaConfiguration();

    @Test
    void theCleanProjectScoresOneHundredWithoutEvidence() {
        for (CriterionCheck check : criteria()) {
            CriterionOutcome outcome = run(check, clean(), Map.of());

            assertThat(outcome.status()).as(check.descriptor().id()).isEqualTo(CriterionStatus.COMPLETED);
            assertThat(outcome.score()).as(check.descriptor().id()).isEqualByComparingTo("100.00");
            assertThat(outcome.evidence()).as(check.descriptor().id()).isEmpty();
            assertThat(outcome.tool()).isEqualTo("tree-sitter");
            assertThat(outcome.toolVersion()).isEqualTo(JsProject.version());
        }
    }

    @Test
    void clearNamingAcceptsAnExportedUpperCaseConstantButNotAnUpperCaseVariable() {
        List<SourceFile> files = List.of(file("src/limits.js", """
                export const MAX_ITEMS = 5;
                const DEFAULT_LABEL = 'item';
                export let COUNTER = 0;
                export function limit(count) { return Math.min(count, MAX_ITEMS, DEFAULT_LABEL.length); }
                """));

        CriterionOutcome outcome = run(config.clearNamingCriterion(), files, Map.of());

        assertThat(summary(outcome)).containsExactly(
                "src/limits.js:3 naming_convention El nombre 'COUNTER' no sigue la convención (camelCase)");
    }

    @Test
    void shortFunctionsFlagsTheParametersAndTheNesting() {
        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), violations(), Map.of());

        assertThat(outcome.measures()).containsEntry("functions", "4").containsEntry("functions_over_a_limit", "1");
        assertThat(outcome.score()).isEqualByComparingTo("75.00");
        assertThat(summary(outcome)).containsExactly(
                APP + ":4 parameter_count La función 'compute' recibe 6 parámetros (máximo 4)",
                APP + ":9 nesting_depth La función 'compute' anida 4 niveles de control (máximo 3)");
    }

    @Test
    void shortFunctionsCountsStatementsAndComplexityAgainstTheLimits() {
        String body = "function pick(a) {\n" + "  const v = 0;\n".repeat(5) + "  if (a > 1) { return 1; }\n"
                + "  if (a > 2) { return 2; }\n  return a > 3 && a < 9 ? 3 : v;\n}\n";
        List<SourceFile> files = List.of(file("src/pick.js", body));

        assertThat(run(config.shortFunctionsCriterion(), files, Map.of("max_statements", 12, "max_complexity", 5))
                .score()).isEqualByComparingTo("100.00");
        CriterionOutcome strict = run(config.shortFunctionsCriterion(), files,
                Map.of("max_statements", 8, "max_complexity", 4));
        assertThat(strict.score()).isEqualByComparingTo("0.00");
        assertThat(summary(strict)).containsExactly(
                "src/pick.js:1 statement_count La función 'pick' tiene 11 sentencias (máximo 8)",
                "src/pick.js:1 cyclomatic_complexity La función 'pick' tiene complejidad ciclomática 5 (máximo 4)");
    }

    @Test
    void clearNamingFlagsConventionsAndShortNames() {
        CriterionOutcome outcome = run(config.clearNamingCriterion(), violations(), Map.of());

        assertThat(summary(outcome)).contains(
                APP + ":4 short_name El nombre 'a' es demasiado corto (mínimo 3 caracteres)",
                APP + ":18 naming_convention El nombre 'BadName' no sigue la convención (camelCase)",
                APP + ":27 naming_convention El nombre 'shape' no sigue la convención (PascalCase)");
        assertThat(outcome.score()).isLessThan(java.math.BigDecimal.valueOf(100));
        Map<String, Object> lenient = Map.of("allowed_short_names", List.of("a", "b", "c", "d", "e", "f", "r"),
                "check_conventions", false);
        assertThat(run(config.clearNamingCriterion(), violations(), lenient).score()).isEqualByComparingTo("100.00");
    }

    @Test
    void deadCodeIsPartialAndFindsUnusedImportsVariablesAndFunctions() {
        CriterionOutcome outcome = run(config.noDeadCodeCriterion(), violations(), Map.of());

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(summary(outcome)).containsExactly(
                APP + ":1 unused_import El import 'unusedHelper' nunca se usa",
                APP + ":3 unused_variable La variable 'tmp' nunca se usa",
                APP + ":18 unused_function La función 'BadName' nunca se llama",
                APP + ":20 unused_function La función 'neverCalled' nunca se llama");
        assertThat(outcome.interpretation()).anyMatch(line -> line.contains("Cobertura parcial"));
    }

    @Test
    void errorHandlingIsPartialAndFindsEmptyCatchesAndStringThrows() {
        CriterionOutcome outcome = run(config.errorHandlingCriterion(), violations(), Map.of());

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(outcome.score()).isEqualByComparingTo("50.00");
        assertThat(summary(outcome)).containsExactly(
                APP + ":25 empty_catch El bloque catch está vacío: el error se ignora en silencio",
                APP + ":29 throw_string Se lanza un texto en vez de un Error; así se pierde la traza");
    }

    @Test
    void debugCodeFindsConsoleOutputAndDebuggerStatements() {
        List<SourceFile> files = List.of(file("src/d.js", "console.log('a');\nconsole.error('kept');\ndebugger;\n"
                + "console.table([1]);\n"));

        CriterionOutcome outcome = run(config.noDebugCodeCriterion(), files, Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("70.00");
        assertThat(summary(outcome)).containsExactly(
                "src/d.js:1 console_output Hay una salida por consola (console.log) que parece de depuración",
                "src/d.js:3 debugger Quedó una sentencia debugger",
                "src/d.js:4 console_output Hay una salida por consola (console.table) que parece de depuración");
    }

    @Test
    void singleResponsibilityCountsMethodsAndFieldsOfClasses() {
        StringBuilder methods = new StringBuilder("class Big {\n  constructor() {\n    this.a1 = 1;\n    this.a2 = 2;\n"
                + "    this.a3 = 3;\n    this.a4 = 4;\n  }\n");
        for (int index = 0; index < 5; index++) {
            methods.append("  m").append(index).append("() { return 1; }\n");
        }
        methods.append("}\n");
        List<SourceFile> files = List.of(file("src/big.js", methods.toString()));

        CriterionOutcome outcome = run(config.singleResponsibilityCriterion(), files,
                Map.of("max_methods", 3, "max_fields", 3));

        assertThat(outcome.score()).isEqualByComparingTo("0.00");
        assertThat(summary(outcome)).containsExactly(
                "src/big.js:1 too_many_methods La clase 'Big' declara más de 3 métodos",
                "src/big.js:1 too_many_fields La clase 'Big' tiene más de 3 atributos");
        assertThat(run(config.singleResponsibilityCriterion(), clean(), Map.of()).measures())
                .containsEntry("classes", "1");
    }

    @Test
    void inheritanceIsPartialAndCountsOnlyExtends() {
        List<SourceFile> files = List.of(file("src/a.js", "class A {}\nclass B extends A {}\nclass C extends A {}\n"));

        CriterionOutcome outcome = run(config.inheritancePolymorphismCriterion(), files, Map.of("min_subclasses", 4));

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(outcome.score()).isEqualByComparingTo("50.00");
        assertThat(outcome.measures()).containsEntry("subclasses", "2");
        assertThat(config.inheritancePolymorphismCriterion().descriptor().supportFor(ProgrammingLanguage.JAVASCRIPT)
                .reason()).contains("interfaces");
    }

    @Test
    void studentTestsCountItAndTestCalls() {
        String spec = "describe('x', () => {\n  it('a', () => {});\n  it.only('b', () => {});\n"
                + "  test('c', () => {});\n});\nfoo('not a test');\n";

        CriterionOutcome outcome = run(config.studentTestsCriterion(), List.of(file("src/x.test.js", spec)),
                Map.of("min_tests", 4));

        assertThat(outcome.measures()).containsEntry("tests", "3").containsEntry("test_files", "1");
        assertThat(outcome.score()).isEqualByComparingTo("75.00");
    }

    @Test
    void nonAsciiIdentifiersAreReadByTheirBytes() {
        List<SourceFile> files = List.of(file("src/n.js", "const año = 1;\nfunction función(parámetro) {\n"
                + "  return año + parámetro;\n}\nfunción(1);\n"));

        CriterionOutcome outcome = run(config.noDeadCodeCriterion(), files, Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("100.00");
    }

    @Test
    void aFileWithSyntaxErrorsIsStillReadAndSaidSo() {
        List<SourceFile> files = List.of(file("src/b.js", "function ok() { return 1; }\nfunction broken( {\n"));

        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), files, Map.of());

        assertThat(outcome.interpretation()).anyMatch(line -> line.contains("errores de sintaxis"));
    }

    @Test
    void theSameInputGivesTheSameOutcomeWhateverTheFileOrder() {
        List<SourceFile> reversed = new ArrayList<>(violations());
        java.util.Collections.reverse(reversed);

        for (CriterionCheck check : criteria()) {
            assertThat(run(check, reversed, Map.of())).isEqualTo(run(check, violations(), Map.of()));
        }
    }

    @Test
    void aProjectWithoutJavaScriptDoesNotApply() {
        List<SourceFile> readme = List.of(file("README.md", "# hola"));

        for (CriterionCheck check : criteria()) {
            assertThat(run(check, readme, Map.of()).status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
        }
    }

    @Test
    void aProjectOverTheLimitsIsPending() {
        List<SourceFile> huge = new ArrayList<>();
        for (int index = 0; index <= JsProject.MAX_FILES; index++) {
            huge.add(file("f" + index + ".js", "let a = 1;\n"));
        }

        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), huge, Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.score()).isNull();
    }

    @Test
    void theCatalogAnnouncesWhatJavaScriptCoversAndWhatTypeScriptHadBeforeItWasRead() {
        assertThat(config.noDeadCodeCriterion().descriptor().supportFor(ProgrammingLanguage.JAVASCRIPT)
                .applicability()).isEqualTo(Applicability.PARTIAL);
        assertThat(config.shortFunctionsCriterion().descriptor().supportFor(ProgrammingLanguage.JAVASCRIPT)
                .applicability()).isEqualTo(Applicability.APPLICABLE);
        // TypeScript tiene lector ahora, pero una rúbrica guardada antes (sin revisión) lo sigue viendo sin soporte.
        assertThat(config.shortFunctionsCriterion().descriptor().supportFor(ProgrammingLanguage.TYPESCRIPT)
                .applicability()).isEqualTo(Applicability.APPLICABLE);
        assertThat(config.shortFunctionsCriterion().descriptor().supportFor(ProgrammingLanguage.TYPESCRIPT, null)
                .applicability()).isEqualTo(Applicability.NOT_APPLICABLE);
    }

    private List<CriterionCheck> criteria() {
        return List.of(config.shortFunctionsCriterion(), config.singleResponsibilityCriterion(),
                config.clearNamingCriterion(), config.noDeadCodeCriterion(), config.errorHandlingCriterion(),
                config.noDebugCodeCriterion());
    }

    /** The clean fixture, shared with the Phase 0 golden report. */
    static List<SourceFile> clean() {
        return List.of(file("src/inventory.js", CLEAN_INVENTORY), file(MAIN, CLEAN_MAIN));
    }

    /** The fixture with known violations, shared with the Phase 0 golden report. */
    static List<SourceFile> violations() {
        return List.of(file(APP, VIOLATIONS));
    }

    private CriterionOutcome run(CriterionCheck check, List<SourceFile> files, Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        return check.evaluate(new CheckInput(ProgrammingLanguage.JAVASCRIPT, files, params));
    }

    private List<String> summary(CriterionOutcome outcome) {
        return outcome.evidence().stream()
                .map(evidence -> evidence.file() + ":" + evidence.line() + " " + evidence.rule() + " "
                        + evidence.message()).toList();
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
