package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The refactoring analyzer over TypeScript: the rules of the JavaScript one on the TypeScript grammar, so a typed
 * starter is measured, never read as if it were empty.
 */
class TypeScriptStaticAnalyzerTest {

    private static final JavaScriptStaticAnalyzer ANALYZER = JavaScriptStaticAnalyzer.typeScript();

    private static final String STARTER = """
            export interface Order { kind: string; total: number; vip: boolean; }

            export function Discount_For(order: Order, code: string): number {
              if (order.kind === "retail") {
                if (order.vip) {
                  if (code === "SPRING") {
                    if (order.total > 100) {
                      return order.total * 0.8;
                    }
                    return order.total * 0.9;
                  }
                  return order.total * 0.95;
                }
                if (code === "SPRING") {
                  return order.total * 0.97;
                }
              }
              if (order.kind === "retail") { return order.total; }
              return order.total;
            }
            """;

    private static final String REFACTORED = """
            export interface Order { kind: string; total: number; vip: boolean; }

            const SPRING = "SPRING";
            const BIG_ORDER = 100;

            function vipRate(order: Order, code: string): number {
              if (code !== SPRING) { return 0.95; }
              return order.total > BIG_ORDER ? 0.8 : 0.9;
            }

            export function discountFor(order: Order, code: string): number {
              if (order.kind !== "retail") { return order.total; }
              if (order.vip) { return order.total * vipRate(order, code); }
              return order.total * (code === SPRING ? 0.97 : 1);
            }
            """;

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }

    @Test
    void readsTheTypeScriptLanguage() {
        assertThat(ANALYZER.language()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
        assertThat(new JavaScriptStaticAnalyzer().language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
    }

    @Test
    void measuresATypedStarterInsteadOfScoringItOneHundred() {
        StaticAnalysisReport report = ANALYZER.analyze(List.of(file("src/index.ts", STARTER)));

        assertThat(report.isParseFailure()).isFalse();
        assertThat(report.getComplexityScore()).isLessThan(java.math.BigDecimal.valueOf(100));
        assertThat(report.getMaxNestingDepth()).isGreaterThanOrEqualTo(3);
        assertThat(report.getStyleIssues()).anyMatch(issue -> "NAMING".equals(issue.category()));
    }

    @Test
    void aBehaviorPreservingRefactoringImprovesBothScores() {
        StaticAnalysisReport before = ANALYZER.analyze(List.of(file("src/index.ts", STARTER)));
        StaticAnalysisReport after = ANALYZER.analyze(List.of(file("src/index.ts", REFACTORED)));

        assertThat(after.getComplexityScore()).isGreaterThan(before.getComplexityScore());
        assertThat(after.getStyleScore()).isGreaterThan(before.getStyleScore());
        assertThat(after.getStyleIssues()).noneMatch(issue -> "NAMING".equals(issue.category()));
    }

    @Test
    void doesNotPenalizeUpperCaseConstantsInTypeScript() {
        StaticAnalysisReport report = ANALYZER.analyze(List.of(file("src/index.ts", """
                export const MAX_ITEMS = 5;
                export const DEFAULT_LABEL: string = "item";
                export function limit(count: number): number { return Math.min(count, MAX_ITEMS); }
                """)));

        assertThat(report.getStyleIssues()).noneMatch(issue -> "NAMING".equals(issue.category()));
    }

    @Test
    void aStringInATypePositionIsNotADuplicatedValue() {
        StaticAnalysisReport report = ANALYZER.analyze(List.of(file("src/pricer.ts", """
                type Category = 'child' | 'adult';
                const RATES: Record<Category, number> = { child: 1, adult: 2 };
                export function categoryOf(age: number): Category {
                  return age < 12 ? 'child' : 'adult';
                }
                export const rateOf = (age: number): number => RATES[categoryOf(age)];
                """)));

        assertThat(report.getStyleIssues()).noneMatch(issue -> "DUPLICATE_LITERAL".equals(issue.category()));
    }

    @Test
    void theSameModulePathImportedTwiceIsNotADuplicatedValue() {
        StaticAnalysisReport report = ANALYZER.analyze(List.of(
                file("src/a.ts", "import { x } from './shared.js';\nexport const a = x;\n"),
                file("src/b.ts", "import { x } from './shared.js';\nexport const b = x;\n"),
                file("src/index.ts", "export { a } from './shared.js';\nexport { b } from './shared.js';\n")));

        assertThat(report.getStyleIssues()).noneMatch(issue -> "DUPLICATE_LITERAL".equals(issue.category()));
    }

    @Test
    void aStringValueRepeatedInCodeIsStillDuplicated() {
        StaticAnalysisReport report = ANALYZER.analyze(List.of(file("src/pricer.ts", """
                export function label(kind: string): string {
                  if (kind === "retail") { return "retail-order"; }
                  if (kind === "wholesale") { return "retail-order"; }
                  return "retail-order";
                }
                """)));

        assertThat(report.getStyleIssues()).anyMatch(issue -> "DUPLICATE_LITERAL".equals(issue.category()));
    }

    @Test
    void readsTypesEnumsAndAbstractClassesWithoutAParseFailure() {
        StaticAnalysisReport report = ANALYZER.analyze(List.of(file("src/model.ts", """
                export enum Kind { Retail, Wholesale }
                export type Total = number | null;
                export abstract class Shape {
                  protected constructor(readonly name: string) {}
                  abstract area(): number;
                }
                export class Square extends Shape {
                  constructor(private readonly side: number) { super("square"); }
                  area(): number { return this.side * this.side; }
                }
                """)));

        assertThat(report.isParseFailure()).isFalse();
        assertThat(report.getComplexityScore()).isNotNull();
    }

    @Test
    void aSyntaxErrorIsAParseFailureWithoutScores() {
        StaticAnalysisReport report = ANALYZER.analyze(List.of(file("src/broken.ts", "export function (: {")));

        assertThat(report.isParseFailure()).isTrue();
        assertThat(report.getComplexityScore()).isNull();
        assertThat(report.getStyleScore()).isNull();
    }

    @Test
    void neverScoresAProjectWithoutTypeScriptSourcesAsIfItWerePerfect() {
        StaticAnalysisReport javascriptOnly = ANALYZER.analyze(List.of(file("src/index.js", "export const a = 1;")));
        StaticAnalysisReport declarationOnly = ANALYZER.analyze(List.of(file("src/types.d.ts", "export type A = 1;")));
        StaticAnalysisReport empty = ANALYZER.analyze(List.of());

        assertThat(javascriptOnly.isParseFailure()).isTrue();
        assertThat(declarationOnly.isParseFailure()).isTrue();
        assertThat(empty.isParseFailure()).isTrue();
    }

    @Test
    void theJavaScriptAnalyzerStillIgnoresTypeScriptFiles() {
        StaticAnalysisReport report = new JavaScriptStaticAnalyzer()
                .analyze(List.of(file("src/index.ts", "export const a: number = 1;")));

        assertThat(report.isParseFailure()).isTrue();
    }
}
