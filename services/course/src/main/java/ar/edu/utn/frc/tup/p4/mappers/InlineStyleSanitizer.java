package ar.edu.utn.frc.tup.p4.mappers;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Sanitizes inline CSS style declarations against an approved whitelist.
 */
public final class InlineStyleSanitizer {

    /**
     * Exact CSS property names approved for inline styling.
     */
    private static final Set<String> EXACT_ALLOWED_PROPERTIES = Set.of(
            "color",
            "background-color",
            "font-size",
            "font-weight",
            "font-style",
            "font-family",
            "text-align",
            "text-decoration",
            "line-height",
            "letter-spacing",
            "width",
            "max-width"
    );

    /**
     * Value tokens that immediately invalidate a style declaration.
     */
    private static final List<String> FORBIDDEN_VALUE_TOKENS = List.of(
            "url(",
            "expression(",
            "@import",
            "javascript:",
            "behavior",
            "-moz-binding",
            "image-set(",
            "image(",
            "src(",
            "cross-fade(",
            "element(",
            "paint(",
            "attr("
    );

    private InlineStyleSanitizer() {
        // Utility class with static helpers only.
    }

    /**
     * Parses an HTML fragment and strips non-whitelisted or unsafe styles.
     * Elements with empty style attributes have the attribute removed.
     *
     * @param html HTML markup to sanitize
     * @return sanitized HTML markup
     */
    public static String sanitize(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        Document doc = Jsoup.parseBodyFragment(html);
        doc.outputSettings().prettyPrint(false);
        List<Element> elementsWithStyle = doc.body().select("[style]");
        for (Element element : elementsWithStyle) {
            String rawStyle = element.attr("style");
            String cleanedStyle = sanitizeStyle(rawStyle);
            if (cleanedStyle.isEmpty()) {
                element.removeAttr("style");
            } else {
                element.attr("style", cleanedStyle);
            }
        }
        return doc.body().html();
    }

    /**
     * Sanitizes an inline style attribute, retaining whitelisted items.
     *
     * @param style raw inline style attribute value
     * @return filtered style declarations separated by semicolons
     */
    public static String sanitizeStyle(String style) {
        if (style == null || style.isBlank()) {
            return "";
        }
        String[] declarations = style.split(";");
        List<String> safeDeclarations = new ArrayList<>();
        for (String decl : declarations) {
            String trimmed = decl.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int colonIndex = trimmed.indexOf(':');
            if (colonIndex <= 0) {
                continue;
            }
            String prop = trimmed.substring(0, colonIndex).trim().toLowerCase(Locale.ROOT);
            String rawVal = trimmed.substring(colonIndex + 1);
            String val = rawVal.trim();
            if (isPropertyAllowed(prop) && isValueAllowed(val)) {
                boolean hasSpace = rawVal.startsWith(" ");
                safeDeclarations.add(prop + (hasSpace ? ": " : ":") + val);
            }
        }
        if (safeDeclarations.isEmpty()) {
            return "";
        }
        return String.join(";", safeDeclarations);
    }

    /**
     * Checks whether a CSS property name is whitelisted.
     *
     * @param property property name
     * @return true if allowed, false otherwise
     */
    public static boolean isPropertyAllowed(String property) {
        if (property == null || property.isEmpty()) {
            return false;
        }
        String lower = property.toLowerCase(Locale.ROOT);
        if (lower.startsWith("border-image")) {
            return false;
        }
        if (EXACT_ALLOWED_PROPERTIES.contains(lower)) {
            return true;
        }
        if ("margin".equals(lower) || lower.startsWith("margin-")) {
            return true;
        }
        if ("padding".equals(lower) || lower.startsWith("padding-")) {
            return true;
        }
        return "border".equals(lower) || lower.startsWith("border-");
    }

    /**
     * Checks whether a declaration value contains disallowed expressions.
     *
     * @param value declaration value
     * @return true if safe, false if forbidden
     */
    public static boolean isValueAllowed(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        if (value.indexOf('\\') >= 0) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        String stripped = lower.replaceAll("\\s+", "");
        for (String token : FORBIDDEN_VALUE_TOKENS) {
            if (lower.contains(token) || stripped.contains(token)) {
                return false;
            }
        }
        return true;
    }
}
