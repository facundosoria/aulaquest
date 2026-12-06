package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import java.text.MessageFormat;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * The texts around the table of an exported report (title, description,
 * labels, brand word, page footer, note) in the language of the request.
 * The texts live in {@code reports/export_texts*.properties}; Spanish is the
 * root bundle and the language of a request that names none, or one that is
 * not supported.
 */
public final class ReportTexts {

    /** Language of a request that names none. */
    public static final String DEFAULT_LANGUAGE = "es";

    /** Languages of the exports, as the front names them. */
    public static final List<String> SUPPORTED = List.of("es", "en", "pt");

    /** Base name of the bundles, on the classpath. */
    private static final String BUNDLE = "reports/export_texts";

    /** Texts of one language. */
    private final ResourceBundle bundle;

    private ReportTexts(final ResourceBundle texts) {
        this.bundle = texts;
    }

    /**
     * The texts of a language.
     *
     * @param language "es", "en" or "pt"; anything else gives Spanish
     * @return the texts
     */
    public static ReportTexts of(final String language) {
        final String normalized = normalize(language);
        return new ReportTexts(ResourceBundle.getBundle(BUNDLE,
                Locale.forLanguageTag(normalized),
                ResourceBundle.Control.getNoFallbackControl(
                        ResourceBundle.Control.FORMAT_PROPERTIES)));
    }

    /**
     * The language an export is written in.
     *
     * A region is ignored: en-US and pt_BR are English and Portuguese.
     *
     * @param language what the request asked for, or null
     * @return a supported language, in lower case; Spanish if there is none
     */
    public static String normalize(final String language) {
        if (language == null) {
            return DEFAULT_LANGUAGE;
        }
        final String lower = language.trim().toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
        return SUPPORTED.contains(lower) ? lower : DEFAULT_LANGUAGE;
    }

    /**
     * A text.
     *
     * @param key key of the text in the bundle
     * @return the text in the language of these texts
     */
    public String get(final String key) {
        return bundle.getString(key);
    }

    /**
     * Tells whether there is a text for a key, so a caller can fall back to
     * its own wording for a value no bundle names yet.
     *
     * @param key key of the text in the bundle
     * @return true when the bundle, or the Spanish root, has the key
     */
    public boolean has(final String key) {
        return key != null && bundle.containsKey(key);
    }

    /**
     * A text with its {@code {0}}-style placeholders filled.
     *
     * @param key key of the text in the bundle
     * @param arguments values of the placeholders, in order
     * @return the text in the language of these texts
     */
    public String format(final String key, final Object... arguments) {
        return new MessageFormat(bundle.getString(key), Locale.ROOT).format(arguments);
    }

    /**
     * A text that depends on the type of report.
     *
     * @param prefix kind of text: title, description or sheet
     * @param type name of the export type
     * @return the text
     */
    public String get(final String prefix, final String type) {
        return bundle.getString(prefix + "." + type);
    }

    /**
     * Language-aware full date formatter ({@code MM/dd/yyyy} in English,
     * {@code dd/MM/yyyy} otherwise).
     *
     * @return date formatter for this language
     */
    public DateTimeFormatter dateFormatter() {
        return DateTimeFormatter.ofPattern(get("format.date"));
    }

    /**
     * Language-aware compact day/month formatter ({@code MM/dd} in English,
     * {@code dd/MM} otherwise).
     *
     * @return short date formatter for this language
     */
    public DateTimeFormatter shortDateFormatter() {
        return DateTimeFormatter.ofPattern(get("format.date_short"));
    }

    /**
     * Language-aware timestamp formatter ({@code MM/dd/yyyy HH:mm} in English,
     * {@code dd/MM/yyyy HH:mm} otherwise).
     *
     * @return date-time formatter for this language
     */
    public DateTimeFormatter dateTimeFormatter() {
        return DateTimeFormatter.ofPattern(get("format.date_time"));
    }
}
