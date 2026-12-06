package ar.edu.utn.frc.tup.p4.engine.staticanalysis.js;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisUnavailableException;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterJavascript;
import org.treesitter.TreeSitterTypescript;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The JavaScript files of a solution parsed with tree-sitter. Only structure is read: nothing is
 * executed, evaluated or imported. A file whose tree has syntax errors is kept but flagged, and the
 * criteria skip what they cannot read instead of guessing.
 */
@SuppressWarnings({
    "PMD.AvoidDuplicateLiterals",
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.CloseResource",
    "PMD.CognitiveComplexity",
    "PMD.CommentRequired",
    "PMD.CommentSize",
    "PMD.GodClass",
    "PMD.LiteralsFirstInComparisons",
    "PMD.UseVarargs"})
public final class JsProject {

    /** Name of the tool in the evidence. */
    public static final String TOOL = "tree-sitter";

    /** Most files in one run. */
    public static final int MAX_FILES = 300;

    /** Largest file, in characters. */
    public static final int MAX_FILE_CHARACTERS = 300_000;

    /**
     * The dialect of the tree-sitter grammar a project is read with. TypeScript shares the node types of
     * JavaScript and adds its own (interfaces, abstract classes, typed parameters, field declarations).
     */
    public enum Dialect {

        /** JavaScript files. */
        JAVASCRIPT(ProgrammingLanguage.JAVASCRIPT, Set.of(".js", ".mjs", ".cjs"), TreeSitterJavascript::new),

        /** TypeScript files; declaration files (.d.ts) have no logic and are left out. */
        TYPESCRIPT(ProgrammingLanguage.TYPESCRIPT, Set.of(".ts", ".mts", ".cts"), TreeSitterTypescript::new);

        /** Language the dialect reads. */
        private final ProgrammingLanguage language;

        /** Extensions of its files. */
        private final Set<String> extensions;

        /** Builds the grammar. */
        private final Supplier<org.treesitter.TSLanguage> grammar;

        Dialect(ProgrammingLanguage readLanguage, Set<String> fileExtensions,
                Supplier<org.treesitter.TSLanguage> grammarFactory) {
            this.language = readLanguage;
            this.extensions = fileExtensions;
            this.grammar = grammarFactory;
        }

        /**
         * The language the dialect reads.
         * @return the language
         */
        public ProgrammingLanguage language() {
            return language;
        }

        /**
         * Name of the language as the evidence writes it.
         * @return the name shown to a person
         */
        public String label() {
            return language.displayName();
        }

        boolean accepts(String path) {
            String lower = path.toLowerCase(Locale.ROOT);
            return extensions.stream().anyMatch(lower::endsWith) && !lower.endsWith(".d.ts");
        }
    }

    /** Where Maven leaves the version of the binding inside its jar. */
    private static final String VERSION_RESOURCE = "/META-INF/maven/io.github.bonede/tree-sitter/pom.properties";

    /** Version reported if the jar does not say. */
    private static final String FALLBACK_VERSION = "0.26.6";

    /** Types of node that are statements. */
    private static final Set<String> STATEMENTS = Set.of("expression_statement", "lexical_declaration",
            "variable_declaration", "return_statement", "if_statement", "for_statement", "for_in_statement",
            "while_statement", "do_statement", "switch_statement", "try_statement", "throw_statement",
            "break_statement", "continue_statement", "labeled_statement", "debugger_statement");

    /** Types of node that open a nesting level. */
    private static final Set<String> NESTING = Set.of("if_statement", "for_statement", "for_in_statement",
            "while_statement", "do_statement", "switch_statement", "try_statement");

    /** Types of node that declare a class. */
    private static final Set<String> CLASSES = Set.of("class_declaration", "class", "abstract_class_declaration");

    /** Parents under which a string names a type or a module, never a value of the program. */
    private static final Set<String> NON_VALUE_STRING_PARENTS = Set.of("literal_type", "import_statement",
            "export_statement", "import_require_clause", "import_alias");

    /** Types of node that are functions. */
    private static final Set<String> FUNCTIONS = Set.of("function_declaration", "generator_function_declaration",
            "function_expression", "generator_function", "arrow_function", "method_definition");

    /** The parsed files, sorted by path. */
    private final List<JsFile> files;

    /** The dialect the files were read with. */
    private final Dialect dialect;

    /**
     * A parsed file.
     *
     * @param path path of the file
     * @param source the text as UTF-8, which is what the byte offsets of the tree refer to
     * @param root the root of the syntax tree
     * @param lines number of physical lines
     * @param hasErrors whether the tree has syntax errors
     */
    public record JsFile(String path, byte[] source, TSNode root, int lines, boolean hasErrors) {
    }

    /**
     * A function the student wrote with a name.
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
    public record JsFunction(String file, String name, int line, int endLine, int parameters, int statements,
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
     * A class.
     *
     * @param file path of the file
     * @param name name of the class
     * @param line first line
     * @param methods methods declared
     * @param fields distinct fields declared or assigned to this in the constructor
     * @param extendsOther whether it has an extends clause
     * @param abstractClass whether it is declared abstract (TypeScript)
     * @param implementsInterface whether it has an implements clause (TypeScript)
     */
    public record JsClass(String file, String name, int line, int methods, int fields, boolean extendsOther,
            boolean abstractClass, boolean implementsInterface) {

        /**
         * A JavaScript class, which has no abstract or implements.
         * @param path path of the file
         * @param className name of the class
         * @param first first line
         * @param methodCount methods declared
         * @param fieldCount distinct fields declared
         * @param inherits whether it has an extends clause
         */
        public JsClass(String path, String className, int first, int methodCount, int fieldCount,
                boolean inherits) {
            this(path, className, first, methodCount, fieldCount, inherits, false, false);
        }
    }

    /**
     * A name the student chose.
     *
     * @param file path of the file
     * @param name the identifier
     * @param line line where it is declared
     * @param kind what it names
     * @param constant whether it is a top-level constant, which may be written in upper case
     * @param loopOrCallback whether it belongs to a loop header or an anonymous callback
     */
    public record JsName(String file, String name, int line, Kind kind, boolean constant, boolean loopOrCallback) {
    }

    /**
     * What a name names.
     */
    public enum Kind {

        /** A class. */
        CLASS,

        /** A function or a method. */
        FUNCTION,

        /** A variable. */
        VARIABLE,

        /** A parameter. */
        PARAMETER,

        /** A class field. */
        FIELD
    }

    /**
     * A declaration at the top of a file that may be left unused.
     *
     * @param file path of the file
     * @param name the identifier
     * @param line line where it is declared
     * @param kind IMPORT, VARIABLE or FUNCTION
     */
    public record TopLevel(String file, String name, int line, String kind) {
    }

    /**
     * A place of a file.
     *
     * @param file path of the file
     * @param line line
     * @param text what is there, such as the call or the keyword
     */
    public record Spot(String file, int line, String text) {
    }

    /**
     * A string or template literal.
     *
     * @param file path of the file
     * @param line line where it starts
     * @param text the literal text, including its delimiters
     */
    public record Literal(String file, int line, String text) {
    }

    private JsProject(List<JsFile> parsed, Dialect readDialect) {
        this.files = parsed;
        this.dialect = readDialect;
    }

    /**
     * Reads the JavaScript files of a solution.
     * @param all every file of the solution
     * @return the project
     * @throws StaticAnalysisUnavailableException if the solution is over the limits
     */
    public static JsProject of(List<SourceFile> all) {
        return of(all, Dialect.JAVASCRIPT);
    }

    /**
     * Reads the files of a solution that are written in a dialect.
     * @param all every file of the solution
     * @param readDialect JavaScript or TypeScript
     * @return the project
     * @throws StaticAnalysisUnavailableException if the solution is over the limits
     */
    public static JsProject of(List<SourceFile> all, Dialect readDialect) {
        List<SourceFile> js = all.stream().filter(file -> isOfDialect(file, readDialect))
                .sorted(Comparator.comparing(SourceFile::getPath)).toList();
        if (js.size() > MAX_FILES) {
            throw new StaticAnalysisUnavailableException("El proyecto tiene más de " + MAX_FILES + " archivos "
                    + readDialect.label());
        }
        List<JsFile> parsed = new ArrayList<>();
        TSParser parser = new TSParser();
        parser.setLanguage(readDialect.grammar.get());
        for (SourceFile file : js) {
            if (file.getContent().length() > MAX_FILE_CHARACTERS) {
                throw new StaticAnalysisUnavailableException("El archivo " + file.getPath() + " supera "
                        + MAX_FILE_CHARACTERS + " caracteres");
            }
            TSTree tree = parser.parseString(null, file.getContent());
            TSNode root = tree.getRootNode();
            parsed.add(new JsFile(file.getPath(), file.getContent().getBytes(StandardCharsets.UTF_8), root,
                    file.getContent().split("\r\n|\r|\n", -1).length, root.hasError()));
        }
        return new JsProject(List.copyOf(parsed), readDialect);
    }

    /**
     * The dialect the project was read with.
     * @return JavaScript or TypeScript
     */
    public Dialect dialect() {
        return dialect;
    }

    /**
     * Exact version of the tree-sitter binding, read from its own jar.
     * @return the version
     */
    public static String version() {
        try (InputStream stream = JsProject.class.getResourceAsStream(VERSION_RESOURCE)) {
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
     * Whether the solution has JavaScript files.
     * @return true when there are none
     */
    public boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * The files.
     * @return the parsed files, sorted by path
     */
    public List<JsFile> files() {
        return files;
    }

    /**
     * Functions with a name: declarations, methods and function values assigned to a name.
     * @return one entry per function, in file and line order
     */
    public List<JsFunction> functions() {
        List<JsFunction> found = new ArrayList<>();
        for (JsFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                if (FUNCTIONS.contains(node.getType())) {
                    String name = functionName(file, node, parent);
                    if (name != null) {
                        found.add(describe(file, node, name));
                    }
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Classes.
     * @return one entry per class
     */
    public List<JsClass> classes() {
        List<JsClass> found = new ArrayList<>();
        for (JsFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                if (CLASSES.contains(node.getType())) {
                    found.add(describeClass(file, node));
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Interfaces declared with the interface keyword, which only TypeScript has.
     * @return where each one is declared
     */
    public List<Spot> interfaces() {
        return spots((file, node, parent) -> node.getType().equals("interface_declaration")
                ? text(file, node.getChildByFieldName("name")) : null);
    }

    /**
     * Names chosen by the student.
     * @return one entry per declared name
     */
    public List<JsName> names() {
        List<JsName> found = new ArrayList<>();
        for (JsFile file : files) {
            walk(file.root(), null, (node, parent) -> collectNames(file, node, parent, found));
        }
        return List.copyOf(found);
    }

    /**
     * String and template literals of the project that are values. A string in a type position
     * ({@code type Kind = 'a' | 'b'}) or the path of an import or export is not a value that repeats.
     * @return one entry per literal, in file and line order
     */
    public List<Literal> literals() {
        List<Literal> found = new ArrayList<>();
        for (JsFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                String type = node.getType();
                if (("string".equals(type) || "template_string".equals(type)) && !isNotAValue(parent)) {
                    found.add(new Literal(file.path(), lineOf(node), text(file, node)));
                }
            });
        }
        return List.copyOf(found);
    }

    /**
     * Imports, top-level variables and top-level functions that are never referred to again in their file
     * and are not exported.
     * @param imports whether to look at imports
     * @param variables whether to look at top-level variables
     * @param functions whether to look at top-level functions
     * @param unusedOnly whether to keep only the unused ones; if false, every declaration is returned
     * @return the declarations
     */
    public List<TopLevel> topLevel(boolean imports, boolean variables, boolean functions, boolean unusedOnly) {
        List<TopLevel> found = new ArrayList<>();
        for (JsFile file : files) {
            List<TopLevel> declared = declarations(file, imports, variables, functions);
            for (TopLevel declaration : declared) {
                if (!unusedOnly || occurrences(file, declaration.name()) <= 1) {
                    found.add(declaration);
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Empty catch blocks.
     * @return where they are
     */
    public List<Spot> emptyCatches() {
        return spots((file, node, parent) -> {
            if (node.getType().equals("catch_clause")) {
                TSNode body = node.getChildByFieldName("body");
                if (!body.isNull() && statementCount(body) == 0) {
                    return "catch";
                }
            }
            return null;
        });
    }

    /**
     * Throws of a string instead of an error object.
     * @return where they are
     */
    public List<Spot> stringThrows() {
        return spots((file, node, parent) -> {
            if (node.getType().equals("throw_statement") && node.getNamedChildCount() > 0) {
                String kind = node.getNamedChild(0).getType();
                if (kind.equals("string") || kind.equals("template_string")) {
                    return "throw";
                }
            }
            return null;
        });
    }

    /**
     * Debugging leftovers: console output and debugger statements.
     * @return where they are
     */
    public List<Spot> debugCalls() {
        Set<String> consoleMethods = Set.of("log", "debug", "info", "trace", "dir", "table");
        return spots((file, node, parent) -> {
            if (node.getType().equals("debugger_statement")) {
                return "debugger";
            }
            if (node.getType().equals("call_expression")) {
                TSNode callee = node.getChildByFieldName("function");
                if (!callee.isNull() && callee.getType().equals("member_expression")) {
                    String object = text(file, callee.getChildByFieldName("object"));
                    String property = text(file, callee.getChildByFieldName("property"));
                    if ("console".equals(object) && consoleMethods.contains(property)) {
                        return "console." + property;
                    }
                }
            }
            return null;
        });
    }

    /**
     * Calls that declare a test: {@code it}, {@code test} and their {@code only}, {@code skip} variants.
     * @return where they are
     */
    public List<Spot> tests() {
        return spots((file, node, parent) -> {
            if (node.getType().equals("call_expression")) {
                TSNode callee = node.getChildByFieldName("function");
                if (callee.isNull()) {
                    return null;
                }
                String name = callee.getType().equals("member_expression")
                        ? text(file, callee.getChildByFieldName("object")) : text(file, callee);
                if (("it".equals(name) || "test".equals(name)) && node.getChildByFieldName("arguments")
                        .getNamedChildCount() > 0) {
                    return name;
                }
            }
            return null;
        });
    }

    /**
     * Text of a node.
     * @param file the file the node is in
     * @param node the node
     * @return the text, or empty if the node is null
     */
    public static String text(JsFile file, TSNode node) {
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

    private static boolean isOfDialect(SourceFile file, Dialect dialect) {
        return file.getPath() != null && file.getContent() != null && dialect.accepts(file.getPath());
    }

    /** Visitor of a node and its parent. */
    private interface Visitor {
        void visit(TSNode node, TSNode parent);
    }

    /** Detector that returns the text of a spot, or null. */
    private interface Detector {
        String detect(JsFile file, TSNode node, TSNode parent);
    }

    private static void walk(TSNode node, TSNode parent, Visitor visitor) {
        visitor.visit(node, parent);
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            walk(node.getNamedChild(index), node, visitor);
        }
    }

    private List<Spot> spots(Detector detector) {
        List<Spot> found = new ArrayList<>();
        for (JsFile file : files) {
            walk(file.root(), null, (node, parent) -> {
                String what = detector.detect(file, node, parent);
                if (what != null) {
                    found.add(new Spot(file.path(), lineOf(node), what));
                }
            });
        }
        return List.copyOf(found);
    }

    private String functionName(JsFile file, TSNode node, TSNode parent) {
        String type = node.getType();
        if (type.equals("function_declaration") || type.equals("generator_function_declaration")
                || type.equals("method_definition")) {
            return text(file, node.getChildByFieldName("name"));
        }
        if (parent == null) {
            return null;
        }
        String parentType = parent.getType();
        if (parentType.equals("variable_declarator") || parentType.equals("pair")) {
            TSNode name = parent.getChildByFieldName(parentType.equals("pair") ? "key" : "name");
            return name.isNull() ? null : text(file, name);
        }
        if (parentType.equals("assignment_expression")) {
            return text(file, parent.getChildByFieldName("left"));
        }
        if (parentType.equals("public_field_definition") || parentType.equals("field_definition")) {
            TSNode name = fieldNameOf(parent);
            return name.isNull() ? null : text(file, name);
        }
        return null;
    }

    private JsFunction describe(JsFile file, TSNode node, String name) {
        int[] depth = {0, lineOf(node)};
        TSNode body = node.getChildByFieldName("body");
        int statements = body.isNull() ? 0 : body.getType().equals("statement_block") ? statementCount(body) : 1;
        if (!body.isNull()) {
            nesting(body, 0, depth);
        }
        return new JsFunction(file.path(), name, lineOf(node), endLineOf(node), parameterCount(node), statements,
                depth[0], depth[1], 1 + (body.isNull() ? 0 : decisions(file, body)));
    }

    private int parameterCount(TSNode function) {
        TSNode parameters = function.getChildByFieldName("parameters");
        if (!parameters.isNull()) {
            return parameters.getNamedChildCount();
        }
        return function.getChildByFieldName("parameter").isNull() ? 0 : 1;
    }

    private int statementCount(TSNode node) {
        int count = 0;
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            count += (STATEMENTS.contains(child.getType()) || FUNCTIONS.contains(child.getType()) ? 1 : 0)
                    + statementCount(child);
        }
        return count;
    }

    private void nesting(TSNode node, int current, int[] deepest) {
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            if (FUNCTIONS.contains(child.getType())) {
                continue;
            }
            int next = NESTING.contains(child.getType()) ? current + 1 : current;
            if (next > deepest[0]) {
                deepest[0] = next;
                deepest[1] = lineOf(child);
            }
            nesting(child, next, deepest);
        }
    }

    private int decisions(JsFile file, TSNode node) {
        int count = 0;
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode child = node.getNamedChild(index);
            if (FUNCTIONS.contains(child.getType())) {
                continue;
            }
            String type = child.getType();
            boolean decision = Set.of("if_statement", "for_statement", "for_in_statement", "while_statement",
                    "do_statement", "switch_case", "catch_clause", "ternary_expression").contains(type);
            if (type.equals("binary_expression")) {
                String operator = text(file, child.getChildByFieldName("operator"));
                decision = "&&".equals(operator) || "||".equals(operator) || "??".equals(operator);
            }
            count += (decision ? 1 : 0) + decisions(file, child);
        }
        return count;
    }

    private JsClass describeClass(JsFile file, TSNode node) {
        TSNode body = node.getChildByFieldName("body");
        int methods = 0;
        List<String> fields = new ArrayList<>();
        for (int index = 0; !body.isNull() && index < body.getNamedChildCount(); index++) {
            TSNode member = body.getNamedChild(index);
            if (member.getType().equals("method_definition") || member.getType().equals("abstract_method_signature")) {
                methods++;
                if (text(file, member.getChildByFieldName("name")).equals("constructor")) {
                    thisAssignments(file, member, fields);
                    parameterProperties(file, member, fields);
                }
            } else if (member.getType().equals("field_definition") || member.getType().equals("public_field_definition")) {
                String name = text(file, fieldNameOf(member));
                if (!fields.contains(name)) {
                    fields.add(name);
                }
            }
        }
        boolean extendsOther = false;
        boolean implementsOther = false;
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            TSNode heritage = node.getNamedChild(index);
            if (!heritage.getType().equals("class_heritage")) {
                continue;
            }
            // In JavaScript class_heritage is the extends; in TypeScript it carries extends_clause or implements_clause.
            boolean typed = false;
            for (int child = 0; child < heritage.getNamedChildCount(); child++) {
                String clause = heritage.getNamedChild(child).getType();
                extendsOther |= clause.equals("extends_clause");
                implementsOther |= clause.equals("implements_clause");
                typed |= clause.equals("extends_clause") || clause.equals("implements_clause");
            }
            extendsOther |= !typed;
        }
        TSNode name = node.getChildByFieldName("name");
        return new JsClass(file.path(), name.isNull() ? "(anónima)" : text(file, name), lineOf(node), methods,
                fields.size(), extendsOther, node.getType().equals("abstract_class_declaration"), implementsOther);
    }

    private static TSNode fieldNameOf(TSNode member) {
        TSNode property = member.getChildByFieldName("property");
        return property.isNull() ? member.getChildByFieldName("name") : property;
    }

    // TypeScript constructor parameters with a modifier (private http: HttpClient) declare a field.
    private void parameterProperties(JsFile file, TSNode constructor, List<String> fields) {
        TSNode parameters = constructor.getChildByFieldName("parameters");
        for (int index = 0; !parameters.isNull() && index < parameters.getNamedChildCount(); index++) {
            TSNode parameter = parameters.getNamedChild(index);
            boolean property = false;
            for (int child = 0; child < parameter.getNamedChildCount(); child++) {
                String type = parameter.getNamedChild(child).getType();
                property |= type.equals("accessibility_modifier") || type.equals("override_modifier");
            }
            property |= text(file, parameter).startsWith("readonly ");
            TSNode pattern = parameter.getChildByFieldName("pattern");
            if (property && !pattern.isNull() && !fields.contains(text(file, pattern))) {
                fields.add(text(file, pattern));
            }
        }
    }

    private void thisAssignments(JsFile file, TSNode node, List<String> fields) {
        walk(node, null, (child, parent) -> {
            if (child.getType().equals("assignment_expression")) {
                TSNode left = child.getChildByFieldName("left");
                if (!left.isNull() && left.getType().equals("member_expression")
                        && left.getChildByFieldName("object").getType().equals("this")) {
                    String name = text(file, left.getChildByFieldName("property"));
                    if (!fields.contains(name)) {
                        fields.add(name);
                    }
                }
            }
        });
    }

    private void collectNames(JsFile file, TSNode node, TSNode parent, List<JsName> found) {
        String type = node.getType();
        boolean topLevel = parent != null && parent.getType().equals("lexical_declaration")
                && isModuleLevel(parent.getParent());
        if (type.equals("class_declaration") || type.equals("abstract_class_declaration")
                || type.equals("interface_declaration") || type.equals("type_alias_declaration")
                || type.equals("enum_declaration")) {
            add(found, file, node.getChildByFieldName("name"), Kind.CLASS, false, false);
        } else if (type.equals("function_declaration") || type.equals("method_definition")) {
            add(found, file, node.getChildByFieldName("name"), Kind.FUNCTION, false, false);
            parameters(file, node, found, false);
        } else if (type.equals("variable_declarator")) {
            TSNode name = node.getChildByFieldName("name");
            if (!name.isNull() && name.getType().equals("identifier")) {
                boolean constant = topLevel && text(file, parent.getChild(0)).equals("const");
                boolean loop = parent != null && parent.getParent() != null
                        && parent.getParent().getType().startsWith("for");
                add(found, file, name, Kind.VARIABLE, constant, loop);
            }
            TSNode value = node.getChildByFieldName("value");
            if (!value.isNull() && FUNCTIONS.contains(value.getType())) {
                parameters(file, value, found, false);
            }
        } else if (type.equals("field_definition") || type.equals("public_field_definition")) {
            add(found, file, fieldNameOf(node), Kind.FIELD, false, false);
        } else if ((type.equals("arrow_function") || type.equals("function_expression"))
                && functionName(file, node, parent) == null) {
            parameters(file, node, found, true);
        }
    }

    private static boolean isNotAValue(TSNode parent) {
        return parent != null && !parent.isNull() && NON_VALUE_STRING_PARENTS.contains(parent.getType());
    }

    /**
     * A declaration sits at module level when its parent is the program, or an {@code export} directly under it.
     * @param container the parent of the declaration
     * @return true at module level
     */
    private static boolean isModuleLevel(TSNode container) {
        if (container == null || container.isNull()) {
            return false;
        }
        if (container.getType().equals("program")) {
            return true;
        }
        TSNode outer = container.getParent();
        return container.getType().equals("export_statement") && outer != null && !outer.isNull()
                && outer.getType().equals("program");
    }

    private void parameters(JsFile file, TSNode function, List<JsName> found, boolean callback) {
        TSNode parameters = function.getChildByFieldName("parameters");
        if (parameters.isNull()) {
            TSNode single = function.getChildByFieldName("parameter");
            if (!single.isNull()) {
                add(found, file, single, Kind.PARAMETER, false, callback);
            }
            return;
        }
        for (int index = 0; index < parameters.getNamedChildCount(); index++) {
            TSNode parameter = parameters.getNamedChild(index);
            TSNode target = parameter.getType().equals("assignment_pattern")
                    ? parameter.getChildByFieldName("left") : parameter;
            if (parameter.getType().equals("required_parameter") || parameter.getType().equals("optional_parameter")) {
                target = parameter.getChildByFieldName("pattern");
            }
            if (target.getType().equals("identifier")) {
                add(found, file, target, Kind.PARAMETER, false, callback);
            }
        }
    }

    private void add(List<JsName> found, JsFile file, TSNode name, Kind kind, boolean constant, boolean loop) {
        if (name != null && !name.isNull() && (name.getType().equals("identifier")
                || name.getType().equals("type_identifier") || name.getType().endsWith("property_identifier"))) {
            String text = text(file, name);
            found.add(new JsName(file.path(), text.startsWith("#") ? text.substring(1) : text, lineOf(name), kind,
                    constant, loop));
        }
    }

    private List<TopLevel> declarations(JsFile file, boolean imports, boolean variables, boolean functions) {
        List<TopLevel> found = new ArrayList<>();
        TSNode root = file.root();
        for (int index = 0; index < root.getNamedChildCount(); index++) {
            TSNode statement = root.getNamedChild(index);
            String type = statement.getType();
            if (imports && type.equals("import_statement")) {
                importedNames(file, statement, found);
            } else if (variables && (type.equals("lexical_declaration") || type.equals("variable_declaration"))) {
                for (int child = 0; child < statement.getNamedChildCount(); child++) {
                    TSNode declarator = statement.getNamedChild(child);
                    TSNode name = declarator.getChildByFieldName("name");
                    if (!name.isNull() && name.getType().equals("identifier")) {
                        found.add(new TopLevel(file.path(), text(file, name), lineOf(name), "VARIABLE"));
                    }
                }
            } else if (functions && type.equals("function_declaration")) {
                TSNode name = statement.getChildByFieldName("name");
                found.add(new TopLevel(file.path(), text(file, name), lineOf(name), "FUNCTION"));
            }
        }
        return found;
    }

    private void importedNames(JsFile file, TSNode statement, List<TopLevel> found) {
        walk(statement, null, (node, parent) -> {
            if (!node.getType().equals("identifier") || parent == null) {
                return;
            }
            String where = parent.getType();
            boolean bound = where.equals("import_clause") || where.equals("namespace_import");
            if (where.equals("import_specifier")) {
                TSNode alias = parent.getChildByFieldName("alias");
                bound = alias.isNull() ? node.getStartByte() == parent.getStartByte()
                        : node.getStartByte() == alias.getStartByte();
            }
            if (bound) {
                found.add(new TopLevel(file.path(), text(file, node), lineOf(node), "IMPORT"));
            }
        });
    }

    private int occurrences(JsFile file, String name) {
        int[] count = {0};
        walk(file.root(), null, (node, parent) -> {
            String type = node.getType();
            boolean identifier = type.equals("identifier") || type.equals("shorthand_property_identifier")
                    || type.equals("jsx_identifier") || type.equals("type_identifier");
            if (identifier && text(file, node).equals(name)) {
                count[0]++;
            }
        });
        return count[0];
    }

    /**
     * Applies an action to every node, for callers that need their own traversal.
     * @param file the file
     * @param action what to do with each node
     */
    public static void forEachNode(JsFile file, Consumer<TSNode> action) {
        walk(file.root(), null, (node, parent) -> action.accept(node));
    }
}
