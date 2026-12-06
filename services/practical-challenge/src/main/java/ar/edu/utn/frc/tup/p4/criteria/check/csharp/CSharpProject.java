package ar.edu.utn.frc.tup.p4.criteria.check.csharp;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisUnavailableException;

import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterCSharp;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * The C# files of a solution parsed with tree-sitter. Only structure is read: nothing is compiled,
 * executed or loaded. A file whose tree has syntax errors is kept but flagged, and the criteria skip
 * what they cannot read instead of guessing.
 *
 * <p>This is the C# counterpart of {@code JsProject}: same grammar family, same limits and the same
 * idea of a unit. The node types it reads are the ones confirmed by the D1 spike
 * ({@code docs/app_doc/csharp-parse-d1-spike.md}) plus the ones a probe confirmed for interfaces,
 * structs, records, properties, attributes and base lists.
 */
@SuppressWarnings({
    "PMD.AvoidDuplicateLiterals",
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.AvoidLiteralsInIfCondition",
    "PMD.CloseResource",
    "PMD.CognitiveComplexity",
    "PMD.CommentSize",
    "PMD.CyclomaticComplexity",
    "PMD.GodClass",
    "PMD.LiteralsFirstInComparisons",
    "PMD.NPathComplexity",
    "PMD.TooManyMethods",
    "PMD.UseVarargs"})
public final class CSharpProject {

    /** Name of the tool in the evidence. */
    public static final String TOOL = "tree-sitter-c-sharp";

    /** Most files in one run, the same limit the JavaScript analyzer uses. */
    public static final int MAX_FILES = 300;

    /** Largest file, in characters, the same limit the JavaScript analyzer uses. */
    public static final int MAX_FILE_CHARACTERS = 300_000;

    /** Extensions of C# files. */
    private static final Set<String> EXTENSIONS = Set.of(".cs");

    /** Where Maven leaves the version of the binding inside its jar. */
    private static final String VERSION_RESOURCE = "/META-INF/maven/io.github.bonede/tree-sitter/pom.properties";

    /** Version reported if the jar does not say. */
    private static final String FALLBACK_VERSION = "0.26.6";

    /** Types of node that declare a type. */
    private static final Set<String> TYPES = Set.of("class_declaration", "struct_declaration",
            "record_declaration", "interface_declaration", "enum_declaration");

    /** Types of node that declare a function with a name. */
    private static final Set<String> FUNCTIONS = Set.of("method_declaration", "constructor_declaration");

    /** Types of node that are statements. */
    private static final Set<String> STATEMENTS = Set.of("expression_statement", "local_declaration_statement",
            "return_statement", "if_statement", "for_statement", "foreach_statement", "while_statement",
            "do_statement", "switch_statement", "try_statement", "throw_statement", "break_statement",
            "continue_statement", "yield_statement", "lock_statement", "using_statement", "goto_statement",
            "fixed_statement", "checked_statement", "unchecked_statement", "unsafe_statement");

    /** Types of node that open a nesting level. */
    private static final Set<String> NESTING = Set.of("if_statement", "for_statement", "foreach_statement",
            "while_statement", "do_statement", "switch_statement", "try_statement", "lock_statement",
            "using_statement");

    /** Types of node that hold a lambda, whose body belongs to its own function. */
    private static final Set<String> LAMBDAS = Set.of("simple_lambda_expression",
            "parenthesized_lambda_expression", "anonymous_method_expression");

    /** Types of node that can hold a type and a name, as in a foreach header. */
    private static final Set<String> TYPE_NODES = Set.of("implicit_type", "predefined_type", "identifier",
            "generic_name", "qualified_name", "array_type", "nullable_type");

    /** Operators that add a decision point. */
    private static final Set<String> BOOLEAN_OPERATORS = Set.of("&&", "||", "??");

    /** Access modifiers, which make a member not private. */
    private static final Set<String> ACCESS_MODIFIERS = Set.of("public", "protected", "internal");

    /** Exceptions that are too generic to catch or to throw. */
    private static final Set<String> GENERIC_EXCEPTIONS = Set.of("Exception", "SystemException",
            "ApplicationException", "Object");

    /** Receivers whose write calls are debugging leftovers. */
    private static final List<String> DEBUG_RECEIVERS = List.of("Console", "Debug", "Trace");

    /** Attributes that mark a test method, by simple name. */
    private static final Set<String> TEST_ATTRIBUTES = Set.of("TestMethod", "DataTestMethod");

    /** Segments a member access needs to be a receiver and a member. */
    private static final int MIN_CHAIN_SEGMENTS = 2;

    /** The parsed files, sorted by path. */
    private final List<CsFile> files;

    /**
     * A parsed file.
     *
     * @param path path of the file
     * @param source the text as UTF-8, which is what the byte offsets of the tree refer to
     * @param root the root of the syntax tree
     * @param lines number of physical lines
     * @param hasErrors whether the tree has syntax errors
     */
    public record CsFile(String path, byte[] source, TSNode root, int lines, boolean hasErrors) {
    }

    /**
     * A function the student wrote: a method or a constructor.
     *
     * @param file path of the file
     * @param name name of the function
     * @param line first line
     * @param endLine last line
     * @param parameters number of parameters
     * @param statements statements in its body
     * @param nesting deepest nesting of control flow
     * @param nestingLine line where the deepest nesting is reached
     * @param complexity cyclomatic complexity
     */
    public record CsFunction(String file, String name, int line, int endLine, int parameters, int statements,
            int nesting, int nestingLine, int complexity) {

        /**
         * Number of physical lines the function spans.
         * @return the line span, at least one
         */
        public int length() {
            return Math.max(1, endLine - line + 1);
        }
    }

    /**
     * A type declared by the student.
     *
     * @param file path of the file
     * @param name name of the type
     * @param line first line
     * @param kind the node type that declares it, such as {@code class_declaration}
     * @param abstractType whether it carries the {@code abstract} modifier
     * @param methods methods and constructors it declares
     * @param mutableFields fields that can change, plus properties with a setter
     * @param bases names of its base list, empty when it has none
     */
    public record CsType(String file, String name, int line, String kind, boolean abstractType, int methods,
            int mutableFields, List<String> bases) {

        /**
         * Whether it is an interface.
         * @return true for an interface
         */
        public boolean interfaceType() {
            return "interface_declaration".equals(kind);
        }

        /**
         * Whether it has a base list, so it inherits from something.
         * @return true when the base list is not empty
         */
        public boolean inherits() {
            return !bases.isEmpty();
        }
    }

    /** What a name names. */
    public enum Kind {

        /** A class, struct, record, interface or enum. */
        TYPE,

        /** A method. */
        METHOD,

        /** A property. */
        PROPERTY,

        /** A field. */
        FIELD,

        /** A local variable. */
        LOCAL,

        /** A parameter. */
        PARAMETER
    }

    /**
     * A name the student chose.
     *
     * @param file path of the file
     * @param name the identifier
     * @param line line where it is declared
     * @param kind what it names
     * @param constant whether it is declared {@code const}, which may be written in upper case
     * @param imposed whether its spelling is not the student's choice, such as a constructor, a loop
     *        variable, a caught exception or an override
     */
    public record CsName(String file, String name, int line, Kind kind, boolean constant, boolean imposed) {
    }

    /**
     * A declaration that may be left unused.
     *
     * @param file path of the file
     * @param name the identifier
     * @param line line where it is declared
     * @param kind FIELD, VARIABLE, METHOD or PARAMETER
     */
    public record CsDeclaration(String file, String name, int line, String kind) {
    }

    /**
     * A place of a file.
     *
     * @param file path of the file
     * @param line line
     * @param text what is there, such as the call or the keyword
     */
    public record CsSpot(String file, int line, String text) {
    }

    /**
     * A catch clause.
     *
     * @param file path of the file
     * @param line line where it starts
     * @param caughtType the caught type, or empty for a bare {@code catch}
     * @param caughtName the name of the caught exception, or empty for a bare {@code catch}
     * @param empty whether its block has no statement
     */
    public record CsCatch(String file, int line, String caughtType, String caughtName, boolean empty) {
    }

    /**
     * A string literal.
     *
     * @param file path of the file
     * @param line line where it starts
     * @param text the literal text, including its delimiters
     */
    public record CsLiteral(String file, int line, String text) {
    }

    private CSharpProject(List<CsFile> parsed) {
        this.files = parsed;
    }

    /**
     * Reads the C# files of a solution.
     * @param all every file of the solution
     * @return the project, with the files that end in {@code .cs} sorted by path
     * @throws StaticAnalysisUnavailableException if the solution is over the limits or the grammar is not usable
     */
    public static CSharpProject of(List<SourceFile> all) {
        List<SourceFile> sources = all.stream().filter(CSharpProject::isCSharp)
                .sorted(Comparator.comparing(SourceFile::getPath)).toList();
        if (sources.size() > MAX_FILES) {
            throw new StaticAnalysisUnavailableException("El proyecto tiene más de " + MAX_FILES + " archivos C#");
        }
        TSParser parser = new TSParser();
        if (!parser.setLanguage(new TreeSitterCSharp())) {
            throw new StaticAnalysisUnavailableException("La gramática de C# no es compatible con el runtime de "
                    + "tree-sitter de esta aplicación");
        }
        List<CsFile> parsed = new ArrayList<>();
        for (SourceFile file : sources) {
            if (file.getContent().length() > MAX_FILE_CHARACTERS) {
                throw new StaticAnalysisUnavailableException("El archivo " + file.getPath() + " supera "
                        + MAX_FILE_CHARACTERS + " caracteres");
            }
            TSTree tree = parser.parseString(null, file.getContent());
            TSNode root = tree.getRootNode();
            parsed.add(new CsFile(file.getPath(), file.getContent().getBytes(StandardCharsets.UTF_8), root,
                    file.getContent().split("\r\n|\r|\n", -1).length, root.hasError()));
        }
        return new CSharpProject(List.copyOf(parsed));
    }

    /**
     * Exact version of the tree-sitter binding, read from its own jar.
     * @return the version, or the version this code was written against
     */
    public static String version() {
        try (InputStream stream = CSharpProject.class.getResourceAsStream(VERSION_RESOURCE)) {
            if (stream != null) {
                Properties properties = new Properties();
                properties.load(stream);
                return properties.getProperty("version", FALLBACK_VERSION);
            }
        } catch (IOException failure) {
            return FALLBACK_VERSION;
        }
        return FALLBACK_VERSION;
    }

    /**
     * Whether the solution has C# files.
     * @return true when there are none
     */
    public boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * The files.
     * @return the parsed files, sorted by path
     */
    public List<CsFile> files() {
        return files;
    }

    /**
     * Methods and constructors, the functions of the solution.
     * @return one entry per function, in file and line order
     */
    public List<CsFunction> functions() {
        List<CsFunction> found = new ArrayList<>();
        for (CsFile file : files) {
            walk(file.root(), node -> {
                if (FUNCTIONS.contains(node.getType()) && !isNull(node.getChildByFieldName("name"))) {
                    found.add(describeFunction(file, node));
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Classes, structs, records, interfaces and enums.
     * @return one entry per type
     */
    public List<CsType> types() {
        List<CsType> found = new ArrayList<>();
        for (CsFile file : files) {
            walk(file.root(), node -> {
                if (TYPES.contains(node.getType())) {
                    found.add(describeType(file, node));
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Types that can have too many responsibilities: everything but an interface or an enum.
     * @return one entry per concrete type
     */
    public List<CsType> classes() {
        return types().stream().filter(type -> !type.interfaceType() && !"enum_declaration".equals(type.kind()))
                .toList();
    }

    /**
     * Names chosen by the student.
     * @return one entry per declared name
     */
    public List<CsName> names() {
        List<CsName> found = new ArrayList<>();
        for (CsFile file : files) {
            walk(file.root(), node -> collectNames(file, node, found));
        }
        return List.copyOf(found);
    }

    /**
     * String literals of the project.
     * @return one entry per literal, in file and line order
     */
    public List<CsLiteral> literals() {
        List<CsLiteral> found = new ArrayList<>();
        for (CsFile file : files) {
            walk(file.root(), node -> {
                String type = node.getType();
                if ("string_literal".equals(type) || "verbatim_string_literal".equals(type)
                        || "interpolated_string_expression".equals(type)) {
                    found.add(new CsLiteral(file.path(), lineOf(node), text(file, node)));
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Comments of the project.
     * @return one entry per comment, in file and line order
     */
    public List<CsSpot> comments() {
        return spots((file, node) -> "comment".equals(node.getType()) ? text(file, node) : null);
    }

    /**
     * Declarations that can be left unused, each kind only if it is asked for.
     * @param fields whether to look at private fields
     * @param variables whether to look at local variables
     * @param methods whether to look at private methods
     * @param parameters whether to look at parameters whose signature is not imposed
     * @param unusedOnly whether to keep only the unused ones; if false, every declaration is returned
     * @return the declarations, in file and line order
     */
    public List<CsDeclaration> declarations(boolean fields, boolean variables, boolean methods,
            boolean parameters, boolean unusedOnly) {
        List<CsDeclaration> found = new ArrayList<>();
        for (CsFile file : files) {
            for (CsDeclaration declaration : declaredIn(file, fields, variables, methods, parameters)) {
                if (!unusedOnly || occurrences(file, declaration.name()) <= 1) {
                    found.add(declaration);
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Catch clauses with their type and whether they are empty.
     * @return one entry per catch clause
     */
    public List<CsCatch> catches() {
        List<CsCatch> found = new ArrayList<>();
        for (CsFile file : files) {
            walk(file.root(), node -> {
                if ("catch_clause".equals(node.getType())) {
                    found.add(describeCatch(file, node));
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Exceptions thrown with a type too generic to be useful.
     * @return where they are
     */
    public List<CsSpot> genericThrows() {
        return spots((file, node) -> {
            if (!"throw_statement".equals(node.getType()) || node.getNamedChildCount() == 0) {
                return null;
            }
            TSNode thrown = node.getNamedChild(0);
            if (!"object_creation_expression".equals(thrown.getType())) {
                return null;
            }
            String type = simpleName(text(file, thrown.getChildByFieldName("type")));
            return GENERIC_EXCEPTIONS.contains(type) ? "throw new " + type : null;
        });
    }

    /**
     * New exceptions thrown inside a catch that do not keep the original one as their cause.
     * @return where they are
     */
    public List<CsSpot> rethrowsWithoutCause() {
        List<CsSpot> found = new ArrayList<>();
        for (CsFile file : files) {
            walk(file.root(), node -> {
                if (!"catch_clause".equals(node.getType())) {
                    return;
                }
                CsCatch clause = describeCatch(file, node);
                TSNode body = node.getChildByFieldName("body");
                if (!clause.caughtName().isEmpty() && !isNull(body)) {
                    collectRethrows(file, body, clause.caughtName(), found);
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Write calls on {@code Console}, {@code Debug} or {@code Trace}.
     * @return where they are
     */
    public List<CsSpot> debugCalls() {
        return spots((file, node) -> {
            if (!"invocation_expression".equals(node.getType())) {
                return null;
            }
            String call = writeCall(file, node);
            return call.isEmpty() ? null : call;
        });
    }

    /**
     * Methods marked with an MSTest attribute.
     * @return where they are
     */
    public List<CsSpot> tests() {
        return spots((file, node) -> {
            if (!"method_declaration".equals(node.getType())) {
                return null;
            }
            String attribute = testAttribute(file, node);
            return attribute.isEmpty() ? null : attribute;
        });
    }

    /**
     * Text of a node.
     * @param file the file the node is in
     * @param node the node
     * @return the text, or empty if the node is null
     */
    public static String text(CsFile file, TSNode node) {
        if (isNull(node)) {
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
        return file.getContent() != null && EXTENSIONS.stream().anyMatch(path::endsWith);
    }

    /** Visitor of a node. */
    private interface Visitor {

        /**
         * Visits one node.
         * @param node the node
         */
        void visit(TSNode node);
    }

    /** Detector that returns the text of a spot, or null. */
    private interface Detector {

        /**
         * Looks at one node.
         * @param file the file the node is in
         * @param node the node
         * @return the text of the spot, or null when the node is not one
         */
        String detect(CsFile file, TSNode node);
    }

    private static boolean isNull(TSNode node) {
        return node == null || node.isNull();
    }

    private static void walk(TSNode node, Visitor visitor) {
        visitor.visit(node);
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            walk(node.getNamedChild(index), visitor);
        }
    }

    private List<CsSpot> spots(Detector detector) {
        List<CsSpot> found = new ArrayList<>();
        for (CsFile file : files) {
            walk(file.root(), node -> {
                String what = detector.detect(file, node);
                if (what != null) {
                    found.add(new CsSpot(file.path(), lineOf(node), what));
                }
            });
        }
        return List.copyOf(found);
    }

    private CsFunction describeFunction(CsFile file, TSNode node) {
        TSNode body = node.getChildByFieldName("body");
        int[] depth = {0, lineOf(node)};
        int statements = 0;
        int complexity = 1;
        if (!isNull(body)) {
            statements = "block".equals(body.getType()) ? statementCount(body) : 1;
            nesting(body, 0, depth);
            complexity += decisions(file, body);
        }
        return new CsFunction(file.path(), text(file, node.getChildByFieldName("name")), lineOf(node),
                endLineOf(node), parameterCount(node), statements, depth[0], depth[1], complexity);
    }

    private int parameterCount(TSNode function) {
        TSNode parameters = function.getChildByFieldName("parameters");
        if (isNull(parameters)) {
            parameters = firstChildOfType(function, "parameter_list");
        }
        return isNull(parameters) ? 0 : parameters.getNamedChildCount();
    }

    private int statementCount(TSNode node) {
        int count = 0;
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            String type = child.getType();
            if (LAMBDAS.contains(type) || FUNCTIONS.contains(type)) {
                continue;
            }
            count += (STATEMENTS.contains(type) ? 1 : 0) + statementCount(child);
        }
        return count;
    }

    private void nesting(TSNode node, int current, int[] deepest) {
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            String type = child.getType();
            if (LAMBDAS.contains(type) || FUNCTIONS.contains(type)) {
                continue;
            }
            int next = NESTING.contains(type) ? current + 1 : current;
            if (next > deepest[0]) {
                deepest[0] = next;
                deepest[1] = lineOf(child);
            }
            nesting(child, next, deepest);
        }
    }

    private int decisions(CsFile file, TSNode node) {
        int count = 0;
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            String type = child.getType();
            if (LAMBDAS.contains(type) || FUNCTIONS.contains(type)) {
                continue;
            }
            boolean decision = NESTING.contains(type) || "switch_section".equals(type)
                    || "catch_clause".equals(type) || "conditional_expression".equals(type)
                    || "binary_expression".equals(type) && booleanOperator(file, child);
            count += (decision ? 1 : 0) + decisions(file, child);
        }
        return count;
    }

    private boolean booleanOperator(CsFile file, TSNode binary) {
        for (int index = 0; index < binary.getChildCount(); index++) {
            TSNode child = binary.getChild(index);
            if (!child.isNamed() && BOOLEAN_OPERATORS.contains(text(file, child))) {
                return true;
            }
        }
        return false;
    }

    private CsType describeType(CsFile file, TSNode node) {
        TSNode body = node.getChildByFieldName("body");
        int methods = 0;
        int fields = 0;
        for (int index = 0; !isNull(body) && index < body.getNamedChildCount(); index++) {
            TSNode member = body.getNamedChild(index);
            String type = member.getType();
            if ("method_declaration".equals(type) || "constructor_declaration".equals(type)) {
                methods++;
            } else if ("field_declaration".equals(type) && mutable(file, member)) {
                fields += declarators(member).size();
            } else if ("property_declaration".equals(type) && hasSetter(file, member)) {
                fields++;
            }
        }
        TSNode name = node.getChildByFieldName("name");
        return new CsType(file.path(), isNull(name) ? "(anónima)" : text(file, name), lineOf(node), node.getType(),
                hasModifier(file, node, "abstract"), methods, fields, baseNames(file, node));
    }

    private boolean mutable(CsFile file, TSNode field) {
        return !hasModifier(file, field, "const") && !hasModifier(file, field, "readonly");
    }

    private boolean hasSetter(CsFile file, TSNode property) {
        TSNode accessors = firstChildOfType(property, "accessor_list");
        if (isNull(accessors)) {
            return false;
        }
        for (int index = 0; index < accessors.getNamedChildCount(); index++) {
            TSNode accessor = accessors.getNamedChild(index);
            if ("accessor_declaration".equals(accessor.getType())
                    && text(file, accessor).stripLeading().startsWith("set")) {
                return true;
            }
        }
        return false;
    }

    private List<String> baseNames(CsFile file, TSNode node) {
        TSNode bases = firstChildOfType(node, "base_list");
        if (isNull(bases)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (int index = 0; index < bases.getNamedChildCount(); index++) {
            names.add(simpleName(text(file, bases.getNamedChild(index))));
        }
        return List.copyOf(names);
    }

    private void collectNames(CsFile file, TSNode node, List<CsName> found) {
        String type = node.getType();
        if (TYPES.contains(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.TYPE, false, false);
            if ("record_declaration".equals(type)) {
                recordParameters(file, node, found);
            }
        } else if ("method_declaration".equals(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.METHOD, false,
                    hasModifier(file, node, "override"));
            parameters(file, node, found);
        } else if ("constructor_declaration".equals(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.METHOD, false, true);
            parameters(file, node, found);
        } else if ("property_declaration".equals(type)) {
            add(found, file, node.getChildByFieldName("name"), Kind.PROPERTY, false, false);
        } else if ("field_declaration".equals(type)) {
            boolean constant = hasModifier(file, node, "const");
            for (TSNode declarator : declarators(node)) {
                add(found, file, declarator.getChildByFieldName("name"), Kind.FIELD, constant, false);
            }
        } else if ("local_declaration_statement".equals(type) || "using_statement".equals(type)
                || "for_statement".equals(type)) {
            boolean inHeader = !"local_declaration_statement".equals(type);
            for (TSNode declarator : declaratorsInStatement(node)) {
                add(found, file, declarator.getChildByFieldName("name"), Kind.LOCAL, false, inHeader);
            }
        } else if ("foreach_statement".equals(type)) {
            add(found, file, foreachVariable(node), Kind.LOCAL, false, true);
        } else if ("catch_declaration".equals(type) && node.getNamedChildCount() > 1) {
            add(found, file, node.getNamedChild(1), Kind.LOCAL, false, true);
        }
    }

    private TSNode foreachVariable(TSNode statement) {
        for (int index = 0; index < statement.getNamedChildCount() - 1; index++) {
            if (TYPE_NODES.contains(statement.getNamedChild(index).getType())) {
                TSNode next = statement.getNamedChild(index + 1);
                return "identifier".equals(next.getType()) ? next : null;
            }
        }
        return null;
    }

    private void recordParameters(CsFile file, TSNode record, List<CsName> found) {
        TSNode parameters = firstChildOfType(record, "parameter_list");
        if (isNull(parameters)) {
            return;
        }
        for (int index = 0; index < parameters.getNamedChildCount(); index++) {
            add(found, file, parameters.getNamedChild(index).getChildByFieldName("name"), Kind.PROPERTY, false,
                    false);
        }
    }

    private void parameters(CsFile file, TSNode function, List<CsName> found) {
        TSNode list = function.getChildByFieldName("parameters");
        if (isNull(list)) {
            return;
        }
        for (int index = 0; index < list.getNamedChildCount(); index++) {
            add(found, file, list.getNamedChild(index).getChildByFieldName("name"), Kind.PARAMETER, false, false);
        }
    }

    private List<TSNode> declarators(TSNode declaration) {
        List<TSNode> found = new ArrayList<>();
        TSNode variables = firstChildOfType(declaration, "variable_declaration");
        if (isNull(variables)) {
            return found;
        }
        for (int index = 0; index < variables.getNamedChildCount(); index++) {
            TSNode child = variables.getNamedChild(index);
            if ("variable_declarator".equals(child.getType())) {
                found.add(child);
            }
        }
        return found;
    }

    private List<TSNode> declaratorsInStatement(TSNode statement) {
        List<TSNode> found = declarators(statement);
        if (!found.isEmpty()) {
            return found;
        }
        for (int index = 0; index < statement.getNamedChildCount(); index++) {
            TSNode child = statement.getNamedChild(index);
            if ("variable_declaration".equals(child.getType())) {
                found.addAll(declarators(child));
            }
        }
        return found;
    }

    private void add(List<CsName> found, CsFile file, TSNode name, Kind kind, boolean constant, boolean imposed) {
        if (!isNull(name) && "identifier".equals(name.getType())) {
            found.add(new CsName(file.path(), text(file, name), lineOf(name), kind, constant, imposed));
        }
    }

    private List<CsDeclaration> declaredIn(CsFile file, boolean fields, boolean variables, boolean methods,
            boolean parameters) {
        List<CsDeclaration> found = new ArrayList<>();
        walk(file.root(), node -> {
            String type = node.getType();
            if (fields && "field_declaration".equals(type) && isPrivate(file, node)) {
                for (TSNode declarator : declarators(node)) {
                    found.add(new CsDeclaration(file.path(), text(file, declarator.getChildByFieldName("name")),
                            lineOf(declarator), "FIELD"));
                }
            } else if (variables && "local_declaration_statement".equals(type)) {
                for (TSNode declarator : declarators(node)) {
                    found.add(new CsDeclaration(file.path(), text(file, declarator.getChildByFieldName("name")),
                            lineOf(declarator), "VARIABLE"));
                }
            } else if (methods && "method_declaration".equals(type) && hasBody(node) && isPrivate(file, node)) {
                found.add(new CsDeclaration(file.path(), text(file, node.getChildByFieldName("name")),
                        lineOf(node), "METHOD"));
            } else if (parameters && FUNCTIONS.contains(type)) {
                parameterDeclarations(file, node, found);
            }
        });
        return found;
    }

    private void parameterDeclarations(CsFile file, TSNode function, List<CsDeclaration> found) {
        boolean imposed = hasModifier(file, function, "override")
                || "Main".equals(text(file, function.getChildByFieldName("name")));
        TSNode list = function.getChildByFieldName("parameters");
        if (imposed || isNull(list)) {
            return;
        }
        for (int index = 0; index < list.getNamedChildCount(); index++) {
            TSNode name = list.getNamedChild(index).getChildByFieldName("name");
            found.add(new CsDeclaration(file.path(), text(file, name), lineOf(name), "PARAMETER"));
        }
    }

    private boolean hasBody(TSNode node) {
        TSNode body = node.getChildByFieldName("body");
        return !isNull(body) && "block".equals(body.getType());
    }

    private boolean isPrivate(CsFile file, TSNode declaration) {
        for (String modifier : ACCESS_MODIFIERS) {
            if (hasModifier(file, declaration, modifier)) {
                return false;
            }
        }
        return true;
    }

    private CsCatch describeCatch(CsFile file, TSNode node) {
        TSNode declaration = firstChildOfType(node, "catch_declaration");
        TSNode body = node.getChildByFieldName("body");
        boolean empty = isNull(body) || body.getNamedChildCount() == 0;
        if (isNull(declaration)) {
            return new CsCatch(file.path(), lineOf(node), "", "", empty);
        }
        String type = declaration.getNamedChildCount() > 0
                ? simpleName(text(file, declaration.getNamedChild(0))) : "";
        String name = declaration.getNamedChildCount() > 1 ? text(file, declaration.getNamedChild(1)) : "";
        return new CsCatch(file.path(), lineOf(node), type, name, empty);
    }

    private void collectRethrows(CsFile file, TSNode node, String caught, List<CsSpot> found) {
        if ("catch_clause".equals(node.getType()) || LAMBDAS.contains(node.getType())) {
            return;
        }
        String spot = losesCause(file, node, caught);
        if (spot != null) {
            found.add(new CsSpot(file.path(), lineOf(node), spot));
        }
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            collectRethrows(file, node.getNamedChild(index), caught, found);
        }
    }

    private String losesCause(CsFile file, TSNode node, String caught) {
        if (!"throw_statement".equals(node.getType()) || node.getNamedChildCount() == 0) {
            return null;
        }
        TSNode thrown = node.getNamedChild(0);
        if (!"object_creation_expression".equals(thrown.getType())) {
            return null;
        }
        boolean keepsCause = countWord(text(file, thrown), caught) > 0;
        return keepsCause ? null : "throw new " + simpleName(text(file, thrown.getChildByFieldName("type")));
    }

    private static int countWord(String text, String word) {
        if (word.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while (from < text.length()) {
            int at = text.indexOf(word, from);
            if (at < 0) {
                return count;
            }
            boolean before = at == 0 || !isWordChar(text.charAt(at - 1));
            int after = at + word.length();
            boolean afterOk = after >= text.length() || !isWordChar(text.charAt(after));
            count += before && afterOk ? 1 : 0;
            from = at + 1;
        }
        return count;
    }

    private static boolean isWordChar(char value) {
        return Character.isLetterOrDigit(value) || value == '_';
    }

    private String writeCall(CsFile file, TSNode invocation) {
        if (invocation.getNamedChildCount() == 0) {
            return "";
        }
        TSNode function = invocation.getNamedChild(0);
        if (!"member_access_expression".equals(function.getType())) {
            return "";
        }
        List<String> chain = memberChain(file, function);
        if (chain.size() < MIN_CHAIN_SEGMENTS) {
            return "";
        }
        String member = chain.get(chain.size() - 1);
        if (!member.startsWith("Write") && !"Print".equals(member)) {
            return "";
        }
        for (String receiver : DEBUG_RECEIVERS) {
            if (chain.subList(0, chain.size() - 1).contains(receiver)) {
                return receiver + "." + member;
            }
        }
        return "";
    }

    private List<String> memberChain(CsFile file, TSNode access) {
        List<String> names = new ArrayList<>();
        TSNode current = access;
        while ("member_access_expression".equals(current.getType())) {
            names.add(0, text(file, current.getChildByFieldName("name")));
            if (current.getNamedChildCount() == 0) {
                return names;
            }
            current = current.getNamedChild(0);
        }
        names.add(0, simpleName(text(file, current)));
        return names;
    }

    private String testAttribute(CsFile file, TSNode method) {
        for (int index = 0; index < method.getNamedChildCount(); index++) {
            TSNode child = method.getNamedChild(index);
            if (!"attribute_list".equals(child.getType())) {
                continue;
            }
            for (int inner = 0; inner < child.getNamedChildCount(); inner++) {
                TSNode attribute = child.getNamedChild(inner);
                if ("attribute".equals(attribute.getType()) && attribute.getNamedChildCount() > 0) {
                    String name = simpleName(text(file, attribute.getNamedChild(0)));
                    if (TEST_ATTRIBUTES.contains(name)) {
                        return name;
                    }
                }
            }
        }
        return "";
    }

    private int occurrences(CsFile file, String name) {
        int[] count = {0};
        walk(file.root(), node -> {
            if ("identifier".equals(node.getType()) && text(file, node).equals(name)) {
                count[0]++;
            }
        });
        return count[0];
    }

    private static boolean hasModifier(CsFile file, TSNode node, String modifier) {
        for (int index = 0; index < node.getChildCount(); index++) {
            TSNode child = node.getChild(index);
            if ("modifier".equals(child.getType()) && text(file, child).strip().equals(modifier)) {
                return true;
            }
        }
        return false;
    }

    private static TSNode firstChildOfType(TSNode node, String type) {
        if (isNull(node)) {
            return null;
        }
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            if (type.equals(child.getType())) {
                return child;
            }
        }
        return null;
    }

    private static String simpleName(String text) {
        String value = text == null ? "" : text.strip();
        int angle = value.indexOf('<');
        if (angle >= 0) {
            value = value.substring(0, angle);
        }
        int dot = value.lastIndexOf('.');
        return (dot >= 0 ? value.substring(dot + 1) : value).strip();
    }
}
