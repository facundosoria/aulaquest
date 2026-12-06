package com.utn.socialnotifications.chat.retention.policy;

import com.utn.socialnotifications.chat.retention.client.GlobalParameterClient;
import com.utn.socialnotifications.chat.retention.client.GlobalParameterResponse;
import java.time.Period;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link RetentionPolicyProvider} reading the effective parameters of an
 * organization from Backoffice (HU 5/2 - T02, RF-CHT-08).
 *
 * <p>Validates that the parameter unit is explicitly years or days (BR-03). The cache is keyed by
 * {@code (organization, parameter key)}; only successful, valid reads are cached. When Backoffice does
 * not answer, has no value, or the value is malformed, the read fails with
 * {@link RetentionPolicyUnavailableException}: retention drives deletion, so no fixed period is
 * assumed.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class RetentionPolicyProviderImpl implements RetentionPolicyProvider {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RetentionPolicyProviderImpl.class);

    /** Regex for explicit ISO-8601 year expression (e.g. P5Y). */
    private static final Pattern ISO_YEARS = Pattern.compile("^P(\\d+)Y$", Pattern.CASE_INSENSITIVE);

    /** Regex for explicit ISO-8601 day expression (e.g. P90D). */
    private static final Pattern ISO_DAYS = Pattern.compile("^P(\\d+)D$", Pattern.CASE_INSENSITIVE);

    /** Regex for textual year expression (e.g. 5 YEARS, 5 AÑOS, 5 Y). */
    private static final Pattern TEXT_YEARS = Pattern.compile(
            "^(\\d+)\\s*(?:YEARS?|AÑOS?|ANOS?|Y)$", Pattern.CASE_INSENSITIVE);

    /** Regex for textual day expression (e.g. 90 DAYS, 90 DIAS, 90 D). */
    private static final Pattern TEXT_DAYS = Pattern.compile(
            "^(\\d+)\\s*(?:DAYS?|DIAS?|DIA?|D)$", Pattern.CASE_INSENSITIVE);

    /** Error message prefix when a period amount is not positive. */
    private static final String ERR_PERIOD_GREATER_THAN_ZERO = "Period amount must be greater than zero: ";

    /** Client to fetch the effective parameters. */
    private final GlobalParameterClient parameterClient;

    /** Cached periods by organization and parameter key. */
    private final Map<CacheKey, Period> cache = new ConcurrentHashMap<>();

    /**
     * Creates the provider.
     *
     * @param client effective parameters client.
     */
    @Autowired
    public RetentionPolicyProviderImpl(final GlobalParameterClient client) {
        this.parameterClient = Objects.requireNonNull(client, "parameterClient must not be null");
    }

    @Override
    public Period retentionPeriod(final UUID organizationId) {
        return resolve(organizationId, PARAM_RETENTION_PERIOD);
    }

    @Override
    public Period warningWindow(final UUID organizationId) {
        return resolve(organizationId, PARAM_WARNING_WINDOW);
    }

    @Override
    public void invalidate(final UUID organizationId, final String parameterKey) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(parameterKey, "parameterKey must not be null");
        cache.remove(new CacheKey(organizationId, normalize(parameterKey)));
        LOGGER.info("Retention policy cache invalidated for organization {} and parameter {}",
                organizationId, parameterKey);
    }

    @Override
    public void invalidateForAllOrganizations(final String parameterKey) {
        Objects.requireNonNull(parameterKey, "parameterKey must not be null");
        final String key = normalize(parameterKey);
        cache.keySet().removeIf(cacheKey -> cacheKey.parameterKey().equals(key));
        LOGGER.info("Retention policy cache invalidated for every organization and parameter {}", parameterKey);
    }

    private Period resolve(final UUID organizationId, final String parameterKey) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final CacheKey cacheKey = new CacheKey(organizationId, parameterKey);
        final Period cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        final Optional<GlobalParameterResponse> response = parameterClient.getParameter(parameterKey, organizationId);
        if (response.isEmpty()) {
            throw new RetentionPolicyUnavailableException(organizationId, parameterKey,
                    "Backoffice did not return a value");
        }
        final GlobalParameterResponse param = response.get();
        try {
            final Period parsed = parseExplicitPeriod(param.value(), param.unit());
            cache.put(cacheKey, parsed);
            return parsed;
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Parameter {} of organization {} has invalid value '{}' or unit '{}': {}",
                    parameterKey, organizationId, param.value(), param.unit(), ex.getMessage());
            throw new RetentionPolicyUnavailableException(organizationId, parameterKey, ex.getMessage());
        }
    }

    private static String normalize(final String parameterKey) {
        return parameterKey.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Identity of one cached value.
     *
     * @param organizationId organization that owns the value.
     * @param parameterKey parameter key.
     */
    private record CacheKey(UUID organizationId, String parameterKey) {
    }

    /**
     * Parses and validates a period value and its unit (BR-03).
     *
     * <p>Requires that the unit is explicitly defined as years or days, either in the unit parameter
     * or within the value string itself. Plain numeric values without a unit are rejected.</p>
     *
     * @param rawValue parameter value string.
     * @param rawUnit parameter unit string, may be null.
     * @return parsed {@link Period}.
     * @throws IllegalArgumentException if the expression is missing, invalid or lacks an explicit unit.
     */
    public static Period parseExplicitPeriod(final String rawValue, final String rawUnit) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalArgumentException("Period value must not be blank");
        }
        final String trimmedValue = rawValue.trim();

        if (rawUnit != null && !rawUnit.isBlank()) {
            return parseWithExplicitUnit(trimmedValue, rawUnit);
        }

        return parseFromInlineExpression(trimmedValue, rawValue);
    }

    private static Period parseWithExplicitUnit(final String trimmedValue, final String rawUnit) {
        final String normalizedUnit = rawUnit.trim().toUpperCase(Locale.ROOT);
        final int amount = parsePositiveInteger(trimmedValue);
        if (isYearUnit(normalizedUnit)) {
            return Period.ofYears(amount);
        }
        if (isDayUnit(normalizedUnit)) {
            return Period.ofDays(amount);
        }
        throw new IllegalArgumentException("Unsupported unit '" + rawUnit
                + "'. Unit must be explicitly YEARS or DAYS.");
    }

    private static Period parseFromInlineExpression(final String trimmedValue, final String rawValue) {
        final Matcher isoYearsMatcher = ISO_YEARS.matcher(trimmedValue);
        if (isoYearsMatcher.matches()) {
            return Period.ofYears(parsePositiveAmount(rawValue, isoYearsMatcher.group(1)));
        }

        final Matcher isoDaysMatcher = ISO_DAYS.matcher(trimmedValue);
        if (isoDaysMatcher.matches()) {
            return Period.ofDays(parsePositiveAmount(rawValue, isoDaysMatcher.group(1)));
        }

        final Matcher textYearsMatcher = TEXT_YEARS.matcher(trimmedValue);
        if (textYearsMatcher.matches()) {
            return Period.ofYears(parsePositiveAmount(rawValue, textYearsMatcher.group(1)));
        }

        final Matcher textDaysMatcher = TEXT_DAYS.matcher(trimmedValue);
        if (textDaysMatcher.matches()) {
            return Period.ofDays(parsePositiveAmount(rawValue, textDaysMatcher.group(1)));
        }

        if (trimmedValue.matches("^\\d+$")) {
            throw new IllegalArgumentException("Period unit is missing or not explicit: '" + rawValue
                    + "'. Unit must be explicitly YEARS or DAYS.");
        }

        throw new IllegalArgumentException("Invalid period expression: '" + rawValue
                + "'. Unit must be explicitly YEARS or DAYS.");
    }

    private static int parsePositiveAmount(final String rawValue, final String amountStr) {
        final int amount = Integer.parseInt(amountStr);
        if (amount <= 0) {
            throw new IllegalArgumentException(ERR_PERIOD_GREATER_THAN_ZERO + rawValue);
        }
        return amount;
    }

    private static int parsePositiveInteger(final String value) {
        try {
            final int parsed = Integer.parseInt(value);
            if (parsed <= 0) {
                throw new IllegalArgumentException(ERR_PERIOD_GREATER_THAN_ZERO + value);
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid integer amount: " + value, ex);
        }
    }

    private static boolean isYearUnit(final String unit) {
        return "YEARS".equals(unit) || "YEAR".equals(unit)
                || "AÑOS".equals(unit) || "AÑO".equals(unit)
                || "ANOS".equals(unit) || "ANO".equals(unit)
                || "Y".equals(unit);
    }

    private static boolean isDayUnit(final String unit) {
        return "DAYS".equals(unit) || "DAY".equals(unit)
                || "DIAS".equals(unit) || "DIA".equals(unit)
                || "D".equals(unit);
    }
}
