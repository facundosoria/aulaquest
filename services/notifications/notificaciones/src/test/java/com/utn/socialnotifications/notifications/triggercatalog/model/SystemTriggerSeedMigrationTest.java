package com.utn.socialnotifications.notifications.triggercatalog.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * The catalog seed marks the runtime event types as mandatory system triggers, each backed by
 * an approved template for the same event type.
 */
class SystemTriggerSeedMigrationTest {

    private static final String TRIGGERS = "db/migration/V12__seed_system_triggers.sql";
    private static final String TEMPLATES = "db/migration/V13__seed_system_templates.sql";
    private static final String PHASE1_CLEANUP = "db/migration/V15__phase1_notification_template_cleanup.sql";

    /** Captures trigger_id and template_id from a V12 row. */
    private static final Pattern TRIGGER_ROW =
            Pattern.compile("'[0-9a-f-]{36}', '([A-Z_]+)', '[^']*',\\s*'(TPL_[A-Z_]+)'");

    /** Captures template_id and event_type from a V13 row. */
    private static final Pattern TEMPLATE_ROW = Pattern.compile("\\('(TPL_[A-Z_]+)', 1, '([A-Z_]+)'");

    private static String read(final String migration) {
        try {
            return new ClassPathResource(migration).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + migration, exception);
        }
    }

    private static Map<String, String> pairs(final Pattern row, final String sql) {
        Map<String, String> pairs = new LinkedHashMap<>();
        Matcher matcher = row.matcher(sql);
        while (matcher.find()) {
            pairs.put(matcher.group(1), matcher.group(2));
        }
        return pairs;
    }

    @Test
    void seedsMandatoryTriggersForConsumedEventTypes() {
        String sql = read(TRIGGERS);
        assertTrue(sql.contains("system_required"));
        assertTrue(sql.contains("TRUE"));
        assertTrue(sql.contains("CHALLENGE_PUBLISHED"));
        assertTrue(sql.contains("CHALLENGE_COMPLETED"));
        assertTrue(sql.contains("ACADEMIC_DATA_EXPIRING"));
        assertTrue(sql.contains("STUDENT_AT_HIGH_RISK"));
        assertTrue(sql.contains("EXPORT_READY"));
        assertTrue(sql.contains("COURSE_CREATED"));
        assertTrue(sql.contains("COURSE_ARCHIVED"));
        assertTrue(sql.contains("PASSWORD_CHANGED"));
        assertTrue(sql.contains("AI_GOVERNANCE_ALERT"));
        assertTrue(sql.contains("RANKING_PERCENTILE_REACHED"));
        assertTrue(sql.contains("DATA_RETENTION_EXPIRING"));
    }

    @Test
    void everySeededTriggerReferencesAnApprovedTemplateForItsEventType() {
        Map<String, String> templateByTrigger = pairs(TRIGGER_ROW, read(TRIGGERS));
        String templatesSql = read(TEMPLATES);
        Map<String, String> eventTypeByTemplate = pairs(TEMPLATE_ROW, templatesSql);

        assertEquals(11, templateByTrigger.size());
        assertFalse(templatesSql.contains("BORRADOR"));
        assertFalse(templatesSql.contains("DEPRECADA"));
        templateByTrigger.forEach((triggerId, templateId) ->
                assertEquals(triggerId, eventTypeByTemplate.get(templateId),
                        templateId + " must be seeded as the approved template of " + triggerId));
    }

    @Test
    void phaseOneCleanupAddsOnlyImplementedMvpNotifications() {
        String sql = read(PHASE1_CLEANUP);

        assertTrue(sql.contains("PENDING_TOUR"));
        assertTrue(sql.contains("INCOMPLETE_PROFILE"));
        assertTrue(sql.contains("DRAFT_COURSE_CALIBRATION_MISSING"));
        assertTrue(sql.contains("EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE"));
        assertTrue(sql.contains("{{date}}"));
        assertTrue(sql.contains("{{time}}"));
        assertFalse(sql.contains("CHAT_MESSAGE_SENT"));
        assertFalse(sql.contains("MESSAGE_UNBLOCKED"));
        assertFalse(sql.contains("EXCHANGE"));
    }
}
