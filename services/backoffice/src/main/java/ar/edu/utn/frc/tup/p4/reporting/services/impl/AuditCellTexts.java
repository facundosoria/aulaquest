package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Words audit cells as the audit screen does: events and types by name,
 * values as "Field: value" pairs instead of their JSON. Fields that hold
 * identifiers are left out and any UUID left is redacted. The printed
 * parameters catalog words its values with it too.
 */
public final class AuditCellTexts {

    /** A lower-case letter or digit followed by a capital, as in courseName. */
    private static final Pattern CAMEL_HUMP =
            Pattern.compile("([a-z0-9])([A-Z])");

    /** Field that names the professor of an assignment. */
    static final String PROFESSOR_NAME = "professor_name";

    /** Field that identifies the professor of an assignment. */
    static final String PROFESSOR_ID = "professor_id";

    /** Fields whose value is a code of one group only. */
    private static final Map<String, String> FIELD_GROUPS = Map.of(
            "status", "audit.status.",
            "role", "audit.role.",
            "indicator", "audit.indicator.",
            "export_type", "audit.export_type.",
            "format", "audit.format.",
            "language", "audit.language.");

    /** Separator of the items of a list, and of the fields of a nested map. */
    private static final String LIST_SEPARATOR = ", ";

    /** Texts of the language of the report. */
    private final ReportTexts texts;

    /** Words of the plain values. */
    private final AuditScalarTexts scalars;

    /** Names of the professors whose snapshot has none, by identifier. */
    private final Map<String, String> professorNames;

    /**
     * Words the cells of one export.
     * @param reportTexts texts of the language of the report
     * @param reportZone zone of the report engine
     * @param names directory names of the professors snapshots do not name
     */
    public AuditCellTexts(final ReportTexts reportTexts,
                          final ZoneId reportZone,
                          final Map<String, String> names) {
        this.texts = reportTexts;
        this.scalars = new AuditScalarTexts(reportTexts, reportZone);
        this.professorNames = Objects.requireNonNullElse(names, Map.of());
    }

    /**
     * The name of an event.
     * @param eventType stored code, e.g. PROFESSOR_ASSIGNED
     * @return the words of the screen, or the code made readable
     */
    String event(final String eventType) {
        return labelOrReadable("audit.event.", eventType);
    }

    /**
     * The name of a type of resource.
     * @param entityType stored code, e.g. COURSE_COHORT
     * @return the words of the screen, or the code made readable
     */
    String entityType(final String entityType) {
        return labelOrReadable("audit.entity.", entityType);
    }

    /**
     * A stored value in words.
     * @param value JSON snapshot: a map, a list or a plain value, or null
     * @return the value as text; empty when there is none
     */
    public String value(final Object value) {
        return ExportCells.redactIdentifiers(words(null, value));
    }

    /**
     * The professors some snapshots mention without a name.
     * @param snapshots stored values of the entries
     * @return their identifiers, to look up in one call
     */
    static List<String> unnamedProfessors(final Collection<Object> snapshots) {
        final List<String> ids = new ArrayList<>();
        for (Object snapshot : snapshots) {
            if (snapshot instanceof Map<?, ?> fields
                    && fields.get(PROFESSOR_ID) instanceof String id
                    && !ExportCells.isUsableName(textOf(fields.get(PROFESSOR_NAME)))
                    && ExportCells.isIdentifier(id)) {
                ids.add(id);
            }
        }
        return ids;
    }

    private String words(final String group, final Object value) {
        if (value instanceof Map<?, ?> map) {
            return fields(map, texts.get("audit.value.separator"));
        }
        if (value instanceof Collection<?> items) {
            final List<String> parts = new ArrayList<>();
            for (Object item : items) {
                addIfPresent(parts, words(group, item));
            }
            return String.join(LIST_SEPARATOR, parts);
        }
        return scalars.scalar(group, value);
    }

    private String fields(final Map<?, ?> fields, final String separator) {
        final List<String> parts = new ArrayList<>();
        for (Map.Entry<?, ?> field : fields.entrySet()) {
            final String key = snakeCase(String.valueOf(field.getKey()));
            if (isIdentifierField(key)) {
                continue;
            }
            final String text = PROFESSOR_NAME.equals(key)
                    ? professorName(fields) : fieldValue(key, field.getValue());
            if (!text.isBlank()) {
                parts.add(fieldLabel(key) + ": " + text);
            }
        }
        return String.join(separator, parts);
    }

    private String fieldValue(final String key, final Object value) {
        if (value instanceof Map<?, ?> nested) {
            return fields(nested, LIST_SEPARATOR);
        }
        if ("ai_enabled".equals(key) && value instanceof Boolean enabled) {
            return texts.get(enabled ? "audit.ai.enabled" : "audit.ai.disabled");
        }
        return words(FIELD_GROUPS.get(key), value);
    }

    // The stored name, the directory name, or words that say it is missing;
    // never the identifier.
    private String professorName(final Map<?, ?> fields) {
        final String stored = textOf(fields.get(PROFESSOR_NAME));
        if (ExportCells.isUsableName(stored)) {
            return stored;
        }
        final String looked = fields.get(PROFESSOR_ID) instanceof String id
                ? professorNames.get(id) : null;
        return ExportCells.isUsableName(looked)
                ? looked : texts.get("audit.professor_unnamed");
    }

    private String fieldLabel(final String key) {
        return texts.has("audit.field." + key) ? texts.get("audit.field." + key)
                : AuditScalarTexts.readable(key);
    }

    private String labelOrReadable(final String prefix, final String code) {
        if (code == null || code.isBlank()) {
            return "";
        }
        final String trimmed = code.trim();
        return texts.has(prefix + trimmed) ? texts.get(prefix + trimmed)
                : ExportCells.redactIdentifiers(AuditScalarTexts.readable(trimmed));
    }

    private static void addIfPresent(final List<String> parts, final String text) {
        if (!text.isBlank()) {
            parts.add(text);
        }
    }

    // Identifiers say nothing to a reader and must never reach a cell.
    private static boolean isIdentifierField(final String key) {
        return "id".equals(key) || key.endsWith("_id");
    }

    // "courseName" as "course_name", so both spellings find the same label.
    private static String snakeCase(final String key) {
        return CAMEL_HUMP.matcher(key).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
    }

    private static String textOf(final Object value) {
        return value instanceof String text ? text : null;
    }
}
