package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The Java files of a solution parsed with JavaParser, with the declarations the Java criteria count
 * as units: functions, classes, names and the code that can be dead. Only the code is read; nothing
 * is compiled or executed. A file that does not parse is kept for PMD but contributes no units.
 */
@SuppressWarnings({"PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public final class JavaProject {

    /** Name of the parser in the evidence. */
    public static final String TOOL = "javaparser";

    /** Where Maven leaves the version of the parser inside its jar. */
    private static final String VERSION_RESOURCE =
            "/META-INF/maven/com.github.javaparser/javaparser-core/pom.properties";

    /** Extension of the files this project looks at. */
    private static final String EXTENSION = ".java";

    /** The Java files, sorted by path. */
    private final List<SourceFile> files;

    /** Parsed files, sorted by path. */
    private final List<ParsedFile> parsed;

    /**
     * A parsed file.
     *
     * @param path path of the file
     * @param unit the parsed source
     * @param lines number of physical lines
     */
    public record ParsedFile(String path, CompilationUnit unit, int lines) {
    }

    /**
     * A declaration located in a file.
     *
     * @param file path of the file
     * @param name simple name of the declaration
     * @param begin first line
     * @param end last line
     * @param node the declaration in the syntax tree
     */
    public record Span(String file, String name, int begin, int end, Node node) {
    }

    private JavaProject(List<SourceFile> javaFiles, List<ParsedFile> parsedFiles) {
        this.files = javaFiles;
        this.parsed = parsedFiles;
    }

    /**
     * Reads the Java files of a solution.
     * @param all every file of the solution
     * @return the project, with the files that end in {@code .java} sorted by path
     */
    public static JavaProject of(List<SourceFile> all) {
        List<SourceFile> java = all.stream()
                .filter(file -> file.getPath() != null && file.getPath().endsWith(EXTENSION)
                        && file.getContent() != null)
                .sorted(Comparator.comparing(SourceFile::getPath)).toList();
        JavaParser parser = new JavaParser(new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
        List<ParsedFile> parsedFiles = new ArrayList<>();
        for (SourceFile file : java) {
            ParseResult<CompilationUnit> result = parser.parse(file.getContent());
            if (result.isSuccessful()) {
                result.getResult().ifPresent(unit -> parsedFiles.add(new ParsedFile(file.getPath(), unit,
                        file.getContent().split("\r\n|\r|\n", -1).length)));
            }
        }
        return new JavaProject(java, List.copyOf(parsedFiles));
    }

    /**
     * Exact version of JavaParser, read from its own jar.
     * @return the version, or {@code unknown} if the jar does not say
     */
    public static String version() {
        try (java.io.InputStream stream = JavaParser.class.getResourceAsStream(VERSION_RESOURCE)) {
            if (stream == null) {
                return "unknown";
            }
            java.util.Properties properties = new java.util.Properties();
            properties.load(stream);
            return properties.getProperty("version", "unknown");
        } catch (java.io.IOException failure) {
            return "unknown";
        }
    }

    /**
     * Whether the solution has any Java file.
     * @return true when there are none
     */
    public boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * The Java files, which are the ones PMD analyzes.
     * @return the files, sorted by path
     */
    public List<SourceFile> files() {
        return files;
    }

    /**
     * The files that parsed.
     * @return the parsed files, sorted by path
     */
    public List<ParsedFile> parsed() {
        return parsed;
    }

    /**
     * Methods and constructors: the functions of the solution.
     * @return one span per function
     */
    public List<Span> functions() {
        List<Span> spans = new ArrayList<>();
        for (ParsedFile file : parsed) {
            file.unit().findAll(CallableDeclaration.class).forEach(callable -> {
                if (callable instanceof MethodDeclaration || callable instanceof ConstructorDeclaration) {
                    spans.add(span(file.path(), callable.getNameAsString(), callable));
                }
            });
        }
        return List.copyOf(spans);
    }

    /**
     * Classes, enums and records: the units that can have too many responsibilities.
     * @return one span per type, interfaces excluded
     */
    public List<Span> classes() {
        List<Span> spans = new ArrayList<>();
        for (ParsedFile file : parsed) {
            file.unit().findAll(TypeDeclaration.class).forEach(type -> {
                boolean concrete = type instanceof EnumDeclaration || type instanceof RecordDeclaration
                        || type instanceof ClassOrInterfaceDeclaration declaration && !declaration.isInterface();
                if (concrete) {
                    spans.add(span(file.path(), type.getNameAsString(), type));
                }
            });
        }
        return List.copyOf(spans);
    }

    /**
     * Every declared type, interfaces included.
     * @return one span per type
     */
    public List<Span> types() {
        List<Span> spans = new ArrayList<>();
        for (ParsedFile file : parsed) {
            file.unit().findAll(TypeDeclaration.class)
                    .forEach(type -> spans.add(span(file.path(), type.getNameAsString(), type)));
        }
        return List.copyOf(spans);
    }

    /**
     * Declarations of fields, one per variable.
     * @param privateOnly whether to keep only the private ones
     * @return one span per field variable
     */
    public List<Span> fields(boolean privateOnly) {
        List<Span> spans = new ArrayList<>();
        for (ParsedFile file : parsed) {
            for (FieldDeclaration field : file.unit().findAll(FieldDeclaration.class)) {
                if (!privateOnly || field.isPrivate()) {
                    field.getVariables().forEach(variable -> spans.add(variable(file.path(), variable)));
                }
            }
        }
        return List.copyOf(spans);
    }

    /**
     * Declarations of local variables, one per variable.
     * @return one span per local variable
     */
    public List<Span> locals() {
        List<Span> spans = new ArrayList<>();
        for (ParsedFile file : parsed) {
            for (VariableDeclarationExpr declaration : file.unit().findAll(VariableDeclarationExpr.class)) {
                declaration.getVariables().forEach(variable -> spans.add(variable(file.path(), variable)));
            }
        }
        return List.copyOf(spans);
    }

    /**
     * Parameters of methods and constructors.
     * @return one span per parameter
     */
    public List<Span> parameters() {
        List<Span> spans = new ArrayList<>();
        for (ParsedFile file : parsed) {
            file.unit().findAll(Parameter.class).stream()
                    .filter(parameter -> parameter.getParentNode().filter(CallableDeclaration.class::isInstance)
                            .isPresent())
                    .forEach(parameter -> spans.add(span(file.path(), parameter.getNameAsString(), parameter)));
        }
        return List.copyOf(spans);
    }

    /**
     * Parameters that a function could leave unused by mistake: those of every method except the entry
     * point {@code main} and the methods that override another one, whose signature is not the student's choice.
     * @return one span per parameter
     */
    public List<Span> usableParameters() {
        List<Span> spans = new ArrayList<>();
        for (Span parameter : parameters()) {
            boolean imposed = parameter.node().getParentNode().filter(MethodDeclaration.class::isInstance)
                    .map(MethodDeclaration.class::cast).filter(this::signatureIsImposed).isPresent();
            if (!imposed) {
                spans.add(parameter);
            }
        }
        return List.copyOf(spans);
    }

    /**
     * Whether a method has the signature of the entry point or of an overridden method.
     * @param method the method
     * @return true when its parameters are not the student's choice
     */
    public boolean signatureIsImposed(MethodDeclaration method) {
        return method.isAnnotationPresent("Override")
                || method.isStatic() && "main".equals(method.getNameAsString());
    }

    /**
     * Private methods.
     * @return one span per private method
     */
    public List<Span> privateMethods() {
        return functions().stream()
                .filter(span -> span.node() instanceof MethodDeclaration method && method.isPrivate()).toList();
    }

    /**
     * Imports that name a type or a package.
     * @return one span per import
     */
    public List<Span> imports() {
        List<Span> spans = new ArrayList<>();
        for (ParsedFile file : parsed) {
            file.unit().getImports().forEach(declaration -> spans.add(span(file.path(),
                    declaration.getNameAsString(), declaration)));
        }
        return List.copyOf(spans);
    }

    /**
     * The innermost function that contains a line.
     * @param file path of the file
     * @param line a line of the file
     * @return the function, or empty if the line is outside every function
     */
    public Optional<Span> functionAt(String file, int line) {
        return innermost(functions(), file, line);
    }

    /**
     * The innermost class, enum or record that contains a line.
     * @param file path of the file
     * @param line a line of the file
     * @return the type, or empty if the line is outside every class
     */
    public Optional<Span> classAt(String file, int line) {
        return innermost(classes(), file, line);
    }

    /**
     * Number of physical lines of a file.
     * @param path path of the file
     * @return the number of lines, or zero if the file did not parse
     */
    public int linesOf(String path) {
        return parsed.stream().filter(file -> file.path().equals(path)).mapToInt(ParsedFile::lines).findFirst()
                .orElse(0);
    }

    private Optional<Span> innermost(List<Span> spans, String file, int line) {
        return spans.stream().filter(span -> span.file().equals(file) && span.begin() <= line && line <= span.end())
                .min(Comparator.comparingInt(span -> span.end() - span.begin()));
    }

    private Span variable(String file, VariableDeclarator variable) {
        return span(file, variable.getNameAsString(), variable);
    }

    private Span span(String file, String name, Node node) {
        int begin = node.getBegin().map(position -> position.line).orElse(0);
        int end = node.getEnd().map(position -> position.line).orElse(begin);
        return new Span(file, name, begin, end, node);
    }
}
