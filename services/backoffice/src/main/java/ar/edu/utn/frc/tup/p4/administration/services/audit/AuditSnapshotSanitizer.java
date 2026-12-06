package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Shared snapshot policy for the local audit trail and Kafka publisher. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor") // stateless: the default constructor is enough
public class AuditSnapshotSanitizer {

    /** Written instead of the value of a sensitive key. */
    public static final String MASK = "****";

    /** Key fragments whose values must not reach either audit destination. */
    private static final List<String> SENSITIVE_KEY_FRAGMENTS =
            List.of("apikey", "token", "password", "secret", "authorization", "privatekey");

    /** Normalized model-limit keys that describe configuration, not secrets. */
    private static final Set<String> ALLOWED_KEYS = Set.of("maxtokens");

    /** Logs key names only, never snapshot values. */
    private static final Logger LOG = LoggerFactory.getLogger(AuditSnapshotSanitizer.class);

    /** Copies a snapshot, masking sensitive keys at any depth.
     * @param snapshot map received from the caller, never modified
     * @param path location of the map, used in messages
     * @return the masked copy
     */
    public Map<String, Object> sanitizeMap(Map<?, ?> snapshot, String path) {
        return sanitizeMap(snapshot, path, null);
    }

    /** Copies a snapshot, masking sensitive keys and matching carriers.
     * @param snapshot map received from the caller, never modified
     * @param path location of the map, used in messages
     * @param keyHint optional enclosing parameter/entity key for carriers
     * @return the masked copy
     */
    public Map<String, Object> sanitizeMap(Map<?, ?> snapshot, String path, String keyHint) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : snapshot.entrySet()) {
            String key = stripNul(String.valueOf(entry.getKey()));
            String keyPath = path + "." + key;
            if (isSensitive(key)) {
                LOG.warn("Masked the sensitive key {} of an audit event", keyPath);
                copy.put(key, MASK);
            } else {
                String nestedHint = isCarrierKey(key) ? keyHint : null;
                copy.put(key, sanitize(entry.getValue(), keyPath, nestedHint));
            }
        }
        return copy;
    }

    /** Accepts plain values, maps and collections; rejects anything else.
     * @param value value of a snapshot entry
     * @param path location of the value, used in messages
     * @return the value, or a masked copy of a nested map or collection
     */
    public Object sanitize(Object value, String path) {
        return sanitize(value, path, null);
    }

    /** Accepts plain values, maps and lists; masks sensitive key hints.
     * @param value value of a snapshot entry
     * @param path location of the value, used in messages
     * @param keyHint optional enclosing entity or parameter key
     * @return plain value, MASK for secrets, or masked nested copy
     */
    public Object sanitize(Object value, String path, String keyHint) {
        if (value == null) {
            return null;
        }
        if (isPlainValue(value)) {
            return sanitizePlainValue(value, path, keyHint);
        }
        if (value instanceof Map<?, ?> nested) {
            return sanitizeMap(nested, path, keyHint);
        }
        if (value instanceof Collection<?> items) {
            return sanitizeCollection(items, path, keyHint);
        }
        // An entity or a DTO may carry secrets or lazy proxies that break the
        // JSON serialization, and with it the caller's whole transaction.
        throw new IllegalArgumentException(
                "The audit event " + path + " must hold plain values, maps or lists");
    }

    /** Sanitizes scalar values and masks scalars owned by a sensitive key hint.
     * @param value plain scalar value
     * @param path location of the value, used in messages
     * @param keyHint optional enclosing entity or parameter key
     * @return cleaned scalar or MASK
     */
    private Object sanitizePlainValue(Object value, String path, String keyHint) {
        if (value instanceof CharSequence && StringUtils.hasText(keyHint) && isSensitive(keyHint)) {
            LOG.warn("Masked the sensitive key {} ({}) of an audit event", path, keyHint);
            return MASK;
        }
        if (value instanceof String text) {
            return stripNul(text);
        }
        if (value instanceof CharSequence text) {
            String content = text.toString();
            return content.indexOf('\u0000') < 0 ? value : content.replace("\u0000", "");
        }
        return value;
    }

    /** Sanitizes every element of a nested collection.
     * @param items collection items
     * @param path location of the collection, used in messages
     * @param keyHint optional enclosing entity or parameter key
     * @return sanitized copy list
     */
    private List<Object> sanitizeCollection(Collection<?> items, String path, String keyHint) {
        List<Object> copy = new ArrayList<>();
        for (Object item : items) {
            copy.add(sanitize(item, path, keyHint));
        }
        return copy;
    }

    /** Tells whether an entry name carries the raw value of the enclosing parameter.
     * @param key entry key inside a snapshot map
     * @return true for scalar value carriers
     */
    private boolean isCarrierKey(String key) {
        return "value".equals(key) || "default_value".equals(key);
    }

    /** Removes PostgreSQL NUL chars, keeping clean strings by identity.
     * @param text input string
     * @return clean string without NUL characters
     */
    private String stripNul(String text) {
        return text == null || text.indexOf('\u0000') < 0 ? text : text.replace("\u0000", "");
    }

    /** Tells whether a value serializes as a plain JSON scalar.
     * @param value non-null value of a snapshot entry
     * @return true for text, numbers, booleans, enums, UUIDs and dates
     */
    private boolean isPlainValue(Object value) {
        return value instanceof CharSequence || value instanceof Number || value instanceof Boolean
                || value instanceof Enum<?> || value instanceof UUID || value instanceof TemporalAccessor;
    }

    /** Tells whether a key names a secret, ignoring case and separators.
     * @param key key of a snapshot entry
     * @return true when its value must be masked
     */
    private boolean isSensitive(String key) {
        String normalized = key.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
        return !ALLOWED_KEYS.contains(normalized)
                && SENSITIVE_KEY_FRAGMENTS.stream().anyMatch(normalized::contains);
    }
}
