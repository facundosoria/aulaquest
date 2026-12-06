package ar.edu.utn.frc.tup.p4.administration.services.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Builds readable resource keys, never bare UUIDs interpreted as users. */
public final class AuditKeys {

    /** Maximum length of {@code administration.audit_entry.entity_key}. */
    static final int MAX_LENGTH = 100;

    /** Number of hexadecimal characters in a shortened identifier. */
    private static final int SHORT_ID_LENGTH = 8;

    /** Separator before the collision-resistant suffix when bounding keys. */
    private static final String HASH_SEPARATOR = "~";

    /** Prefix for automatically evaluated alerts: ALERT-{first8}. */
    private static final String ALERT_PREFIX = "ALERT-";

    /** Prefix for manual alerts: MANUAL-{first8}. */
    private static final String MANUAL_PREFIX = "MANUAL-";

    /** Fallback prefix when credential display metadata is unavailable. */
    private static final String CREDENTIAL_PREFIX = "credential/";

    /** Stable resource key for the organization's Git integration. */
    private static final String GIT_KEY = "github";

    /** Prevents instantiation of the shared key builders. */
    private AuditKeys() {
    }

    /** Shortens a UUID to eight uppercase hexadecimal characters.
     * @param id required resource identifier
     * @return first eight hexadecimal characters, including leading zeroes
     */
    public static String first8(UUID id) {
        return Objects.requireNonNull(id, "The audit resource ID must not be null")
                .toString().substring(0, SHORT_ID_LENGTH).toUpperCase(Locale.ROOT);
    }

    /** Uses INDICATOR or INDICATOR@courseId, not a threshold's UUID.
     * @param indicator required indicator name
     * @param courseId optional raw course identifier
     * @return readable threshold key with optional course scope
     */
    public static String threshold(String indicator, String courseId) {
        String key = requireText(indicator);
        return boundLength(readable(courseId == null || courseId.isBlank() ? key : key + "@" + courseId));
    }

    /** Uses the ALERT- prefix for an automatically evaluated alert.
     * @param id required alert identifier
     * @return ALERT-{first8}
     */
    public static String alert(UUID id) {
        return ALERT_PREFIX + first8(id);
    }

    /** Uses the MANUAL- prefix for a manually created alert.
     * @param id required manual alert identifier
     * @return MANUAL-{first8}
     */
    public static String manualAlert(UUID id) {
        return MANUAL_PREFIX + first8(id);
    }

    /** Uses credential/ when remote display metadata is unavailable.
     * @param id required credential identifier
     * @return credential/{first8}
     */
    public static String credential(UUID id) {
        return CREDENTIAL_PREFIX + first8(id);
    }

    /** Uses provider_key/display_name when credential metadata is available.
     * @param providerKey required provider key
     * @param displayName required credential display name
     * @return readable credential key
     */
    public static String credential(String providerKey, String displayName) {
        return boundLength(requireText(providerKey) + "/" + requireText(displayName));
    }

    /** Uses provider/model_name@model_version for evaluator models.
     * @param provider required provider name
     * @param modelName required model name
     * @param modelVersion required model version
     * @return readable model key
     */
    public static String model(String provider, String modelName, String modelVersion) {
        return boundLength(requireText(provider) + "/" + requireText(modelName) + "@" + requireText(modelVersion));
    }

    /** Uses the fixed github key, never an installation identifier.
     * @return Git integration key
     */
    public static String gitIntegration() {
        return GIT_KEY;
    }

    /** Uses the export_type name, never an export job's UUID.
     * @param exportType required export type name
     * @return readable export key
     */
    public static String reportExport(String exportType) {
        return boundLength(readable(requireText(exportType)));
    }

    /** Rejects missing key components instead of printing null.
     * @param value required textual component
     * @return original nonblank component
     */
    private static String requireText(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("The audit key component must not be blank");
        }
        return value;
    }

    /** Enforces the non-UUID invariant on formats without fixed prefixes.
     * @param key assembled key
     * @return key when not UUID-shaped
     */
    private static String readable(String key) {
        if (AuditCourseIds.parseOrNull(key) != null) {
            throw new IllegalArgumentException("The audit entity key must not be a UUID");
        }
        return key;
    }

    /** Caps keys to the column width using a deterministic short suffix.
     * @param key assembled readable key
     * @return key within {@link #MAX_LENGTH}
     */
    private static String boundLength(String key) {
        if (key.length() <= MAX_LENGTH) {
            return key;
        }
        String digest = shortHash(key);
        int prefixLength = MAX_LENGTH - SHORT_ID_LENGTH - HASH_SEPARATOR.length();
        return key.substring(0, prefixLength) + HASH_SEPARATOR + digest;
    }

    /** Computes eight lowercase SHA-256 hex chars for oversized key uniqueness.
     * @param value oversized key
     * @return eight hex chars
     */
    private static String shortHash(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, SHORT_ID_LENGTH);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
