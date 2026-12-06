package ar.edu.utn.frc.tup.p4.criteria.check.js;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriterionResult;
import ar.edu.utn.frc.tup.p4.criteria.golden.CoverageFixtures;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Los criterios de calidad leídos en TypeScript: cada uno sobre código Angular típico y sobre variantes que
 * ejercitan lo que TypeScript agrega a JavaScript (interfaces, clases abstractas, parámetros tipados y
 * propiedades de constructor).
 */
class TsCriteriaTest {

    private static final String SPEC = """
            import { StudentsComponent } from './students.component';

            describe('StudentsComponent', () => {
              it('lists the students', () => {
                expect(new StudentsComponent(null as any)).toBeTruthy();
              });

              it('starts empty', () => {
                expect(true).toBe(true);
              });
            });
            """;

    private static final String SHAPES = """
            export interface Shape {
              area(): number;
            }

            export abstract class Base implements Shape {
              abstract area(): number;
            }

            export class Circle extends Base {
              constructor(private readonly radius: number) {
                super();
              }

              area(): number {
                return Math.PI * this.radius * this.radius;
              }
            }
            """;

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    @Test
    void shortFunctionsMeasuresTypedMethodsOfAnAngularComponent() {
        CriterionOutcome outcome = run("short_functions", CoverageFixtures.typescript(), Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.coverage()).isEqualTo(Applicability.APPLICABLE);
        assertThat(summary(outcome)).anyMatch(line -> line.contains("La función 'processAll' recibe 6 parámetros"))
                .anyMatch(line -> line.contains("La función 'processAll' anida 5 niveles"));
        assertThat(outcome.score()).isLessThan(java.math.BigDecimal.valueOf(100));
    }

    @Test
    void clearNamingReadsTypedParametersAndIgnoresTheConstructorShorthandThatIsReadable() {
        CriterionOutcome outcome = run("clear_naming", CoverageFixtures.typescript(), Map.of());

        assertThat(summary(outcome)).anyMatch(line -> line.contains("El nombre 'a' es demasiado corto"))
                .noneMatch(line -> line.contains("'service'") || line.contains("'StudentsComponent'"));
    }

    @Test
    void deadCodeSeesAnUnusedImportButNotATypeOnlyUse() {
        List<SourceFile> files = List.of(file("src/a.ts", """
                import { Observable } from 'rxjs';
                import { Unused } from './unused';

                export function list(): Observable<string[]> {
                  throw new Error('todo');
                }
                """));

        CriterionOutcome outcome = run("no_dead_code", files, Map.of());

        assertThat(summary(outcome)).anyMatch(line -> line.contains("El import 'Unused' nunca se usa"))
                .noneMatch(line -> line.contains("'Observable'"));
    }

    @Test
    void errorHandlingFlagsAnEmptyCatchAndAThrownString() {
        List<SourceFile> files = List.of(file("src/a.ts", """
                export function risky(value: number): number {
                  try {
                    return 10 / value;
                  } catch (error) {
                  }
                  throw 'invalid';
                }
                """));

        CriterionOutcome outcome = run("error_handling", files, Map.of());

        assertThat(outcome.coverage()).isEqualTo(Applicability.PARTIAL);
        assertThat(summary(outcome)).anyMatch(line -> line.contains("El bloque catch está vacío"))
                .anyMatch(line -> line.contains("Se lanza un texto en vez de un Error"));
    }

    @Test
    void debugCodeFlagsConsoleCallsInsideSubscribeCallbacks() {
        CriterionOutcome outcome = run("no_debug_code", CoverageFixtures.typescript(), Map.of());

        assertThat(summary(outcome)).anyMatch(line -> line.contains("console.log"));
    }

    @Test
    void inheritanceCountsInterfacesAbstractClassesSubclassesAndImplementations() {
        CriterionOutcome outcome = run("inheritance_polymorphism", List.of(file("src/shapes.ts", SHAPES)),
                Map.of("min_interfaces", 1, "min_abstract_classes", 1, "min_subclasses", 1, "min_implementations", 1));

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.coverage()).isEqualTo(Applicability.APPLICABLE);
        assertThat(outcome.score()).isEqualByComparingTo("100");
        assertThat(outcome.measures()).containsEntry("interfaces", "1").containsEntry("abstract_classes", "1")
                .containsEntry("subclasses", "1").containsEntry("implementations", "1");
    }

    @Test
    void inheritanceReportsWhatIsMissing() {
        CriterionOutcome outcome = run("inheritance_polymorphism",
                List.of(file("src/a.ts", "export class Plain { run(): void {} }\n")),
                Map.of("min_interfaces", 1, "min_subclasses", 1));

        assertThat(outcome.score()).isEqualByComparingTo("0");
        assertThat(summary(outcome)).anyMatch(line -> line.contains("Se pedían al menos 1 interfaces y hay 0"));
    }

    @Test
    void studentTestsCountsJasmineAndJestBlocksInSpecFiles() {
        List<SourceFile> files = new ArrayList<>(CoverageFixtures.typescript());
        files.add(file("src/app/students.component.spec.ts", SPEC));

        CriterionOutcome outcome = run("student_tests", files, Map.of("min_tests", 2));

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.score()).isEqualByComparingTo("100");
        assertThat(outcome.measures()).containsEntry("tests", "2");
    }

    @Test
    void singleResponsibilityCountsTheConstructorShorthandAsFields() {
        List<SourceFile> files = List.of(file("src/big.ts", """
                export class Big {
                  constructor(private first: string, private second: string) {}
                }
                """));

        CriterionOutcome outcome = run("single_responsibility", files, Map.of("max_fields", 1));

        assertThat(outcome.measures()).containsEntry("classes", "1").containsEntry("classes_over_a_limit", "1");
        assertThat(summary(outcome)).anyMatch(line -> line.contains("Big"));
    }

    @Test
    void declarationFilesAreNotRead() {
        List<SourceFile> files = List.of(file("src/types.d.ts", "declare function f(a: number): void;\n"));

        assertThat(run("short_functions", files, Map.of()).status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void aFileWithSyntaxErrorsIsReadAsFarAsPossibleAndSaysSo() {
        List<SourceFile> files = List.of(file("src/broken.ts", "export function ok(): number { return 1; }\n"
                + "export function broken( {\n"));

        CriterionOutcome outcome = run("short_functions", files, Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(String.join("\n", outcome.interpretation())).contains("Archivos con errores de sintaxis");
    }

    @Test
    void aRubricWrittenNowMeasuresTypeScriptAndAStoredOneKeepsItsCriteriaOut() {
        CriteriaEvaluator evaluator = new CriteriaEvaluator(catalog);
        List<String> ids = List.of("short_functions", "clear_naming", "no_dead_code", "error_handling",
                "no_debug_code", "inheritance_polymorphism", "single_responsibility", "student_tests");

        CriteriaReport current = evaluator.evaluate(CoverageFixtures.typescript(), ProgrammingLanguage.TYPESCRIPT,
                block(ids, ApplicabilityRevision.CURRENT));
        CriteriaReport stored = evaluator.evaluate(CoverageFixtures.typescript(), ProgrammingLanguage.TYPESCRIPT,
                block(ids, null));

        assertThat(current.results()).extracting(CriterionResult::status)
                .doesNotContain(CriterionStatus.NOT_APPLICABLE, CriterionStatus.PENDING);
        assertThat(stored.results()).extracting(CriterionResult::status)
                .containsOnly(CriterionStatus.NOT_APPLICABLE);
        assertThat(stored.results()).extracting(CriterionResult::weightInBlock)
                .allSatisfy(weight -> assertThat(weight).isEqualByComparingTo("0"));
    }

    @Test
    void theCatalogOfTypeScriptKeepsTheCriteriaThatNeverNeededAReader() {
        assertThat(catalog.descriptorsFor(ProgrammingLanguage.TYPESCRIPT)).extracting(descriptor -> descriptor.id())
                .contains("short_functions", "single_responsibility", "clear_naming", "no_dead_code",
                        "error_handling", "no_debug_code", "inheritance_polymorphism", "student_tests",
                        "no_duplicated_code", "project_structure", "text_count");
    }

    private RubricDocument.Criteria block(List<String> ids, Integer revision) {
        List<RubricDocument.Item> items = ids.stream().map(id -> new RubricDocument.Item(id, true, Importance.MEDIUM,
                null, defaults(catalog.find(id).orElseThrow(), Map.of()))).toList();
        return new RubricDocument.Criteria(50, PendingPolicy.HOLD, items, revision);
    }

    private CriterionOutcome run(String id, List<SourceFile> files, Map<String, Object> overrides) {
        CriterionCheck check = catalog.find(id).orElseThrow();
        return check.evaluate(new CheckInput(ProgrammingLanguage.TYPESCRIPT, files, defaults(check, overrides)));
    }

    private Map<String, Object> defaults(CriterionCheck check, Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        return params;
    }

    private static List<String> summary(CriterionOutcome outcome) {
        return outcome.evidence().stream().map(evidence -> evidence.file() + ":" + evidence.line() + " "
                + evidence.rule() + " " + evidence.message()).toList();
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
