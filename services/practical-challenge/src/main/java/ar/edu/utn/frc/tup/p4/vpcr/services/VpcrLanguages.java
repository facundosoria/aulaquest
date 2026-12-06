package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Accepted VPCR languages and their file extensions. */
final class VpcrLanguages {
    /** Accepted languages in the order used by validation messages. */
    private static final List<ProgrammingLanguage> ACCEPTED = List.of(
            ProgrammingLanguage.JAVA,
            ProgrammingLanguage.JAVASCRIPT,
            ProgrammingLanguage.TYPESCRIPT,
            ProgrammingLanguage.CSHARP,
            ProgrammingLanguage.SQL);
    /** Accepted languages as a set for membership checks. */
    private static final Set<ProgrammingLanguage> ACCEPTED_SET = Set.copyOf(ACCEPTED);
    /** Dotted file extensions of each accepted language. */
    private static final Map<ProgrammingLanguage, Set<String>> EXTENSIONS = Map.of(
            ProgrammingLanguage.JAVA, Set.of(".java"),
            ProgrammingLanguage.JAVASCRIPT, Set.of(".js", ".mjs", ".cjs", ".jsx"),
            ProgrammingLanguage.TYPESCRIPT, Set.of(".ts", ".mts", ".cts", ".tsx"),
            ProgrammingLanguage.CSHARP, Set.of(".cs", ".csx"),
            ProgrammingLanguage.SQL, Set.of(".sql"));
    /** Stable comma-separated list used by the validation message. */
    private static final String ACCEPTED_DESCRIPTION = String.join(", ",
            ACCEPTED.stream().map(ProgrammingLanguage::name).toList());

    private VpcrLanguages() {
    }

    /** Parses an accepted language, ignoring case and surrounding blanks.
     * @param value raw language value
     * @return the accepted language, empty for null, blank or unsupported values
     */
    static Optional<ProgrammingLanguage> parse(String value) {
        return ProgrammingLanguage.fromStoredName(value).filter(ACCEPTED_SET::contains);
    }

    /** Normalizes a raw value to the canonical uppercase name.
     * @param value raw language value
     * @return canonical name, uppercase unsupported value, or null
     */
    static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return trimmed;
        }
        return parse(trimmed).map(ProgrammingLanguage::name)
                .orElseGet(() -> trimmed.toUpperCase(Locale.ROOT));
    }

    /** Tells whether a raw value names an accepted language.
     * @param value raw language value
     * @return true when the value is accepted
     */
    static boolean accepts(String value) {
        return parse(value).isPresent();
    }

    /** The accepted languages, comma separated, in a stable order.
     * @return the validation message fragment
     */
    static String acceptedDescription() {
        return ACCEPTED_DESCRIPTION;
    }

    /** Tells whether a path carries an extension of a language.
     * @param language accepted language, may be null
     * @param path repository-relative path, may be null
     * @return true when the path ends with one of the language extensions
     */
    static boolean hasSupportedExtension(ProgrammingLanguage language, String path) {
        if (language == null || path == null) {
            return false;
        }
        Set<String> extensions = EXTENSIONS.getOrDefault(language, Set.of());
        String normalized = path.toLowerCase(Locale.ROOT);
        return extensions.stream().anyMatch(normalized::endsWith);
    }
}
