package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a C# test source says about the cases a runner will report for it. A .NET runner names a case by the
 * fully qualified class ({@code Exercise.Hidden.AdditionTests}), and the namespace cannot be derived from the path, so
 * it is read from the source. Only the declarations this reader understands are supported: block and file-scoped
 * namespaces, and {@code class}, {@code record} and {@code struct} types. Anything else is read as not declared,
 * never guessed.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CSharpSourceTypes {

    /** Comments of a C# source, so a commented declaration does not count. */
    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);

    /** A block or file-scoped C# namespace. */
    private static final Pattern NAMESPACE = Pattern.compile("\\bnamespace\\s+([A-Za-z_][\\w.]*)\\s*[;{]");

    /** A C# type that can hold test methods. */
    private static final Pattern TYPE = Pattern.compile("\\b(?:class|record|struct)\\s+([A-Za-z_]\\w*)");

    /** Short names of the MSTest attributes that make one method report several cases under the same identifier. */
    private static final String PARAMETERIZED_NAMES = "(?:DataRow|DataTestMethod|DynamicData|DataSource)";

    /**
     * One of those attributes applied by its short name. An attribute follows the opening bracket, a comma of the
     * same list or the colon of a target ({@code [method: DataRow(1)]}) or of an alias ({@code global::}), and its
     * name may be qualified by a namespace; it ends at its arguments, at the next attribute or at the bracket.
     */
    private static final Pattern PARAMETERIZED_USE = Pattern.compile(
            "[\\[,:]\\s*(?:@?[A-Za-z_]\\w*\\s*\\.\\s*)*@?" + PARAMETERIZED_NAMES + "\\s*(?=[(\\],<])");

    /**
     * The full type name of one of those attributes, or the interface of a custom data source, anywhere in the
     * source: applied in full ({@code [DataRowAttribute(1)]}), behind a {@code using} alias, or as the base of an
     * attribute of the author. Each of them is a way to give one method several cases.
     */
    private static final Pattern PARAMETERIZED_TYPE = Pattern.compile(
            "\\b" + PARAMETERIZED_NAMES + "Attribute\\b|\\bITestDataSource\\b");

    private CSharpSourceTypes() {
    }

    /**
     * The qualified names a source declares.
     * @param source the C# source, may be null
     * @return the qualified type names; several namespaces in one file give every combination, since a false
     *         candidate only matters if a runner reports that exact name
     */
    public static Set<String> declaredTypes(String source) {
        String code = withoutComments(source);
        List<String> namespaces = allGroups(NAMESPACE.matcher(code));
        Set<String> qualifiers = new LinkedHashSet<>(namespaces);
        qualifiers.add(String.join(".", namespaces));
        Set<String> types = new LinkedHashSet<>();
        for (String type : allGroups(TYPE.matcher(code))) {
            qualifiers.forEach(qualifier -> types.add(qualifier.isEmpty() ? type : qualifier + "." + type));
        }
        return types;
    }

    /**
     * Whether a source declares a method that reports several cases under one identifier (a data row, dynamic data
     * or a data source). The verdict identifies a case by class and method, so a failing row would be hidden by a
     * passing one. The attribute is recognized by its short or full name, alone or in a list, with a target or a
     * namespace, behind an alias or as the base of a custom attribute. When in doubt it answers true: refusing a
     * source that is fine costs a rewrite, accepting one that is not hides a failing case.
     * @param source the C# source, may be null
     * @return true when the source uses a parameterized MSTest attribute outside a comment
     */
    public static boolean hasParameterizedCases(String source) {
        String code = withoutComments(source);
        return PARAMETERIZED_USE.matcher(code).find() || PARAMETERIZED_TYPE.matcher(code).find();
    }

    private static String withoutComments(String source) {
        return source == null ? "" : COMMENT.matcher(source).replaceAll(" ");
    }

    private static List<String> allGroups(Matcher matcher) {
        List<String> groups = new ArrayList<>();
        while (matcher.find()) {
            groups.add(matcher.group(1));
        }
        return groups;
    }
}
