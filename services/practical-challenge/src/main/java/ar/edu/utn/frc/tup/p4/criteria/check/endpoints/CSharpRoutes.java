package ar.edu.utn.frc.tup.p4.criteria.check.endpoints;

import ar.edu.utn.frc.tup.p4.criteria.check.csharp.CSharpProject;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes.Route;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes.Scan;

import org.treesitter.TSNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The HTTP routes of a C# backend, read from the tree-sitter tree: the minimal APIs ({@code MapGet},
 * {@code MapPost}, etc., with {@code MapGroup} groups and the prefixes they carry) and the controllers
 * ({@code [Route]} of the class plus {@code [HttpGet]}, {@code [HttpPost]}, etc. of the methods, with
 * {@code [controller]} replaced by the class name). Only paths written as text are resolved; anything else counts
 * as unresolved.
 */
@SuppressWarnings({
    "PMD.CommentSize",
    "PMD.GodClass",
    "PMD.AvoidDuplicateLiterals",
    "PMD.CognitiveComplexity",
    "PMD.AvoidFieldNameMatchingMethodName",
    "PMD.AvoidInstantiatingObjectsInLoops",
    "PMD.LiteralsFirstInComparisons"})
public final class CSharpRoutes {

    /** Minimal API methods with their HTTP method. */
    private static final Map<String, String> MINIMAL = Map.of("MapGet", "GET", "MapPost", "POST", "MapPut", "PUT",
            "MapDelete", "DELETE", "MapPatch", "PATCH");

    /** Controller attributes with their HTTP method. */
    private static final Map<String, String> ATTRIBUTES = Map.of("HttpGet", "GET", "HttpPost", "POST", "HttpPut",
            "PUT", "HttpDelete", "DELETE", "HttpPatch", "PATCH", "HttpHead", "HEAD", "HttpOptions", "OPTIONS");

    /** Quotes that open and close a raw text literal. */
    private static final int RAW_QUOTES = 3;

    /** Routes found. */
    private final List<Route> routes = new ArrayList<>();

    /** Declarations with a path that could not be resolved. */
    private int unresolved;

    private CSharpRoutes() {
    }

    /**
     * Reads the routes of a C# submission.
     * @param project the read submission
     * @return the routes and how many were left unresolved
     */
    public static Scan read(CSharpProject project) {
        CSharpRoutes reader = new CSharpRoutes();
        for (CSharpProject.CsFile file : project.files()) {
            Map<String, String> groups = new HashMap<>();
            walk(file.root(), node -> reader.groupOf(file, node, groups));
            walk(file.root(), node -> reader.minimal(file, node, groups));
            walk(file.root(), node -> reader.controller(file, node));
        }
        return new Scan(List.copyOf(reader.routes), reader.unresolved);
    }

    private static void walk(TSNode node, Consumer<TSNode> visitor) {
        visitor.accept(node);
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            walk(node.getNamedChild(index), visitor);
        }
    }

    // --- Minimal APIs -----------------------------------------------------------------------------------------------

    // Records {@code var api = app.MapGroup("/api")}: the prefix the name carries.
    private void groupOf(CSharpProject.CsFile file, TSNode node, Map<String, String> groups) {
        if (!node.getType().equals("variable_declarator")) {
            return;
        }
        TSNode name = firstNamed(node, "identifier");
        TSNode initializer = initializerOf(node);
        if (name != null && initializer != null && mentionsGroup(file, initializer)) {
            groups.put(CSharpProject.text(file, name), prefixOf(file, initializer, groups));
        }
    }

    private boolean mentionsGroup(CSharpProject.CsFile file, TSNode expression) {
        boolean[] found = {false};
        walk(expression, node -> found[0] |= node.getType().equals("invocation_expression")
                && calledName(file, node).equals("MapGroup"));
        return found[0];
    }

    private void minimal(CSharpProject.CsFile file, TSNode node, Map<String, String> groups) {
        if (!node.getType().equals("invocation_expression")) {
            return;
        }
        String called = calledName(file, node);
        boolean methods = called.equals("MapMethods");
        if (!MINIMAL.containsKey(called) && !methods) {
            return;
        }
        List<TSNode> arguments = argumentsOf(node);
        Optional<String> path = arguments.isEmpty() ? Optional.empty() : literal(file, arguments.get(0));
        if (path.isEmpty()) {
            unresolved++;
            return;
        }
        String prefix = prefixOf(file, receiverOf(node), groups);
        String full = Routes.join(prefix, path.get());
        int line = CSharpProject.lineOf(node);
        if (methods) {
            List<String> verbs = arguments.size() > 1 ? verbsIn(file, arguments.get(1)) : List.of();
            (verbs.isEmpty() ? List.of(Routes.ANY) : verbs).forEach(verb -> routes.add(
                    new Route(verb, full, file.path(), line)));
        } else {
            routes.add(new Route(MINIMAL.get(called), full, file.path(), line));
        }
    }

    private List<String> verbsIn(CSharpProject.CsFile file, TSNode argument) {
        List<String> verbs = new ArrayList<>();
        walk(argument, node -> {
            if (node.getType().contains("string_literal")) {
                String value = unquote(CSharpProject.text(file, node)).toUpperCase(java.util.Locale.ROOT);
                if (Routes.METHODS.contains(value)) {
                    verbs.add(value);
                }
            }
        });
        return verbs;
    }

    // The prefix of an expression: the one of its group, or the one carried by the {@code MapGroup} chain that forms it.
    private String prefixOf(CSharpProject.CsFile file, TSNode expression, Map<String, String> groups) {
        if (expression == null || expression.isNull()) {
            return "";
        }
        String type = expression.getType();
        if (type.equals("identifier")) {
            return groups.getOrDefault(CSharpProject.text(file, expression), "");
        }
        if (type.equals("invocation_expression")) {
            if (calledName(file, expression).equals("MapGroup")) {
                List<TSNode> arguments = argumentsOf(expression);
                Optional<String> path = arguments.isEmpty() ? Optional.empty() : literal(file, arguments.get(0));
                return Routes.join(prefixOf(file, receiverOf(expression), groups), path.orElse(""));
            }
            return prefixOf(file, receiverOf(expression), groups);
        }
        return "";
    }

    private static TSNode initializerOf(TSNode declarator) {
        // In the grammar the initializer is the child that follows the name; some versions wrap it.
        for (int index = 1; index < declarator.getNamedChildCount(); index++) {
            TSNode child = declarator.getNamedChild(index);
            if (child.getType().equals("equals_value_clause") && child.getNamedChildCount() > 0) {
                return child.getNamedChild(0);
            }
            if (!child.getType().equals("bracketed_argument_list")) {
                return child;
            }
        }
        return null;
    }

    // --- Controllers ------------------------------------------------------------------------------------------------

    private void controller(CSharpProject.CsFile file, TSNode node) {
        if (!node.getType().equals("class_declaration")) {
            return;
        }
        String className = text(file, node.getChildByFieldName("name"));
        List<String> prefixes = new ArrayList<>();
        for (TSNode attribute : attributesOf(node)) {
            if (attributeName(file, attribute).equals("Route")) {
                templateOf(file, attribute).ifPresent(prefixes::add);
            }
        }
        if (prefixes.isEmpty()) {
            prefixes.add("");
        }
        TSNode body = node.getChildByFieldName("body");
        for (int index = 0; !body.isNull() && index < body.getNamedChildCount(); index++) {
            TSNode member = body.getNamedChild(index);
            if (member.getType().equals("method_declaration")) {
                method(file, member, className, prefixes);
            }
        }
    }

    private void method(CSharpProject.CsFile file, TSNode member, String className, List<String> prefixes) {
        String action = text(file, member.getChildByFieldName("name"));
        Optional<String> own = Optional.empty();
        List<String> verbs = new ArrayList<>();
        List<String> templates = new ArrayList<>();
        for (TSNode attribute : attributesOf(member)) {
            String name = attributeName(file, attribute);
            if (ATTRIBUTES.containsKey(name)) {
                verbs.add(ATTRIBUTES.get(name));
                if (hasArguments(attribute)) {
                    Optional<String> template = templateOf(file, attribute);
                    template.ifPresentOrElse(templates::add, () -> unresolved++);
                }
            } else if (name.equals("Route")) {
                own = templateOf(file, attribute);
            }
        }
        if (verbs.isEmpty()) {
            return;
        }
        List<String> paths = templates.isEmpty() ? List.of(own.orElse("")) : templates;
        String controller = className.endsWith("Controller") ? className.substring(0,
                className.length() - "Controller".length()) : className;
        for (String verb : verbs) {
            for (String prefix : prefixes) {
                for (String path : paths) {
                    String full = path.startsWith("/") ? path : Routes.join(prefix, path);
                    routes.add(new Route(verb, full.replace("[controller]", controller)
                            .replace("[action]", action), file.path(), CSharpProject.lineOf(member)));
                }
            }
        }
    }

    private static List<TSNode> attributesOf(TSNode declaration) {
        List<TSNode> attributes = new ArrayList<>();
        for (int index = 0; index < declaration.getNamedChildCount(); index++) {
            TSNode child = declaration.getNamedChild(index);
            if (child.getType().equals("attribute_list")) {
                for (int item = 0; item < child.getNamedChildCount(); item++) {
                    if (child.getNamedChild(item).getType().equals("attribute")) {
                        attributes.add(child.getNamedChild(item));
                    }
                }
            }
        }
        return attributes;
    }

    private String attributeName(CSharpProject.CsFile file, TSNode attribute) {
        TSNode name = attribute.getChildByFieldName("name");
        String text = text(file, name.isNull() ? attribute.getNamedChild(0) : name);
        int dot = text.lastIndexOf('.');
        String simple = dot < 0 ? text : text.substring(dot + 1);
        return simple.endsWith("Attribute") ? simple.substring(0, simple.length() - "Attribute".length()) : simple;
    }

    private static boolean hasArguments(TSNode attribute) {
        for (int index = 0; index < attribute.getNamedChildCount(); index++) {
            if (attribute.getNamedChild(index).getType().equals("attribute_argument_list")
                    && attribute.getNamedChild(index).getNamedChildCount() > 0) {
                return true;
            }
        }
        return false;
    }

    private Optional<String> templateOf(CSharpProject.CsFile file, TSNode attribute) {
        for (int index = 0; index < attribute.getNamedChildCount(); index++) {
            TSNode list = attribute.getNamedChild(index);
            if (list.getType().equals("attribute_argument_list") && list.getNamedChildCount() > 0) {
                return literal(file, list.getNamedChild(0));
            }
        }
        return Optional.of("");
    }

    // --- Tree utilities --------------------------------------------------------------------------------------------

    // Name of the method an invocation calls: {@code MapGet} in {@code app.MapGet(...)}.
    private String calledName(CSharpProject.CsFile file, TSNode invocation) {
        TSNode function = invocation.getChildByFieldName("function");
        if (function.isNull()) {
            return "";
        }
        if (function.getType().equals("member_access_expression")) {
            return text(file, function.getChildByFieldName("name"));
        }
        return text(file, function);
    }

    private static TSNode receiverOf(TSNode invocation) {
        TSNode function = invocation.getChildByFieldName("function");
        return !function.isNull() && function.getType().equals("member_access_expression")
                ? function.getChildByFieldName("expression") : null;
    }

    private static List<TSNode> argumentsOf(TSNode invocation) {
        List<TSNode> found = new ArrayList<>();
        TSNode list = invocation.getChildByFieldName("arguments");
        for (int index = 0; !list.isNull() && index < list.getNamedChildCount(); index++) {
            TSNode argument = list.getNamedChild(index);
            found.add(argument.getType().equals("argument") && argument.getNamedChildCount() > 0
                    ? argument.getNamedChild(0) : argument);
        }
        return found;
    }

    private static TSNode firstNamed(TSNode node, String type) {
        for (int index = 0; index < node.getNamedChildCount(); index++) {
            if (node.getNamedChild(index).getType().equals(type)) {
                return node.getNamedChild(index);
            }
        }
        return null;
    }

    // The text of a string literal; empty when the node is not a literal.
    private Optional<String> literal(CSharpProject.CsFile file, TSNode node) {
        TSNode target = node.getType().equals("attribute_argument") && node.getNamedChildCount() > 0
                ? node.getNamedChild(node.getNamedChildCount() - 1) : node;
        if (target.getType().contains("string_literal")) {
            return Optional.of(unquote(CSharpProject.text(file, target)));
        }
        return Optional.empty();
    }

    private static String unquote(String text) {
        String clean = text.strip();
        if (clean.startsWith("@") || clean.startsWith("$")) {
            clean = clean.substring(1);
        }
        if (clean.startsWith("\"\"\"") && clean.endsWith("\"\"\"") && clean.length() >= 2 * RAW_QUOTES) {
            return clean.substring(RAW_QUOTES, clean.length() - RAW_QUOTES);
        }
        return clean.length() >= 2 && clean.startsWith("\"") && clean.endsWith("\"")
                ? clean.substring(1, clean.length() - 1) : clean;
    }

    private String text(CSharpProject.CsFile file, TSNode node) {
        return node == null || node.isNull() ? "" : CSharpProject.text(file, node);
    }
}
