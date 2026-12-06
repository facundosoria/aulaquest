package ar.edu.utn.frc.tup.p4.criteria.check.endpoints;

import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes.Route;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes.Scan;
import ar.edu.utn.frc.tup.p4.criteria.check.java.JavaProject;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MarkerAnnotationExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The HTTP routes of a Java backend, read from the JavaParser tree: the Spring mappings ({@code @RequestMapping} of
 * the class plus {@code @GetMapping}, {@code @PostMapping}, etc. of the methods) and the contexts of the JDK server
 * ({@code HttpServer.createContext} plus the comparisons with {@code getRequestMethod()}). Paths may be literals,
 * constants or concatenations of both; anything else counts as unresolved.
 */
@SuppressWarnings({
    "PMD.CommentSize",
    "PMD.GodClass",
    "PMD.AvoidDuplicateLiterals",
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.CognitiveComplexity",
    "PMD.LiteralsFirstInComparisons"})
public final class JavaRoutes {

    /** Maximum depth when resolving a constant that points to another one. */
    private static final int MAX_DEPTH = 8;

    /** Spring annotations with their HTTP method. */
    private static final Map<String, String> SPRING = Map.of("GetMapping", "GET", "PostMapping", "POST",
            "PutMapping", "PUT", "DeleteMapping", "DELETE", "PatchMapping", "PATCH");

    /** Annotation attributes that carry the path. */
    private static final Set<String> PATH_ATTRIBUTES = Set.of("value", "path");

    /** Text constants of the project, by simple name and by {@code Class.NAME}. */
    private final Map<String, Expression> constants = new HashMap<>();

    /** Classes of the project by simple name, to follow a handler to its declaration. */
    private final Map<String, ClassOrInterfaceDeclaration> classes = new HashMap<>();

    /** File of each compilation unit. */
    private final Map<CompilationUnit, String> pathOf = new HashMap<>();

    /** Routes found. */
    private final List<Route> routes = new ArrayList<>();

    /** Declarations with a path that could not be resolved. */
    private int unresolved;

    private JavaRoutes() {
    }

    /**
     * Reads the routes of a Java submission.
     * @param project the read submission
     * @return the routes and how many were left unresolved
     */
    public static Scan read(JavaProject project) {
        JavaRoutes reader = new JavaRoutes();
        for (JavaProject.ParsedFile file : project.parsed()) {
            reader.pathOf.put(file.unit(), file.path());
            reader.index(file.unit());
        }
        for (JavaProject.ParsedFile file : project.parsed()) {
            reader.spring(file.unit(), file.path());
            reader.jdk(file.unit(), file.path());
        }
        return new Scan(List.copyOf(reader.routes), reader.unresolved);
    }

    private void index(CompilationUnit unit) {
        for (ClassOrInterfaceDeclaration type : unit.findAll(ClassOrInterfaceDeclaration.class)) {
            classes.putIfAbsent(type.getNameAsString(), type);
            for (FieldDeclaration field : type.getFields()) {
                for (VariableDeclarator variable : field.getVariables()) {
                    variable.getInitializer().ifPresent(initializer -> {
                        constants.putIfAbsent(variable.getNameAsString(), initializer);
                        constants.putIfAbsent(type.getNameAsString() + "." + variable.getNameAsString(), initializer);
                    });
                }
            }
        }
    }

    // --- Spring --------------------------------------------------------------------------------------------------

    private void spring(CompilationUnit unit, String file) {
        for (ClassOrInterfaceDeclaration type : unit.findAll(ClassOrInterfaceDeclaration.class)) {
            List<String> prefixes = prefixesOf(type);
            for (MethodDeclaration method : type.getMethods()) {
                for (AnnotationExpr annotation : method.getAnnotations()) {
                    String name = annotation.getNameAsString();
                    if (SPRING.containsKey(name)) {
                        add(file, lineOf(method), List.of(SPRING.get(name)), prefixes, pathsOf(annotation));
                    } else if (name.equals("RequestMapping")) {
                        List<String> verbs = verbsOf(annotation);
                        add(file, lineOf(method), verbs.isEmpty() ? List.of(Routes.ANY) : verbs, prefixes,
                                pathsOf(annotation));
                    }
                }
            }
        }
    }

    private List<String> prefixesOf(ClassOrInterfaceDeclaration type) {
        for (AnnotationExpr annotation : type.getAnnotations()) {
            if (annotation.getNameAsString().equals("RequestMapping")) {
                return pathsOf(annotation);
            }
        }
        return List.of("");
    }

    private void add(String file, int line, List<String> verbs, List<String> prefixes, List<String> paths) {
        for (String verb : verbs) {
            for (String prefix : prefixes) {
                for (String path : paths) {
                    routes.add(new Route(verb, Routes.join(prefix, path), file, line));
                }
            }
        }
    }

    // The paths of a mapping annotation; empty means "the prefix alone".
    private List<String> pathsOf(AnnotationExpr annotation) {
        if (annotation instanceof MarkerAnnotationExpr) {
            return List.of("");
        }
        if (annotation instanceof SingleMemberAnnotationExpr single) {
            return expand(single.getMemberValue());
        }
        if (annotation instanceof NormalAnnotationExpr normal) {
            return normal.getPairs().stream().filter(pair -> PATH_ATTRIBUTES.contains(pair.getNameAsString()))
                    .findFirst().map(pair -> expand(pair.getValue())).orElse(List.of(""));
        }
        return List.of("");
    }

    private List<String> expand(Expression value) {
        List<String> found = new ArrayList<>();
        if (value instanceof ArrayInitializerExpr array) {
            array.getValues().forEach(item -> eval(item).ifPresentOrElse(found::add, () -> unresolved++));
        } else {
            eval(value).ifPresentOrElse(found::add, () -> unresolved++);
        }
        return found.isEmpty() ? List.of() : found;
    }

    private List<String> verbsOf(AnnotationExpr annotation) {
        if (!(annotation instanceof NormalAnnotationExpr normal)) {
            return List.of();
        }
        Set<String> verbs = new LinkedHashSet<>();
        normal.getPairs().stream().filter(pair -> pair.getNameAsString().equals("method")).forEach(pair -> {
            Expression value = pair.getValue();
            List<Expression> items = value instanceof ArrayInitializerExpr array ? array.getValues() : List.of(value);
            items.forEach(item -> verbs.add(lastName(item).toUpperCase(Locale.ROOT)));
        });
        return List.copyOf(verbs);
    }

    private static String lastName(Expression expression) {
        if (expression instanceof FieldAccessExpr access) {
            return access.getNameAsString();
        }
        return expression instanceof NameExpr name ? name.getNameAsString() : expression.toString();
    }

    // --- JDK HttpServer -------------------------------------------------------------------------------------------

    private void jdk(CompilationUnit unit, String file) {
        for (MethodCallExpr call : unit.findAll(MethodCallExpr.class)) {
            if (!call.getNameAsString().equals("createContext") || call.getArguments().isEmpty()) {
                continue;
            }
            Optional<String> path = eval(call.getArgument(0));
            if (path.isEmpty()) {
                unresolved++;
                continue;
            }
            Set<String> verbs = call.getArguments().size() > 1 ? verbsIn(call.getArgument(1), call) : Set.of();
            List<String> declared = verbs.isEmpty() ? List.of(Routes.ANY) : List.copyOf(verbs);
            declared.forEach(verb -> routes.add(new Route(verb, path.get(), file, lineOf(call))));
        }
    }

    // The HTTP methods the handler compares with {@code getRequestMethod()}; empty when it could not be seen.
    private Set<String> verbsIn(Expression handler, Node context) {
        List<Node> scopes = new ArrayList<>();
        if (handler instanceof LambdaExpr || handler instanceof ObjectCreationExpr) {
            scopes.add(handler);
        } else if (handler instanceof MethodReferenceExpr reference) {
            context.findAncestor(ClassOrInterfaceDeclaration.class).ifPresent(type -> type
                    .getMethodsByName(reference.getIdentifier()).forEach(scopes::add));
        } else if (handler instanceof NameExpr name) {
            handlerClass(name.getNameAsString()).ifPresent(scopes::add);
        }
        Set<String> verbs = new LinkedHashSet<>();
        for (Node scope : new HashSet<>(scopes)) {
            if (scope instanceof ObjectCreationExpr creation && creation.getAnonymousClassBody().isEmpty()) {
                handlerClass(creation.getType().getNameAsString()).ifPresent(type -> collectVerbs(type, verbs));
            } else {
                collectVerbs(scope, verbs);
            }
        }
        return verbs;
    }

    private Optional<Node> handlerClass(String name) {
        // A local variable or a field is resolved by the type it was created with, which is almost always the name.
        String typeName = name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
        ClassOrInterfaceDeclaration type = classes.getOrDefault(name, classes.get(typeName));
        return Optional.<Node>ofNullable(type);
    }

    private static void collectVerbs(Node scope, Set<String> verbs) {
        scope.findAll(StringLiteralExpr.class).forEach(literal -> {
            String value = literal.getValue().toUpperCase(Locale.ROOT);
            if (Routes.METHODS.contains(value)) {
                verbs.add(value);
            }
        });
    }

    // --- Constants ------------------------------------------------------------------------------------------------

    private Optional<String> eval(Expression expression) {
        return eval(expression, 0);
    }

    private Optional<String> eval(Expression expression, int depth) {
        if (depth > MAX_DEPTH) {
            return Optional.empty();
        }
        if (expression instanceof StringLiteralExpr literal) {
            return Optional.of(literal.getValue());
        }
        if (expression instanceof TextBlockLiteralExpr block) {
            return Optional.of(block.getValue());
        }
        if (expression instanceof EnclosedExpr enclosed) {
            return eval(enclosed.getInner(), depth + 1);
        }
        if (expression instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.PLUS) {
            Optional<String> left = eval(binary.getLeft(), depth + 1);
            Optional<String> right = eval(binary.getRight(), depth + 1);
            return left.isPresent() && right.isPresent() ? Optional.of(left.get() + right.get()) : Optional.empty();
        }
        if (expression instanceof NameExpr name) {
            return Optional.ofNullable(constants.get(name.getNameAsString()))
                    .flatMap(value -> eval(value, depth + 1));
        }
        if (expression instanceof FieldAccessExpr access) {
            String key = access.getScope() + "." + access.getNameAsString();
            Expression value = constants.getOrDefault(key, constants.get(access.getNameAsString()));
            return Optional.ofNullable(value).flatMap(found -> eval(found, depth + 1));
        }
        return Optional.empty();
    }

    private static int lineOf(Node node) {
        return node.getBegin().map(position -> position.line).orElse(1);
    }
}
