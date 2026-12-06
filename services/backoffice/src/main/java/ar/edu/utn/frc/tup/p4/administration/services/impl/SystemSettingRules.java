package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Rules of the system settings SYS-01..09 (HU19 CA2), one per key. Each rule
 * checks the value as it arrives on the wire and answers the text stored in
 * {@code system_setting.value}.
 */
final class SystemSettingRules {

    /** Default language of the platform. */
    static final String LANGUAGE = "SYS-01";

    /** Official time zone. */
    static final String TIME_ZONE = "SYS-02";

    /** Date and time display pattern. */
    static final String DATE_TIME_FORMAT = "SYS-03";

    /** Locale used to format numbers. */
    static final String NUMBER_LOCALE = "SYS-04";

    /** Day limits of the report periods. */
    static final String REPORT_LIMITS = "SYS-05";

    /** Institutional email domain for self-registration. */
    static final String INSTITUTIONAL_DOMAIN = "SYS-06";

    /** Organization logo shown in the shell of the front; null if none. */
    static final String ORGANIZATION_LOGO = "SYS-07";

    /** Organization favicon shown in the browser tab; null if none. */
    static final String ORGANIZATION_FAVICON = "SYS-08";

    /** Default chart type for accessible charts across the platform. */
    static final String DEFAULT_CHART_TYPE = "SYS-09";

    /** Largest organization logo accepted, in decoded bytes (512 KiB). */
    static final int MAX_LOGO_BYTES = 512 * 1024;

    /** Message of a missing value, as the request validation answered. */
    static final String VALUE_MANDATORY = "Value is mandatory";

    /** Wire name of the shortest report period. */
    static final String MIN_DAYS = "min_days";

    /** Wire name of the report period used when none is chosen. */
    static final String DEFAULT_DAYS = "default_days";

    /** Wire name of the longest report period. */
    static final String MAX_DAYS = "max_days";

    /** Longest report period accepted, one leap year. */
    static final int MAX_PERIOD_DAYS = 366;

    /** Common prefix of the error messages. */
    private static final String VALUE_FOR = "Value for ";

    /** Languages the front ships dictionaries for. */
    private static final Set<String> LANGUAGES = Set.of("es", "en", "pt");

    /** Chart visualization types accepted by the accessible chart component. */
    private static final Set<String> CHART_TYPES = Set.of("donut", "bar", "bar-horizontal", "table");

    /** Longest date and time pattern accepted. */
    private static final int MAX_PATTERN_LENGTH = 40;

    /**
     * Date and time pattern: day, month and year letters, optional hour,
     * minute, second and am/pm letters, and plain separators. It rejects
     * quoted text and any letter Angular and Java read differently.
     */
    private static final Pattern DATE_TIME_PATTERN =
            Pattern.compile("^(?=.*d)(?=.*M)(?=.*y)[dMyHhmsa /.:,-]+$");

    /** Language and region tag, e.g. es-AR. */
    private static final Pattern LOCALE_TAG = Pattern.compile("^[a-z]{2}-[A-Z]{2}$");

    /** Locales the JVM can format numbers for. */
    private static final Set<Locale> NUMBER_LOCALES = Set.copyOf(Arrays.asList(NumberFormat.getAvailableLocales()));

    /**
     * Domain pattern: lowercase labels of letters, digits and inner hyphens,
     * separated by dots, with at least one dot (e.g. institucion.edu).
     */
    private static final Pattern DOMAIN_PATTERN = Pattern.compile(
            "^(?=.{1,253}$)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$");

    /**
     * Organization logo: a base64 data URL of an SVG, PNG or WebP image. The
     * base64 alphabet carries nothing JSON has to escape.
     */
    private static final Pattern LOGO_DATA_URL =
            Pattern.compile("^data:image/(svg\\+xml|png|webp);base64,([A-Za-z0-9+/]+={0,2})$");

    /**
     * Organization favicon: a base64 data URL of an SVG, PNG, ICO or WebP image.
     */
    private static final Pattern FAVICON_DATA_URL =
            Pattern.compile("^data:image/(svg\\+xml|png|webp|x-icon|vnd\\.microsoft\\.icon);base64,([A-Za-z0-9+/]+={0,2})$");

    /** Longest logo data URL worth decoding: the largest logo plus prefix. */
    private static final int MAX_LOGO_DATA_URL_LENGTH = 4 * ((MAX_LOGO_BYTES + 2) / 3) + 64;

    /** First bytes of every PNG file. */
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /** First bytes of every ICO file. */
    private static final byte[] ICO_SIGNATURE = {0x00, 0x00, 0x01, 0x00};

    /** First bytes of a WebP file: the RIFF container. */
    private static final byte[] RIFF_TAG = "RIFF".getBytes(StandardCharsets.US_ASCII);

    /** WebP tag of the RIFF container, after four bytes of size. */
    private static final byte[] WEBP_TAG = "WEBP".getBytes(StandardCharsets.US_ASCII);

    /** Offset of the WEBP tag inside the RIFF header. */
    private static final int WEBP_TAG_OFFSET = 8;

    /** Root element an SVG logo must have. */
    private static final Pattern SVG_ROOT = Pattern.compile("<svg[\\s/>]", Pattern.CASE_INSENSITIVE);

    /**
     * Active content an SVG logo must not carry: scripts, event handlers,
     * javascript: URLs and embedded HTML. The front draws it in an img, where
     * none of it runs, but the value is shared and another consumer might not.
     */
    private static final Pattern SVG_ACTIVE_CONTENT = Pattern.compile(
            "<script|\\son[a-z]+\\s*=|javascript:|<foreignObject", Pattern.CASE_INSENSITIVE);

    /** Stored value of a setting without value: JSON null, so it travels back as null. */
    private static final String JSON_NULL = "null";

    /** Keys whose value may be null; every other key needs one. */
    private static final Set<String> NULLABLE_KEYS = Set.of(ORGANIZATION_LOGO, ORGANIZATION_FAVICON);

    /** The rule of each key. */
    private static final Map<String, BiFunction<String, Object, String>> RULES = Map.of(
            LANGUAGE, SystemSettingRules::checkLanguage,
            TIME_ZONE, SystemSettingRules::checkTimeZone,
            DATE_TIME_FORMAT, SystemSettingRules::checkDateTimeFormat,
            NUMBER_LOCALE, SystemSettingRules::checkNumberLocale,
            REPORT_LIMITS, SystemSettingRules::checkReportLimits,
            INSTITUTIONAL_DOMAIN, SystemSettingRules::checkInstitutionalDomain,
            ORGANIZATION_LOGO, SystemSettingRules::checkOrganizationLogo,
            ORGANIZATION_FAVICON, SystemSettingRules::checkOrganizationFavicon,
            DEFAULT_CHART_TYPE, SystemSettingRules::checkDefaultChartType);

    /** Constants and static rules only: it must not be instantiated. */
    private SystemSettingRules() {
    }

    /**
     * Whether the key is one of the system settings.
     *
     * @param key setting key
     * @return true for SYS-01..09
     */
    static boolean isKnown(String key) {
        return RULES.containsKey(key);
    }

    /**
     * Checks a new value against the rule of its key; an unknown key or a
     * broken rule throws InvalidParameterValueException.
     *
     * @param key setting key, e.g. SYS-03
     * @param value new value as it arrived on the wire
     * @return the text to store
     */
    static String toStoredValue(String key, Object value) {
        BiFunction<String, Object, String> rule = RULES.get(key);
        if (rule == null) {
            throw new InvalidParameterValueException("Unknown system setting " + key);
        }
        if (value == null && !NULLABLE_KEYS.contains(key)) {
            throw new InvalidParameterValueException(VALUE_MANDATORY);
        }
        return rule.apply(key, value);
    }

    /**
     * SYS-07: null, or an SVG, PNG or WebP data URL of 1 B to 512 KiB.
     *
     * @param key setting key, SYS-07
     * @param value null, or the logo data URL as it arrived on the wire
     * @return JSON null, or the data URL as a JSON string
     */
    private static String checkOrganizationLogo(String key, Object value) {
        // Stored as JSON, so a removed logo travels back as null.
        if (value == null) {
            return JSON_NULL;
        }
        if (!(value instanceof String text) || text.length() > MAX_LOGO_DATA_URL_LENGTH) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be null or a base64 data URL of an SVG, PNG or WebP image up to 512 KB");
        }
        Matcher matcher = LOGO_DATA_URL.matcher(text);
        if (!matcher.matches()) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be a base64 data URL of an SVG, PNG or WebP image, e.g. data:image/png;base64,...");
        }
        byte[] image = decodeBase64(key, matcher.group(2));
        if (image.length == 0 || image.length > MAX_LOGO_BYTES) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be an image of 1 to " + MAX_LOGO_BYTES + " bytes");
        }
        if (!hasDeclaredContent(matcher.group(1), image)) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must hold a safe image of the type its data URL declares");
        }
        return "\"" + text + "\"";
    }

    /**
     * Checks an organization favicon value: null, or a base64 data URL of an SVG, PNG,
     * ICO or WebP image up to 512 KiB.
     *
     * @param key "SYS-08"
     * @param value null, or the favicon data URL as it arrived on the wire
     * @return JSON null, or the data URL as a JSON string
     */
    private static String checkOrganizationFavicon(String key, Object value) {
        if (value == null) {
            return JSON_NULL;
        }
        if (!(value instanceof String text) || text.length() > MAX_LOGO_DATA_URL_LENGTH) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be null or a base64 data URL of an SVG, PNG, ICO or WebP image up to 512 KB");
        }
        Matcher matcher = FAVICON_DATA_URL.matcher(text);
        if (!matcher.matches()) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be a base64 data URL of an SVG, PNG, ICO or WebP image, e.g. data:image/png;base64,...");
        }
        byte[] image = decodeBase64(key, matcher.group(2));
        if (image.length == 0 || image.length > MAX_LOGO_BYTES) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be an image of 1 to " + MAX_LOGO_BYTES + " bytes");
        }
        if (!hasDeclaredContent(matcher.group(1), image)) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must hold a safe image of the type its data URL declares");
        }
        return "\"" + text + "\"";
    }

    private static byte[] decodeBase64(String key, String base64) {
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException ex) {
            throw new InvalidParameterValueException(VALUE_FOR + key + " must be valid base64", ex);
        }
    }

    private static boolean hasDeclaredContent(String subtype, byte[] image) {
        return switch (subtype) {
            case "png" -> startsWith(image, PNG_SIGNATURE, 0);
            case "webp" -> startsWith(image, RIFF_TAG, 0) && startsWith(image, WEBP_TAG, WEBP_TAG_OFFSET);
            case "x-icon", "vnd.microsoft.icon" -> startsWith(image, ICO_SIGNATURE, 0);
            default -> isSafeSvg(new String(image, StandardCharsets.UTF_8));
        };
    }

    private static boolean isSafeSvg(String svg) {
        return SVG_ROOT.matcher(svg).find() && !SVG_ACTIVE_CONTENT.matcher(svg).find();
    }

    private static boolean startsWith(byte[] image, byte[] prefix, int offset) {
        if (image.length < offset + prefix.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (image[offset + index] != prefix[index]) {
                return false;
            }
        }
        return true;
    }

    private static String checkLanguage(String key, Object value) {
        String text = requireText(key, value);
        if (!LANGUAGES.contains(text)) {
            throw new InvalidParameterValueException(VALUE_FOR + key + " must be es, en or pt");
        }
        return text;
    }

    private static String checkDefaultChartType(String key, Object value) {
        String text = requireText(key, value);
        if (!CHART_TYPES.contains(text)) {
            throw new InvalidParameterValueException(
                    VALUE_FOR + key + " must be donut, bar, bar-horizontal or table");
        }
        return text;
    }

    private static String checkTimeZone(String key, Object value) {
        String text = requireText(key, value);
        if (!ZoneId.getAvailableZoneIds().contains(text)) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be an IANA time zone, e.g. America/Argentina/Cordoba");
        }
        return text;
    }

    private static String checkDateTimeFormat(String key, Object value) {
        String text = requireText(key, value);
        if (text.length() > MAX_PATTERN_LENGTH
                || !DATE_TIME_PATTERN.matcher(text).matches()
                || !isFormatterPattern(text)) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be a date pattern with day, month and year, e.g. dd/MM/yyyy HH:mm");
        }
        return text;
    }

    private static boolean isFormatterPattern(String text) {
        try {
            DateTimeFormatter.ofPattern(text);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String checkNumberLocale(String key, Object value) {
        String text = requireText(key, value);
        if (!LOCALE_TAG.matcher(text).matches() || !NUMBER_LOCALES.contains(Locale.forLanguageTag(text))) {
            throw new InvalidParameterValueException(VALUE_FOR + key + " must be a supported locale, e.g. es-AR");
        }
        return text;
    }

    private static String checkReportLimits(String key, Object value) {
        if (!(value instanceof Map<?, ?> limits)) {
            throw new InvalidParameterValueException(VALUE_FOR + key
                    + " must be an object with " + MIN_DAYS + ", " + DEFAULT_DAYS + " and " + MAX_DAYS);
        }
        long minDays = requireDays(key, limits, MIN_DAYS);
        long defaultDays = requireDays(key, limits, DEFAULT_DAYS);
        long maxDays = requireDays(key, limits, MAX_DAYS);
        if (minDays > defaultDays || defaultDays > maxDays) {
            throw new InvalidParameterValueException(VALUE_FOR + key + " must keep "
                    + MIN_DAYS + " <= " + DEFAULT_DAYS + " <= " + MAX_DAYS);
        }
        return "{\"%s\": %d, \"%s\": %d, \"%s\": %d}"
                .formatted(MIN_DAYS, minDays, DEFAULT_DAYS, defaultDays, MAX_DAYS, maxDays);
    }

    private static String checkInstitutionalDomain(String key, Object value) {
        List<String> rawDomains = extractDomainStrings(key, value);
        if (rawDomains.isEmpty()) {
            return "[]";
        }
        List<String> normalizedDomains = new ArrayList<>();
        for (String raw : rawDomains) {
            if (raw == null || raw.isBlank()) {
                throw new InvalidParameterValueException(VALUE_FOR + key
                        + " must not contain blank domain names");
            }
            String domain = raw.trim().toLowerCase(Locale.ROOT);
            if (!DOMAIN_PATTERN.matcher(domain).matches()) {
                throw new InvalidParameterValueException(VALUE_FOR + key
                        + " contains an invalid domain: " + raw
                        + ". Each entry must be a valid lowercase domain name with at least one dot, e.g. institucion.edu");
            }
            if (!normalizedDomains.contains(domain)) {
                normalizedDomains.add(domain);
            }
        }
        return normalizedDomains.stream()
                .map(d -> "\"" + d + "\"")
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private static List<String> extractDomainStrings(String key, Object value) {
        if (value instanceof Collection<?> collection) {
            return domainsOfCollection(key, collection);
        }
        if (value instanceof String text) {
            return domainsOfText(key, text);
        }
        throw new InvalidParameterValueException(VALUE_FOR + key
                + " must be a domain name or a list of domain names");
    }

    private static List<String> domainsOfCollection(String key, Collection<?> collection) {
        List<String> list = new ArrayList<>();
        for (Object item : collection) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new InvalidParameterValueException(VALUE_FOR + key
                        + " must be a list of non-blank domain names");
            }
            list.add(text);
        }
        return list;
    }

    private static List<String> domainsOfText(String key, String text) {
        if (text.isBlank()) {
            throw new InvalidParameterValueException(VALUE_FOR + key + " must not be blank");
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            String inner = trimmed.substring(1, trimmed.length() - 1).trim();
            if (inner.isEmpty()) {
                return List.of();
            }
            return Arrays.stream(inner.split(","))
                    .map(s -> s.trim().replaceAll("^\"|\"$", ""))
                    .toList();
        }
        return Arrays.stream(trimmed.split(","))
                .map(String::trim)
                .toList();
    }

    private static String requireText(String key, Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw new InvalidParameterValueException(VALUE_FOR + key + " must be a non-empty text");
        }
        return text;
    }

    private static long requireDays(String key, Map<?, ?> limits, String field) {
        Object raw = limits.get(field);
        if (!(raw instanceof Number number) || !isWhole(number)) {
            throw new InvalidParameterValueException(
                    VALUE_FOR + key + " needs " + field + " as a whole number of days");
        }
        long days = number.longValue();
        if (days < 1 || days > MAX_PERIOD_DAYS) {
            throw new InvalidParameterValueException(
                    VALUE_FOR + key + ": " + field + " must be between 1 and " + MAX_PERIOD_DAYS);
        }
        return days;
    }

    private static boolean isWhole(Number number) {
        if (number instanceof Integer || number instanceof Long || number instanceof Short) {
            return true;
        }
        try {
            // Exact or not at all: 1.0 is a whole day, 7.5 or a value beyond a long is not.
            return new BigDecimal(number.toString()).longValueExact() == number.longValue();
        } catch (ArithmeticException | NumberFormatException ex) {
            return false;
        }
    }
}
