package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.field;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.requireObject;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.text;
import static ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditJson.uuid;

/** Builds safe before/after snapshots for T07 credential audit events. */
final class LlmCredentialAuditSnapshots {

    /** Payload field naming the credential identifier. */
    private static final String CREDENTIAL_ID = "credential_id";
    /** Entity field naming the provider protocol key. */
    private static final String PROVIDER_KEY = "provider_key";
    /** Entity and diff field naming the human display name. */
    private static final String DISPLAY_NAME = "display_name";
    /** Entity field naming the credential visibility scope. */
    private static final String SCOPE = "scope";
    /** Entity field naming the owning course cohort. */
    private static final String COURSE_COHORT_ID = "course_cohort_id";
    /** Snapshot field naming the credential lifecycle status. */
    private static final String STATUS = "status";

    private LlmCredentialAuditSnapshots() {
    }

    // Populates before/after maps and returns the optional funds reason.
    static String populate(String type, JsonNode payload, UUID credentialId,
                           Map<String, Object> metadata, Map<String, Object> oldValue,
                           Map<String, Object> newValue) {
        return switch (type) {
            case AuditActions.PROVIDER_CREDENTIAL_CREATED -> {
                newValue.putAll(metadata);
                newValue.put(STATUS, "ACTIVE");
                yield null;
            }
            case AuditActions.PROVIDER_CREDENTIAL_UPDATED -> {
                populateUpdateChanges(payload, oldValue, newValue);
                yield null;
            }
            case AuditActions.PROVIDER_CREDENTIAL_SECRET_ROTATED -> {
                newValue.put(CREDENTIAL_ID, credentialId.toString());
                newValue.put("rotated", Boolean.TRUE);
                yield null;
            }
            case AuditActions.PROVIDER_CREDENTIAL_DISABLED -> {
                oldValue.putAll(metadata);
                oldValue.put(STATUS, "ACTIVE");
                newValue.put(STATUS, "DISABLED");
                yield null;
            }
            case AuditActions.PROVIDER_CREDENTIAL_FUNDS_TOPPED_UP,
                    AuditActions.PROVIDER_CREDENTIAL_FUNDS_SET -> {
                populateFundsSnapshot(payload, newValue);
                yield stripNul(text(payload, "reason", false));
            }
            default -> throw new IllegalArgumentException("Unsupported credential event type: " + type);
        };
    }

    // Builds allowlisted credential metadata without secrets or config values.
    static Map<String, Object> metadata(UUID credentialId, String providerKey, String displayName,
                                        String scope, UUID courseCohortId) {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put(CREDENTIAL_ID, credentialId.toString());
        if (StringUtils.hasText(providerKey)) {
            target.put(PROVIDER_KEY, providerKey);
        }
        if (StringUtils.hasText(displayName)) {
            target.put(DISPLAY_NAME, displayName);
        }
        if (StringUtils.hasText(scope)) {
            target.put(SCOPE, scope);
        }
        if (courseCohortId != null) {
            target.put(COURSE_COHORT_ID, courseCohortId.toString());
        }
        return target;
    }

    private static void populateUpdateChanges(JsonNode payload, Map<String, Object> oldValue,
                                              Map<String, Object> newValue) {
        JsonNode changes = field(payload, "changes");
        requireObject(changes, "changes");
        populateDisplayNameChange(changes, oldValue, newValue);
        List<String> keys = readConfigurationKeys(changes);
        if (!keys.isEmpty()) {
            newValue.put("configuration_keys_changed", keys);
        }
    }

    private static void populateDisplayNameChange(JsonNode changes, Map<String, Object> oldValue,
                                                  Map<String, Object> newValue) {
        JsonNode nameChange = field(changes, DISPLAY_NAME);
        if (nameChange == null || nameChange.isNull()) {
            return;
        }
        requireObject(nameChange, "changes.display_name");
        String before = text(nameChange, "before", false);
        String after = text(nameChange, "after", false);
        if (StringUtils.hasText(before)) {
            oldValue.put(DISPLAY_NAME, before);
        }
        if (StringUtils.hasText(after)) {
            newValue.put(DISPLAY_NAME, after);
        }
    }

    private static List<String> readConfigurationKeys(JsonNode changes) {
        JsonNode configKeys = field(changes, "configuration_keys");
        if (configKeys == null || configKeys.isNull()) {
            return List.of();
        }
        if (!configKeys.isArray()) {
            throw new IllegalArgumentException("changes.configuration_keys must be an array");
        }
        List<String> keys = new ArrayList<>();
        for (JsonNode item : configKeys) {
            if (!item.isTextual() || item.textValue().isBlank()) {
                throw new IllegalArgumentException("changes.configuration_keys items must be nonblank text");
            }
            keys.add(item.textValue());
        }
        return List.copyOf(keys);
    }

    private static void populateFundsSnapshot(JsonNode payload, Map<String, Object> newValue) {
        JsonNode funds = field(payload, "funds");
        requireObject(funds, "funds");
        UUID movementId = uuid(funds, "movement_id", true);
        String movement = text(funds, "movement", true);
        String amountUsd = text(funds, "amount_usd", true);
        String fundedUsdAfter = text(funds, "funded_usd_after", false);
        newValue.put("movement_id", movementId.toString());
        newValue.put("movement", movement);
        newValue.put("amount_usd", amountUsd);
        if (StringUtils.hasText(fundedUsdAfter)) {
            newValue.put("funded_usd_after", fundedUsdAfter);
        }
    }

    private static String stripNul(String value) {
        return value == null ? null : value.replace("\u0000", "");
    }
}
