package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.body.MethodDeclaration;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Cyclomatic complexity and nesting depth, the two measures every complexity criterion shares. */
class JavaMetricsTest {

    private static MethodDeclaration method(String body) {
        return StaticJavaParser.parseBodyDeclaration("void m(int a, int b) {\n" + body + "\n}")
                .asMethodDeclaration();
    }

    @Test
    void emptyMethodHasComplexityOne() {
        assertThat(JavaMetrics.cyclomaticComplexity(method(""))).isEqualTo(1);
    }

    @Test
    void everyDecisionPointAddsOne() {
        MethodDeclaration m = method("""
                if (a > 0) { }
                for (int i = 0; i < a; i++) { }
                for (int x : new int[0]) { }
                while (a > 0) { a--; }
                do { a++; } while (a < 3);
                try { } catch (RuntimeException e) { }
                int c = a > b ? a : b;
                switch (a) { case 1: break; case 2: break; default: break; }
                """);

        // 1 base + if + for + foreach + while + do + catch + ternary + 3 switch entries
        assertThat(JavaMetrics.cyclomaticComplexity(m)).isEqualTo(11);
    }

    @Test
    void shortCircuitOperatorsCountButBitwiseOnesDoNot() {
        assertThat(JavaMetrics.cyclomaticComplexity(method("boolean r = a > 0 && b > 0 || a < b;")))
                .isEqualTo(3);
        assertThat(JavaMetrics.cyclomaticComplexity(method("int r = a & b | a;"))).isEqualTo(1);
    }

    @Test
    void elseIfChainCountsEachIf() {
        assertThat(JavaMetrics.cyclomaticComplexity(method("if (a > 0) { } else if (b > 0) { } else { }")))
                .isEqualTo(3);
    }

    @Test
    void methodWithoutBodyHasNoNesting() {
        MethodDeclaration abstractMethod = StaticJavaParser.parseBodyDeclaration("abstract void m();")
                .asMethodDeclaration();

        assertThat(JavaMetrics.nestingOf(abstractMethod)).isEqualTo(new JavaMetrics.Nesting(0, 0));
    }

    @Test
    void straightLineCodeHasDepthZero() {
        assertThat(JavaMetrics.nestingOf(method("int c = a + b;")).depth()).isZero();
    }

    @Test
    void nestingReportsTheDeepestLevelAndItsLine() {
        MethodDeclaration m = method("""
                if (a > 0) {
                    for (int i = 0; i < a; i++) {
                        while (b > 0) {
                            b--;
                        }
                    }
                }
                if (b > 0) { }
                """);

        JavaMetrics.Nesting nesting = JavaMetrics.nestingOf(m);

        assertThat(nesting.depth()).isEqualTo(3);
        // The body starts on line 2 of the wrapped source; the while sits three lines below the first if.
        assertThat(nesting.line()).isEqualTo(4);
    }

    @Test
    void tryAndSwitchOpenALevelButBlocksDoNot() {
        MethodDeclaration m = method("""
                { { try { switch (a) { case 1: break; default: break; } } finally { } } }
                """);

        assertThat(JavaMetrics.nestingOf(m).depth()).isEqualTo(2);
    }

    @Test
    void firstDeepestPathWinsOnATie() {
        MethodDeclaration m = method("""
                if (a > 0) { if (b > 0) { } }
                if (b > 0) { if (a > 0) { } }
                """);

        assertThat(JavaMetrics.nestingOf(m).line()).isEqualTo(2);
    }

    @Test
    void isControlFlowRecognizesOnlyBranchingStatements() {
        MethodDeclaration m = method("if (a > 0) { } int c = 1; while (a > 0) { } return;");
        var statements = m.getBody().orElseThrow().getStatements();

        assertThat(statements.stream().map(JavaMetrics::isControlFlow)).containsExactly(true, false, true, false);
    }
}
