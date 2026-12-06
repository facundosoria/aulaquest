package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The metrics of a TypeScript refactoring project, measured over the sources of the TypeScript layout only. */
class RefactoringAnalyzerTypeScriptTest {

    private static final RefactoringAnalyzer ANALYZER = new RefactoringAnalyzer(
            new RefactoringStaticAnalysis(List.of(JavaScriptStaticAnalyzer.typeScript())));

    private static final String STARTER = """
            export function Pick_Rate(kind: string, total: number, vip: boolean): number {
              if (kind === "retail") {
                if (vip) {
                  if (total > 100) {
                    if (total > 1000) { return 0.7; }
                    return 0.8;
                  }
                  return 0.9;
                }
                return 0.95;
              }
              return 1;
            }
            """;

    private static final String CLEAN = """
            const BIG_ORDER = 100;

            function vipRate(total: number): number {
              return total > BIG_ORDER ? 0.8 : 0.9;
            }

            export function pickRate(kind: string, total: number, vip: boolean): number {
              if (kind !== "retail") { return 1; }
              return vip ? vipRate(total) : 0.95;
            }
            """;

    private static final WorkspaceFile VISIBLE = new WorkspaceFile("visible/index.test.ts",
            "import { it } from 'vitest'; it('a', () => { if (true) { if (true) { if (true) {} } } });");
    private static final WorkspaceFile HIDDEN = new WorkspaceFile("tests/hidden/index.test.ts",
            "import { it } from 'vitest'; it('b', () => { if (true) { if (true) { if (true) {} } } });");

    private static Optional<RefactoringMetrics> metrics(String source, WorkspaceFile... extra) {
        List<WorkspaceFile> files = new java.util.ArrayList<>(List.of(new WorkspaceFile("src/index.ts", source)));
        files.addAll(List.of(extra));
        return ANALYZER.metrics(ProgrammingLanguage.TYPESCRIPT, TypeScriptProjectLayout.INSTANCE,
                StyleCheck.defaults(), files);
    }

    @Test
    void measuresTheTypeScriptSourcesOfTheStarter() {
        RefactoringMetrics starter = metrics(STARTER).orElseThrow();

        assertThat(starter.complexityScore()).isNotNull();
        assertThat(starter.styleScore()).isNotNull();
        assertThat(starter.maxNestingDepth()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void testsOfTheLayoutDoNotChangeTheMetrics() {
        assertThat(metrics(STARTER, VISIBLE, HIDDEN)).isEqualTo(metrics(STARTER));
    }

    @Test
    void aCleanerSolutionScoresHigherOnBothDimensionsSoTheThresholdIsReachable() {
        RefactoringMetrics starter = metrics(STARTER).orElseThrow();
        RefactoringMetrics clean = metrics(CLEAN).orElseThrow();

        assertThat(clean.complexityScore()).isGreaterThan(starter.complexityScore());
        assertThat(clean.styleScore()).isGreaterThan(starter.styleScore());
    }

    @Test
    void aProjectWithNoTypeScriptSourceHasNoMetricsInsteadOfAPerfectScore() {
        Optional<RefactoringMetrics> onlyTests = ANALYZER.metrics(ProgrammingLanguage.TYPESCRIPT,
                TypeScriptProjectLayout.INSTANCE, StyleCheck.defaults(), List.of(VISIBLE, HIDDEN));

        assertThat(onlyTests).isEmpty();
    }
}
