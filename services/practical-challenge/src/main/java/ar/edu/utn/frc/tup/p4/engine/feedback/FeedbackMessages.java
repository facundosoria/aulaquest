package ar.edu.utn.frc.tup.p4.engine.feedback;

import java.util.Locale;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves the texts of the student's feedback from a resource bundle.
 * Keys are in English and values in the student's language (Spanish today).
 * Placeholders {@code {0}}, {@code {1}} are replaced in a single pass, so
 * braces inside a value (a literal of the student's code) stay as they are.
 * Unlike MessageFormat, quotes need no escaping.
 */
public final class FeedbackMessages {

    /**
     * Base name of the bundle, under {@code src/main/resources}.
     */
    private static final String BUNDLE_BASE_NAME = "feedback-messages";

    /**
     * Language the student reads the feedback in.
     */
    private static final Locale STUDENT_LOCALE = Locale.forLanguageTag("es");

    /**
     * A placeholder such as {@code {0}}.
     */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)}");

    /**
     * Suffix of the variant of a text read when its count is one.
     */
    private static final String SINGULAR_SUFFIX = ".one";

    /**
     * Messages in the language of the student, shared because the bundle
     * is immutable.
     */
    private static final FeedbackMessages STUDENT = new FeedbackMessages(STUDENT_LOCALE);

    /**
     * The bundle the texts come from.
     */
    private final ResourceBundle bundle;

    /**
     * Creates the resolver for a language.
     * @param locale the language of the texts (no fallback to the JVM locale)
     * @throws java.util.MissingResourceException if there is no bundle for it
     */
    public FeedbackMessages(Locale locale) {
        this.bundle = ResourceBundle.getBundle(BUNDLE_BASE_NAME, locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    /**
     * Gets the messages in the language of the student.
     * @return the shared resolver
     */
    public static FeedbackMessages forStudent() {
        return STUDENT;
    }

    /**
     * Resolves a stored message only when all template arguments are available.
     * Literal placeholders inside argument values are never inspected.
     * @param key the stable translation key
     * @param arguments the untranslated arguments
     * @return the localized text, or empty when the template arity does not match
     */
    public Optional<String> getIfComplete(String key, Object... arguments) {
        Matcher matcher = PLACEHOLDER.matcher(bundle.getString(key));
        while (matcher.find()) {
            if (Integer.parseInt(matcher.group(1)) >= arguments.length) {
                return Optional.empty();
            }
        }
        return Optional.of(get(key, arguments));
    }

    /**
     * Looks up a text that may not exist, such as the optional explanation of a rule.
     * @param key the key of the text
     * @param arguments the values of the placeholders
     * @return the text, or empty if the bundle has no such key
     */
    public Optional<String> find(String key, Object... arguments) {
        return bundle.containsKey(key) ? Optional.of(get(key, arguments)) : Optional.empty();
    }

    /**
     * Resolves a text and fills its placeholders. A count of one (the first
     * argument) reads the variant {@code key.one} when the bundle has it.
     * @param key the key of the text in the bundle
     * @param arguments the values of {@code {0}}, {@code {1}}...
     * @return the text, with the placeholders replaced
     * @throws java.util.MissingResourceException if the key is not in the bundle
     */
    public String get(String key, Object... arguments) {
        Object[] resolvedArguments = arguments.clone();
        if (("compile.cannotFindSymbol.named".equals(key) || "compile.nonStaticReference".equals(key))
                && arguments.length > 0 && java.util.Set.of("variable", "method", "class").contains(arguments[0])) {
            resolvedArguments[0] = get("compile.kind." + arguments[0]);
        }
        String template = bundle.getString(singularOf(key, arguments));
        if (arguments.length == 0) {
            return template;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder text = new StringBuilder();
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1));
            String value = index < resolvedArguments.length ? String.valueOf(resolvedArguments[index]) : matcher.group();
            matcher.appendReplacement(text, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(text);
        return text.toString();
    }

    /**
     * The key to read: its singular variant when the count (the first
     * argument) is one and the bundle has it, the key itself otherwise.
     * @param key the key of the text
     * @param arguments the values of the placeholders
     * @return the key whose template is read
     */
    private String singularOf(String key, Object... arguments) {
        String singular = key + SINGULAR_SUFFIX;
        return arguments.length > 0 && isOne(arguments[0]) && bundle.containsKey(singular) ? singular : key;
    }

    private static boolean isOne(Object count) {
        if (count instanceof Number number) {
            return number.doubleValue() == 1;
        }
        return count != null && "1".equals(count.toString().trim());
    }
}
