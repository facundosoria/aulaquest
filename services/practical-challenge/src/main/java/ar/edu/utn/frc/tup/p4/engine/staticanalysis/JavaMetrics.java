package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.SwitchStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.stmt.WhileStmt;

/**
 * Structural metrics of a Java method, computed from the AST. They are the ones the complexity
 * dimension has always used, shared so that the configurable criteria measure exactly the same thing.
 */
@SuppressWarnings("PMD.CommentSize")
public final class JavaMetrics {

    private JavaMetrics() {
    }

    /**
     * Deepest nesting of a method and the line where it is reached.
     *
     * @param depth levels of nesting
     * @param line line where the deepest level is reached
     */
    public record Nesting(int depth, int line) {
    }

    /**
     * Cyclomatic complexity: decision points plus one.
     * @param method the method
     * @return the complexity, at least 1
     */
    public static int cyclomaticComplexity(MethodDeclaration method) {
        int branches = method.findAll(IfStmt.class).size()
                + method.findAll(ForStmt.class).size()
                + method.findAll(ForEachStmt.class).size()
                + method.findAll(WhileStmt.class).size()
                + method.findAll(DoStmt.class).size()
                + method.findAll(CatchClause.class).size()
                + method.findAll(ConditionalExpr.class).size()
                + method.findAll(SwitchEntry.class).size()
                + booleanOperatorCount(method);
        return branches + 1;
    }

    /**
     * Deepest nesting of control flow statements in a method.
     * @param method the method
     * @return the depth and the line where it is reached; zero for a method with no body
     */
    public static Nesting nestingOf(MethodDeclaration method) {
        return method.getBody().map(body -> nesting(body, 0)).orElse(new Nesting(0, 0));
    }

    /**
     * Whether a statement opens a nesting level.
     * @param statement the statement
     * @return true for conditionals, loops, switches and try blocks
     */
    public static boolean isControlFlow(Statement statement) {
        return statement instanceof IfStmt
                || statement instanceof ForStmt
                || statement instanceof ForEachStmt
                || statement instanceof WhileStmt
                || statement instanceof DoStmt
                || statement instanceof SwitchStmt
                || statement instanceof TryStmt;
    }

    private static int booleanOperatorCount(MethodDeclaration method) {
        return (int) method.findAll(BinaryExpr.class).stream()
                .filter(expression -> expression.getOperator() == BinaryExpr.Operator.AND
                        || expression.getOperator() == BinaryExpr.Operator.OR)
                .count();
    }

    private static Nesting nesting(Statement statement, int currentDepth) {
        int depthHere = isControlFlow(statement) ? currentDepth + 1 : currentDepth;
        Nesting deepest = new Nesting(depthHere, lineOf(statement));
        for (Node child : statement.getChildNodes()) {
            if (child instanceof Statement childStatement) {
                Nesting inChild = nesting(childStatement, depthHere);
                if (inChild.depth() > deepest.depth()) {
                    deepest = inChild;
                }
            }
        }
        return deepest;
    }

    private static int lineOf(Node node) {
        return node.getBegin().map(position -> position.line).orElse(0);
    }
}
