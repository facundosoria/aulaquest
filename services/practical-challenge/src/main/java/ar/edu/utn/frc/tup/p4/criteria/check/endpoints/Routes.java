package ar.edu.utn.frc.tup.p4.criteria.check.endpoints;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The HTTP routes a backend declares and the format in which a rubric asks for them. A route is compared by method
 * and normalized path: {@code {id}}, {@code {studentId}}, {@code {id:int}} and {@code :id} are the same variable.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.LiteralsFirstInComparisons"})
public final class Routes {

    /** Any method: a route declared without a concrete method. */
    public static final String ANY = "*";

    /** Methods a rubric may ask for. */
    public static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");

    /** A rubric entry: method, a space and a path starting with a slash. */
    private static final Pattern SPEC = Pattern.compile("^(\\w+)\\s+(/\\S*)$");

    private Routes() {
    }

    /**
     * A route declared in the submission code.
     *
     * @param method HTTP method, or {@link #ANY} when the declaration does not restrict it
     * @param path full path, as declared (with the class or group prefix)
     * @param file file where it is declared
     * @param line declaration line
     */
    public record Route(String method, String path, String file, int line) {

        /**
         * Whether this route covers a requested endpoint.
         * @param wanted what the rubric asks for
         * @return true when the method matches (or the route accepts any) and the normalized path too
         */
        public boolean covers(Endpoint wanted) {
            return (method.equals(ANY) || method.equals(wanted.method())) && normalize(path).equals(wanted.path());
        }

        /**
         * The route as a person would read it.
         * @return method and path
         */
        public String describe() {
            return (method.equals(ANY) ? "ANY" : method) + " " + (path.isEmpty() ? "/" : path);
        }
    }

    /**
     * An endpoint the rubric asks for.
     *
     * @param method HTTP method in uppercase
     * @param path already normalized path
     * @param text original rubric entry, for display
     */
    public record Endpoint(String method, String path, String text) {
    }

    /**
     * What was found in the submission code.
     *
     * @param routes the routes that could be read
     * @param unresolved how many declarations had a path that could not be resolved (variables, expressions)
     */
    public record Scan(List<Route> routes, int unresolved) {
    }

    /**
     * Reads a rubric entry.
     * @param text for example {@code DELETE /students/{id}}
     * @return the endpoint, or empty when the format is not valid
     */
    public static Optional<Endpoint> parse(String text) {
        Matcher matcher = SPEC.matcher(text == null ? "" : text.strip());
        if (!matcher.matches() || !METHODS.contains(matcher.group(1).toUpperCase(Locale.ROOT))) {
            return Optional.empty();
        }
        return Optional.of(new Endpoint(matcher.group(1).toUpperCase(Locale.ROOT), normalize(matcher.group(2)),
                text.strip()));
    }

    /**
     * Normalizes a path so it can be compared: without query, repeated or trailing slashes, in lowercase and with
     * each variable reduced to {@code {}}.
     * @param path the declared path
     * @return the normalized path
     */
    public static String normalize(String path) {
        String clean = path == null ? "" : path.strip();
        int query = clean.indexOf('?');
        if (query >= 0) {
            clean = clean.substring(0, query);
        }
        List<String> segments = new ArrayList<>();
        for (String segment : clean.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            boolean variable = segment.startsWith(":") || segment.startsWith("{") && segment.endsWith("}")
                    || segment.startsWith("[") && segment.endsWith("]");
            segments.add(variable ? "{}" : segment.toLowerCase(Locale.ROOT));
        }
        return "/" + String.join("/", segments);
    }

    /**
     * Joins a prefix and a path with a single slash between them.
     * @param prefix the prefix (of the class or group), may be empty
     * @param path the route path, may be empty
     * @return the full path
     */
    public static String join(String prefix, String path) {
        String left = prefix == null ? "" : prefix;
        String right = path == null ? "" : path;
        if (left.isEmpty()) {
            return right;
        }
        if (right.isEmpty()) {
            return left;
        }
        return (left.endsWith("/") ? left.substring(0, left.length() - 1) : left)
                + (right.startsWith("/") ? right : "/" + right);
    }
}
