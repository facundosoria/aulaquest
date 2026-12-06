package ar.edu.utn.frc.tup.p4.engine.staticanalysis.csharp;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisUnavailableException;

import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterCSharp;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The C# files of a solution parsed with tree-sitter. Only structure is read: nothing is executed,
 * compiled or loaded. A file whose tree has syntax errors is kept but flagged, and the analyzer refuses
 * to score the project from a partial tree instead of guessing.
 *
 * <p>The node types and field names below were confirmed against the grammar in
 * {@code docs/app_doc/csharp-parse-d1-spike.md} and its follow-up dumps.
 */
@SuppressWarnings({
    "PMD.AvoidDuplicateLiterals",
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.AvoidInstantiatingObjectsInLoops",
    "PMD.AvoidLiteralsInIfCondition",
    "PMD.CloseResource",
    "PMD.CognitiveComplexity",
    "PMD.CommentRequired",
    "PMD.CommentSize",
    "PMD.CyclomaticComplexity",
    "PMD.GodClass",
    "PMD.LiteralsFirstInComparisons",
    "PMD.TooManyMethods",
    "PMD.UseVarargs"})
public final class CSharpProject {

    /** Name of the tool in the evidence. */
    public static final String TOOL = "tree-sitter";

    /** Most files in one run, the same bound the JavaScript analysis uses. */
    public static final int MAX_FILES = 300;

    /** Largest file, in characters, the same bound the JavaScript analysis uses. */
    public static final int MAX_FILE_CHARACTERS = 300_000;

    /** Extension of C# files, in lower case. */
    private static final String EXTENSION = ".cs";

    /** Node types that declare a type the student writes. */
    private static final Set<String> TYPE_DECLARATIONS = Set.of("class_declaration", "struct_declaration",
            "record_declaration", "interface_declaration", "enum_declaration");

    /** Node types whose size is never checked: a contract has no method bodies. */
    private static final Set<String> CONTRACT_DECLARATIONS = Set.of("interface_declaration", "enum_declaration");

    /** Node types that declare a callable with a body. */
    private static final Set<String> METHOD_TYPES = Set.of("method_declaration", "constructor_declaration");

    /** Node types that are loops. */
    private static final Set<String> LOOP_TYPES = Set.of("for_statement", "foreach_statement", "while_statement",
            "do_statement");

    /** Node types that open a nesting level. */
    private static final Set<String> NESTING_TYPES = Set.of("if_statement", "for_statement", "foreach_statement",
            "while_statement", "do_statement", "switch_statement", "try_statement");

    /** Node types that add a decision point. */
    private static final Set<String> DECISION_TYPES = Set.of("if_statement", "for_statement", "foreach_statement",
            "while_statement", "do_statement", "catch_clause", "conditional_expression", "switch_section",
            "switch_expression_arm");

    /** Binary operators that add a decision point. */
    private static final Set<String> DECISION_OPERATORS = Set.of("&&", "||", "??");

    /** Console members whose calls print or write. */
    private static final Set<String> CONSOLE_OUTPUT_METHODS = Set.of("Write", "WriteLine", "WriteAsync",
            "WriteLineAsync");

    /** Exceptions too generic to catch. */
    private static final Set<String> BROAD_EXCEPTIONS = Set.of("Exception", "System.Exception");

    /** Name reported for the implicit entry point of a top-level program. */
    private static final String TOP_LEVEL = "(top-level)";

    /** Name of the entry point, which may print to the console. */
    private static final String MAIN = "Main";

    /** Name of the anonymous comment node. */
    private static final String COMMENT = "comment";

    /** Number of nested loops that makes a loop cubic. */
    private static final int TRIPLE_LOOP_DEPTH = 3;

    /** The parsed files, sorted by path. */
    private final List<CSharpFile> files;

    /**
     * A parsed file.
     *
     * @param path path of the file
     * @param source the text as UTF-8, which is what the byte offsets of the tree refer to
     * @param root the root of the syntax tree
     * @param lines number of physical lines
     * @param hasErrors whether the tree has syntax errors
     */
    public record CSharpFile(String path, byte[] source, TSNode root, int lines, boolean hasErrors) {
    }

    /**
     * A callable with a body the student wrote.
     *
     * @param file path of the file
     * @param name name of the method or constructor
     * @param line first line
     * @param endLine last line
     * @param nesting deepest nesting of control flow
     * @param nestingLine line where the deepest nesting is reached
     * @param complexity cyclomatic complexity
     */
    public record CSharpMethod(String file, String name, int line, int endLine, int nesting, int nestingLine,
            int complexity) {

        /**
         * Number of physical lines the callable spans.
         * @return the line span, at least one
         */
        public int length() {
            return Math.max(1, endLine - line + 1);
        }
    }

    /**
     * A type the student declared.
     *
     * @param file path of the file
     * @param name name of the type
     * @param line first line
     * @param endLine last line
     * @param methods methods and constructors declared directly
     * @param declarationOnly whether it is a contract with no bodies (interface or enum)
     */
    public record CSharpType(String file, String name, int line, int endLine, int methods, boolean declarationOnly) {

        /**
         * Number of physical lines the type spans.
         * @return the line span, at least one
         */
        public int length() {
            return Math.max(1, endLine - line + 1);
        }
    }

    /** What a name the student chose names. */
    public enum Kind {

        /** A class, struct, record, interface or enum. */
        TYPE,

        /** A method or constructor. */
        METHOD,

        /** A property. */
        PROPERTY,

        /** A local variable. */
        VARIABLE,

        /** A parameter. */
        PARAMETER,

        /** A field. */
        FIELD
    }

    /**
     * A name the student chose.
     *
     * @param file path of the file
     * @param name the identifier, without its verbatim {@code @}
     * @param line line where it is declared
     * @param kind what it names
     * @param constant whether it is a field declared {@code const}, which C# writes in PascalCase
     */
    public record CSharpName(String file, String name, int line, Kind kind, boolean constant) {
    }

    /**
     * A string literal.
     *
     * @param file path of the file
     * @param line line where it starts
     * @param text the literal content, without its delimiters
     */
    public record Literal(String file, int line, String text) {
    }

    /** Why a catch block is reported. */
    public enum CatchReason {

        /** The block has no statement. */
        EMPTY,

        /** It catches {@code Exception} or {@code System.Exception}. */
        BROAD,

        /** It has no declaration, so it catches everything. */
        CATCH_ALL
    }

    /**
     * A catch block that hides errors.
     *
     * @param file path of the file
     * @param line line of the {@code catch}
     * @param method method or constructor it is in, or null at file level
     * @param reason why it is reported
     * @param type the caught type, empty for a bare catch
     */
    public record BadCatch(String file, int line, String method, CatchReason reason, String type) {
    }

    /**
     * A local variable that is declared and never read.
     *
     * @param file path of the file
     * @param name the identifier
     * @param line line where it is declared
     * @param method method or constructor it is in
     */
    public record UnusedLocal(String file, String name, int line, String method) {
    }

    /**
     * Console output calls of one method.
     *
     * @param file path of the file
     * @param line line of the first call
     * @param method method or constructor that prints
     * @param calls how many calls it makes
     */
    public record ConsoleCall(String file, int line, String method, int calls) {
    }

    /**
     * A place of the source the analyzer reports.
     *
     * @param file path of the file
     * @param line line
     * @param method method the place belongs to
     */
    public record Spot(String file, int line, String method) {
    }

    private CSharpProject(List<CSharpFile> parsed) {
        this.files = parsed;
    }

    /**
     * Reads the C# files of a solution.
     * @param all every file of the solution
     * @return the project
     * @throws StaticAnalysisUnavailableException if the solution is over the limits or the grammar cannot load
     */
    public static CSharpProject of(List<SourceFile> all) {
        List<SourceFile> sources = all.stream().filter(CSharpProject::isCSharp)
                .sorted(Comparator.comparing(SourceFile::getPath, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        if (sources.size() > MAX_FILES) {
            throw new StaticAnalysisUnavailableException("The project has more than " + MAX_FILES + " C# files");
        }
        List<CSharpFile> parsed = new ArrayList<>();
        TSParser parser = new TSParser();
        if (!parser.setLanguage(new TreeSitterCSharp())) {
            throw new StaticAnalysisUnavailableException("The C# grammar is not compatible with the parser");
        }
        for (SourceFile file : sources) {
            if (file.getContent().length() > MAX_FILE_CHARACTERS) {
                throw new StaticAnalysisUnavailableException("The file " + file.getPath() + " exceeds "
                        + MAX_FILE_CHARACTERS + " characters");
            }
            TSTree tree = parser.parseString(null, file.getContent());
            if (tree == null) {
                throw new StaticAnalysisUnavailableException("The file " + file.getPath() + " could not be parsed");
            }
            TSNode root = tree.getRootNode();
            parsed.add(new CSharpFile(file.getPath(), file.getContent().getBytes(StandardCharsets.UTF_8), root,
                    file.getContent().split("\r\n|\r|\n", -1).length, root.hasError()));
        }
        return new CSharpProject(List.copyOf(parsed));
    }

    /**
     * Whether the solution has C# files.
     * @return true when there are none
     */
    public boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * Whether at least one file has syntax errors.
     * @return true when the tree is not complete
     */
    public boolean hasErrors() {
        return files.stream().anyMatch(CSharpFile::hasErrors);
    }

    /**
     * The files.
     * @return the parsed files, sorted by path
     */
    public List<CSharpFile> files() {
        return files;
    }

    /**
     * Callables with a body: methods and constructors.
     * @return one entry per callable, in file and line order
     */
    public List<CSharpMethod> methods() {
        List<CSharpMethod> found = new ArrayList<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> describeMethod(file, node).ifPresent(found::add));
            describeTopLevel(file).ifPresent(found::add);
        }
        return List.copyOf(found);
    }

    /**
     * Types the student declared.
     * @return one entry per type
     */
    public List<CSharpType> types() {
        List<CSharpType> found = new ArrayList<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> describeType(file, node).ifPresent(found::add));
        }
        return List.copyOf(found);
    }

    /**
     * Names chosen by the student.
     * @return one entry per declared name
     */
    public List<CSharpName> names() {
        List<CSharpName> found = new ArrayList<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> collectNames(file, node, parent, found));
        }
        return List.copyOf(found);
    }

    /**
     * String literals of the project.
     * @return one entry per literal, in file and line order
     */
    public List<Literal> literals() {
        List<Literal> found = new ArrayList<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> literalOf(file, node)
                    .ifPresent(text -> found.add(new Literal(file.path(), lineOf(node), text))));
        }
        return List.copyOf(found);
    }

    /**
     * Local variables declared inside a callable and never read.
     * @return one entry per unused local
     */
    public List<UnusedLocal> unusedLocals() {
        List<UnusedLocal> found = new ArrayList<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                if (METHOD_TYPES.contains(node.getType())) {
                    TSNode body = node.getChildByFieldName("body");
                    if (!body.isNull()) {
                        unusedLocalsOf(file, body, text(file, node.getChildByFieldName("name")), found);
                    }
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Catch blocks that are empty, too broad or catch everything.
     * @return one entry per reported catch
     */
    public List<BadCatch> badCatches() {
        List<BadCatch> found = new ArrayList<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                if ("catch_clause".equals(node.getType())) {
                    badCatchOf(file, node).ifPresent(found::add);
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Console output outside the entry point. A top-level statement is the entry point itself, so it is
     * not reported.
     * @return one entry per method that prints, with the number of calls
     */
    public List<ConsoleCall> consoleCallsOutsideMain() {
        Map<String, ConsoleCall> byOwner = new LinkedHashMap<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                if ("invocation_expression".equals(node.getType()) && isConsoleOutput(file, node)) {
                    TSNode owner = enclosingMethod(node);
                    if (owner == null) {
                        return;
                    }
                    String method = text(file, owner.getChildByFieldName("name"));
                    if (MAIN.equals(method)) {
                        return;
                    }
                    String key = file.path() + '\u0000' + method + '\u0000' + lineOf(owner);
                    ConsoleCall previous = byOwner.get(key);
                    byOwner.put(key, new ConsoleCall(file.path(), previous == null ? lineOf(node) : previous.line(),
                            method, previous == null ? 1 : previous.calls() + 1));
                }
            });
        }
        return List.copyOf(byOwner.values());
    }

    /**
     * The first loop of each callable that is nested three levels deep.
     * @return one entry per callable with such a loop
     */
    public List<Spot> tripleLoops() {
        List<Spot> found = new ArrayList<>();
        for (CSharpFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                if (METHOD_TYPES.contains(node.getType())) {
                    TSNode body = node.getChildByFieldName("body");
                    if (!body.isNull()) {
                        firstTripleLoop(file, node, body).ifPresent(found::add);
                    }
                }
            });
            for (TSNode statement : topLevelStatements(file)) {
                firstTripleLoop(file, null, statement).ifPresent(found::add);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Text of a node.
     * @param file the file the node is in
     * @param node the node
     * @return the text, or empty if the node is null
     */
    public static String text(CSharpFile file, TSNode node) {
        if (node == null || node.isNull()) {
            return "";
        }
        return new String(file.source(), node.getStartByte(), node.getEndByte() - node.getStartByte(),
                StandardCharsets.UTF_8);
    }

    /**
     * Line of a node, counted from 1.
     * @param node the node
     * @return the line
     */
    public static int lineOf(TSNode node) {
        return node.getStartPoint().getRow() + 1;
    }

    /**
     * Last line of a node, counted from 1.
     * @param node the node
     * @return the last line
     */
    public static int endLineOf(TSNode node) {
        return node.getEndPoint().getRow() + 1;
    }

    private static boolean isCSharp(SourceFile file) {
        String path = file.getPath() == null ? "" : file.getPath().toLowerCase(Locale.ROOT);
        return file.getContent() != null && path.endsWith(EXTENSION);
    }

    /** Visitor of a node and its parent. */
    private interface Visitor {
        void visit(TSNode node, TSNode parent);
    }

    private static void walk(TSNode node, TSNode parent, Visitor visitor) {
        visitor.visit(node, parent);
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            walk(node.getNamedChild(index), node, visitor);
        }
    }

    private static List<TSNode> namedChildren(TSNode node) {
        List<TSNode> children = new ArrayList<>();
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            children.add(node.getNamedChild(index));
        }
        return children;
    }

    private Optional<CSharpMethod> describeMethod(CSharpFile file, TSNode node) {
        if (!METHOD_TYPES.contains(node.getType())) {
            return Optional.empty();
        }
        TSNode body = node.getChildByFieldName("body");
        if (body.isNull()) {
            return Optional.empty();
        }
        int[] deepest = {0, lineOf(node)};
        nesting(body, 0, deepest);
        int complexity = 1 + decisions(file, body);
        return Optional.of(new CSharpMethod(file.path(), text(file, node.getChildByFieldName("name")),
                lineOf(node), endLineOf(node), deepest[0], deepest[1], complexity));
    }

    private Optional<CSharpMethod> describeTopLevel(CSharpFile file) {
        List<TSNode> statements = topLevelStatements(file);
        if (statements.isEmpty()) {
            return Optional.empty();
        }
        int complexity = 1;
        int[] deepest = {0, lineOf(statements.get(0))};
        for (TSNode statement : statements) {
            complexity += decisions(file, statement);
            nesting(statement, 0, deepest);
        }
        return Optional.of(new CSharpMethod(file.path(), TOP_LEVEL, lineOf(statements.get(0)),
                endLineOf(statements.get(statements.size() - 1)), deepest[0], deepest[1], complexity));
    }

    private static List<TSNode> topLevelStatements(CSharpFile file) {
        List<TSNode> statements = new ArrayList<>();
        TSNode root = file.root();
        for (int index = 0; index < root.getNamedChildCount(); index++) {
            TSNode child = root.getNamedChild(index);
            if ("global_statement".equals(child.getType())) {
                statements.add(child);
            }
        }
        return statements;
    }

    private Optional<CSharpType> describeType(CSharpFile file, TSNode node) {
        String type = node.getType();
        if (!TYPE_DECLARATIONS.contains(type)) {
            return Optional.empty();
        }
        TSNode name = node.getChildByFieldName("name");
        TSNode body = node.getChildByFieldName("body");
        int methods = 0;
        for (TSNode member : body.isNull() ? List.<TSNode>of() : namedChildren(body)) {
            if (METHOD_TYPES.contains(member.getType())) {
                methods++;
            }
        }
        return Optional.of(new CSharpType(file.path(), text(file, name), lineOf(node), endLineOf(node), methods,
                CONTRACT_DECLARATIONS.contains(type)));
    }

    private void nesting(TSNode node, int current, int[] deepest) {
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            int next = NESTING_TYPES.contains(child.getType()) ? current + 1 : current;
            if (next > deepest[0]) {
                deepest[0] = next;
                deepest[1] = lineOf(child);
            }
            nesting(child, next, deepest);
        }
    }

    private int decisions(CSharpFile file, TSNode node) {
        int count = 0;
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            boolean decision = DECISION_TYPES.contains(child.getType());
            if ("binary_expression".equals(child.getType())) {
                decision = DECISION_OPERATORS.contains(text(file, child.getChildByFieldName("operator")));
            }
            count += (decision ? 1 : 0) + decisions(file, child);
        }
        return count;
    }

    private Optional<Spot> firstTripleLoop(CSharpFile file, TSNode method, TSNode body) {
        List<TSNode> loops = new ArrayList<>();
        walk(body, null, (node, parent) -> {
            if (LOOP_TYPES.contains(node.getType())) {
                loops.add(node);
            }
        });
        for (TSNode loop : loops) {
            if (loopDepth(loop, method) >= TRIPLE_LOOP_DEPTH) {
                return Optional.of(new Spot(file.path(), lineOf(loop),
                        method == null ? TOP_LEVEL : text(file, method.getChildByFieldName("name"))));
            }
        }
        return Optional.empty();
    }

    private int loopDepth(TSNode loop, TSNode method) {
        int depth = 1;
        TSNode current = loop.getParent();
        while (current != null && !current.isNull() && (method == null || !current.equals(method))) {
            if (LOOP_TYPES.contains(current.getType())) {
                depth++;
            }
            current = current.getParent();
        }
        return depth;
    }

    private void unusedLocalsOf(CSharpFile file, TSNode body, String methodName,
            List<UnusedLocal> found) {
        walk(body, null, (node, parent) -> {
            if (!"variable_declarator".equals(node.getType())) {
                return;
            }
            String name = text(file, node.getChildByFieldName("name"));
            if (name.isEmpty() || name.startsWith("_") || occurrences(file, body, name) > 1) {
                return;
            }
            found.add(new UnusedLocal(file.path(), name, lineOf(node), methodName));
        });
    }

    private int occurrences(CSharpFile file, TSNode scope, String name) {
        int[] count = {0};
        walk(scope, null, (node, parent) -> {
            if ("identifier".equals(node.getType()) && name.equals(text(file, node))) {
                count[0]++;
            }
        });
        return count[0];
    }

    private Optional<BadCatch> badCatchOf(CSharpFile file, TSNode clause) {
        TSNode body = clause.getChildByFieldName("body");
        String method = enclosingMethodName(file, clause);
        if (isEmptyBlock(body)) {
            return Optional.of(new BadCatch(file.path(), lineOf(clause), method, CatchReason.EMPTY, ""));
        }
        TSNode declaration = firstChildOfType(clause, "catch_declaration");
        if (declaration == null) {
            return Optional.of(new BadCatch(file.path(), lineOf(clause), method, CatchReason.CATCH_ALL, ""));
        }
        String caught = text(file, declaration.getChildByFieldName("type"));
        if (BROAD_EXCEPTIONS.contains(caught)) {
            return Optional.of(new BadCatch(file.path(), lineOf(clause), method, CatchReason.BROAD, caught));
        }
        return Optional.empty();
    }

    private static boolean isEmptyBlock(TSNode body) {
        if (body == null || body.isNull()) {
            return true;
        }
        for (int index = 0; index < body.getNamedChildCount(); index++) {
            if (!COMMENT.equals(body.getNamedChild(index).getType())) {
                return false;
            }
        }
        return true;
    }

    private static TSNode firstChildOfType(TSNode node, String type) {
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            if (type.equals(child.getType())) {
                return child;
            }
        }
        return null;
    }

    private static boolean isConsoleOutput(CSharpFile file, TSNode invocation) {
        TSNode function = invocation.getChildByFieldName("function");
        if (function.isNull() || !"member_access_expression".equals(function.getType())) {
            return false;
        }
        String method = text(file, function.getChildByFieldName("name"));
        String receiver = text(file, function.getChildByFieldName("expression"));
        return CONSOLE_OUTPUT_METHODS.contains(method) && isConsole(receiver);
    }

    private static boolean isConsole(String receiver) {
        return "Console".equals(receiver) || receiver.startsWith("Console.") || receiver.endsWith(".Console")
                || receiver.contains(".Console.");
    }

    private static TSNode enclosingMethod(TSNode node) {
        TSNode current = node.getParent();
        while (current != null && !current.isNull()) {
            if (METHOD_TYPES.contains(current.getType())) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private String enclosingMethodName(CSharpFile file, TSNode node) {
        TSNode method = enclosingMethod(node);
        return method == null ? null : text(file, method.getChildByFieldName("name"));
    }

    private static Optional<String> literalOf(CSharpFile file, TSNode node) {
        String type = node.getType();
        if ("string_literal".equals(type)) {
            return contentOf(file, node);
        }
        if ("verbatim_string_literal".equals(type) || "interpolated_string_expression".equals(type)) {
            if (hasInterpolation(node)) {
                return Optional.empty();
            }
            return Optional.of(stripLiteral(text(file, node)));
        }
        return Optional.empty();
    }

    private static Optional<String> contentOf(CSharpFile file, TSNode literal) {
        for (int index = 0; index < literal.getNamedChildCount(); index++) {
            TSNode child = literal.getNamedChild(index);
            if ("string_literal_content".equals(child.getType())) {
                return Optional.of(text(file, child));
            }
        }
        return Optional.of(stripLiteral(text(file, literal)));
    }

    private static boolean hasInterpolation(TSNode node) {
        boolean[] found = {false};
        walk(node, null, (child, parent) -> {
            if ("interpolation".equals(child.getType())) {
                found[0] = true;
            }
        });
        return found[0];
    }

    private static String stripLiteral(String raw) {
        String text = raw;
        while (text.startsWith("$") || text.startsWith("@")) {
            text = text.substring(1);
        }
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
            text = text.substring(1, text.length() - 1);
        }
        return text;
    }

    private void collectNames(CSharpFile file, TSNode node, TSNode parent, List<CSharpName> found) {
        String type = node.getType();
        if (TYPE_DECLARATIONS.contains(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.TYPE, false);
        } else if (METHOD_TYPES.contains(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.METHOD, false);
        } else if ("property_declaration".equals(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.PROPERTY, false);
        } else if ("parameter".equals(type)) {
            collectParameter(file, node, parent, found);
        } else if ("variable_declarator".equals(type)) {
            collectVariable(file, node, parent, found);
        } else if ("catch_declaration".equals(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.VARIABLE, false);
        } else if ("foreach_statement".equals(type)) {
            add(found, file, node.getChildByFieldName("left"), Kind.VARIABLE, false);
        }
    }

    private void collectParameter(CSharpFile file, TSNode parameter, TSNode parent, List<CSharpName> found) {
        TSNode owner = parent == null ? null : parent.getParent();
        if (owner != null && "record_declaration".equals(owner.getType())) {
            return;
        }
        add(found, file, parameter.getChildByFieldName("name"), Kind.PARAMETER, false);
    }

    private void collectVariable(CSharpFile file, TSNode declarator, TSNode parent, List<CSharpName> found) {
        TSNode declaration = parent == null ? null : parent.getParent();
        if (declaration == null) {
            return;
        }
        String owner = declaration.getType();
        if ("field_declaration".equals(owner)) {
            add(found, file, declarator.getChildByFieldName("name"), Kind.FIELD,
                    hasModifier(file, declaration, "const"));
        } else if ("local_declaration_statement".equals(owner) || "using_statement".equals(owner)
                || "for_statement".equals(owner) || "foreach_statement".equals(owner)) {
            add(found, file, declarator.getChildByFieldName("name"), Kind.VARIABLE, false);
        }
    }

    private static boolean hasModifier(CSharpFile file, TSNode declaration, String keyword) {
        for (int index = 0; index < declaration.getChildCount(); index++) {
            TSNode child = declaration.getChild(index);
            if ("modifier".equals(child.getType()) && keyword.equals(text(file, child.getChild(0)))) {
                return true;
            }
        }
        return false;
    }

    private void add(List<CSharpName> found, CSharpFile file, TSNode name, Kind kind, boolean constant) {
        if (name == null || name.isNull() || !"identifier".equals(name.getType())) {
            return;
        }
        String text = text(file, name);
        found.add(new CSharpName(file.path(), text.startsWith("@") ? text.substring(1) : text, lineOf(name), kind,
                constant));
    }

    /**
     * Applies an action to every node, for callers that need their own traversal.
     * @param file the file
     * @param action what to do with each node
     */
    public static void forEachNode(CSharpFile file, Consumer<TSNode> action) {
        walk(file.root(), null, (node, parent) -> action.accept(node));
    }
}
