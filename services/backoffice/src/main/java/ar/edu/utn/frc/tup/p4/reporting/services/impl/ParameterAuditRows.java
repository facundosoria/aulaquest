package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.services.AuditExportReadService;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Builds the rows of the administrative audit export in the endpoint's
 * database order, worded as the audit screen words them: the event and the
 * type by their names, the resource by its name and key, the values as
 * "Field: value" pairs and the person responsible by name. The exports of
 * reports are activity of reading, not changes: they are left out unless
 * the filter asks for them.
 */
@Component
@RequiredArgsConstructor
public class ParameterAuditRows {

    /** Column of the event; it also tells how many identical rows were joined. */
    static final int EVENT_COLUMN = 1;

    /** Keys of the column headers, in column order. */
    private static final List<String> HEADER_KEYS = List.of("occurred_at", "event", "entity_type", "resource",
            "before", "after", "reason", "actor");

    /** Readable columns of the export, in Spanish. */
    static final List<String> HEADERS = headersIn(ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE));

    /** Event of a report export: reading activity, left out by default. */
    static final String REPORT_EXPORTED = "REPORT_EXPORTED";

    /** Type of the resource of a course cohort. */
    private static final String COURSE_COHORT = "COURSE_COHORT";

    /** Type of the resource of a report export, whose key is the report type. */
    private static final String REPORT_EXPORT = "REPORT_EXPORT";

    /** Markers the platform writes as author of its own changes, e.g. SYSTEM_ALIGN. */
    private static final Pattern SYSTEM_MARKER = Pattern.compile("SYSTEM(_[A-Z0-9_]+)?");

    /** Kind of a change made by another service of the platform. */
    private static final String SERVICE_KIND = "SERVICE";

    /** Maximum number of audit entries accepted by one export. */
    static final int MAX_AUDIT_ROWS = 20_000;

    /** Administration-owned read port using the endpoint specification. */
    private final AuditExportReadService auditReadService;

    /** Tells how the users and the courses of the entries are called. */
    private final ExportNameResolver nameResolver;

    /** Time zone of the report engine. */
    private final ReportEngineProperties engineProperties;

    /**
     * The column headers of the export.
     * @param texts texts of the language of the report
     * @return the headers, in column order
     */
    static List<String> headersIn(final ReportTexts texts) {
        return HEADER_KEYS.stream().map(key -> texts.get("audit.header." + key)).toList();
    }

    /** Builds rows using the default endpoint order, in Spanish.
     * @param filter optional normalized filters
     * @param organizationId owning organization
     * @return matching rows
     */
    public List<List<String>> build(final AuditHistoryFilter filter, final UUID organizationId) {
        return build(filter, null, organizationId);
    }

    /** Builds rows in the same order as GET /audit, in Spanish.
     * @param filter optional normalized filters
     * @param sort public sort expression
     * @param organizationId owning organization
     * @return matching rows without identifier leakage
     */
    public List<List<String>> build(final AuditHistoryFilter filter, final String sort, final UUID organizationId) {
        return build(filter, sort, organizationId, ReportTexts.DEFAULT_LANGUAGE);
    }

    /** Builds rows in the same order as GET /audit, in the language of the report.
     * @param filter optional normalized filters
     * @param sort public sort expression
     * @param organizationId owning organization
     * @param language es, en or pt; anything else gives Spanish
     * @return matching rows without identifier leakage
     */
    public List<List<String>> build(final AuditHistoryFilter filter, final String sort, final UUID organizationId,
                                    final String language) {
        Objects.requireNonNull(organizationId, "An audit export needs the organization of the job");
        final List<AuditEntry> entries =
                auditReadService.findEntries(exportable(filter), sort, organizationId, MAX_AUDIT_ROWS);
        final Map<String, String> people = lookUpPeople(entries, organizationId);
        final Map<String, String> courses = lookUpCourses(entries);
        final ReportTexts texts = ReportTexts.of(language);
        final AuditCellTexts cells = new AuditCellTexts(texts, engineProperties.getZoneId(), people);
        return entries.stream().map(entry -> buildRow(entry, people, courses, cells, texts)).toList();
    }

    /** Checks existence with the same predicates, without loading rows.
     * @param filter optional normalized filters
     * @param organizationId owning organization
     * @return whether any audit entry matches
     */
    public boolean hasRows(final AuditHistoryFilter filter, final UUID organizationId) {
        Objects.requireNonNull(organizationId, "An audit export needs the organization of the job");
        return auditReadService.hasEntries(exportable(filter), organizationId);
    }

    /** Checks whether matching rows exceed the export cap without loading entries.
     * @param filter optional normalized filters
     * @param organizationId owning organization
     * @return true when matching entries exceed {@link #MAX_AUDIT_ROWS}
     */
    public boolean exceedsLimit(final AuditHistoryFilter filter, final UUID organizationId) {
        Objects.requireNonNull(organizationId, "An audit export needs the organization of the job");
        return auditReadService.exceedsLimit(exportable(filter), organizationId, MAX_AUDIT_ROWS);
    }

    /** The filter of an export: report exports are left out in the
     * query itself unless asked for, so the existence check, the limit
     * and the rows share one predicate.
     * @param filter optional normalized filters
     * @return the effective filter of the export
     */
    static AuditHistoryFilter exportable(final AuditHistoryFilter filter) {
        final AuditHistoryFilter effective = filter == null ? AuditHistoryFilter.NONE : filter;
        return effective.eventTypes().contains(REPORT_EXPORTED) ? effective : effective.excluding(REPORT_EXPORTED);
    }

    // Formats one immutable historical snapshot, in header order.
    private List<String> buildRow(final AuditEntry entry, final Map<String, String> people,
                                  final Map<String, String> courses, final AuditCellTexts cells,
                                  final ReportTexts texts) {
        final String date = entry.getOccurredAt() == null ? "" : texts.dateTimeFormatter()
                .format(entry.getOccurredAt().atZone(engineProperties.getZoneId()));
        return List.of(date,
                cells.event(entry.getEventType()),
                cells.entityType(entry.getEntityType()),
                resourceLabel(entry, courses, texts),
                cells.value(entry.getOldValue()),
                cells.value(entry.getNewValue()),
                ExportCells.redactIdentifiers(entry.getReason()),
                authorLabel(entry, people, texts));
    }

    // "Name (KEY)" when the stored name says more than the key; a cohort with
    // no stored name takes the name of its course; a report export, the name
    // of the report.
    private static String resourceLabel(final AuditEntry entry, final Map<String, String> courses,
                                        final ReportTexts texts) {
        final String key = textOf(entry.getEntityKey());
        String name = textOf(entry.getEntityLabel());
        if (REPORT_EXPORT.equals(entry.getEntityType()) && texts.has("audit.export_type." + key)) {
            return texts.get("audit.export_type." + key);
        }
        if (COURSE_COHORT.equals(entry.getEntityType()) && (name.isEmpty() || name.equalsIgnoreCase(key))) {
            name = entry.getCourseId() == null ? "" : textOf(courses.get(entry.getCourseId().toString()));
        }
        if (!ExportCells.isUsableName(name) || name.equalsIgnoreCase(key)) {
            return ExportCells.redactIdentifiers(key);
        }
        return key.isEmpty() ? name : ExportCells.redactIdentifiers(name + " (" + key + ")");
    }

    /** Resolves the authors and professors with no stored name, in one call.
     * @param entries ordered audit entries
     * @param organizationId owning organization
     * @return available directory names
     */
    private Map<String, String> lookUpPeople(final List<AuditEntry> entries, final UUID organizationId) {
        final Set<String> ids = new LinkedHashSet<>();
        final List<Object> snapshots = new ArrayList<>();
        for (AuditEntry entry : entries) {
            if (!ExportCells.isUsableName(entry.getActorName()) && ExportCells.isIdentifier(entry.getActorId())) {
                ids.add(entry.getActorId());
            }
            snapshots.add(entry.getOldValue());
            snapshots.add(entry.getNewValue());
        }
        ids.addAll(AuditCellTexts.unnamedProfessors(snapshots));
        if (ids.isEmpty()) {
            return Map.of();
        }
        final Map<String, String> names = nameResolver.studentNames(ids, organizationId);
        return names == null ? Map.of() : names;
    }

    /** Resolves the courses of cohorts named only by their key, in one call.
     * @param entries ordered audit entries
     * @return course names by course id
     */
    private Map<String, String> lookUpCourses(final List<AuditEntry> entries) {
        final Set<String> ids = new LinkedHashSet<>();
        for (AuditEntry entry : entries) {
            final String label = textOf(entry.getEntityLabel());
            if (COURSE_COHORT.equals(entry.getEntityType()) && entry.getCourseId() != null
                    && (label.isEmpty() || label.equalsIgnoreCase(textOf(entry.getEntityKey())))) {
                ids.add(entry.getCourseId().toString());
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        final Map<String, String> names = nameResolver.courseNames(ids);
        if (names == null) {
            return Map.of();
        }
        final Map<String, String> usable = new HashMap<>();
        names.forEach((id, name) -> {
            if (ExportCells.isUsableName(name)) {
                usable.put(id, name);
            }
        });
        return usable;
    }

    /** Prefers stored names, then directory names, then the platform's own.
     * @param entry stored actor snapshot
     * @param people resolved directory names
     * @param texts texts of the language of the report
     * @return safe actor label, never a UUID
     */
    private static String authorLabel(final AuditEntry entry, final Map<String, String> people,
                                      final ReportTexts texts) {
        if (ExportCells.isUsableName(entry.getActorName())) {
            return entry.getActorName();
        }
        final String actorId = textOf(entry.getActorId()).toUpperCase(Locale.ROOT);
        if (SYSTEM_MARKER.matcher(actorId).matches()) {
            return texts.get("audit.actor.system");
        }
        if (SERVICE_KIND.equals(entry.getActorKind())) {
            return texts.get("audit.actor.service");
        }
        final String name = entry.getActorId() == null ? null : people.get(entry.getActorId());
        return ExportCells.isUsableName(name) ? name : texts.get("audit.actor.none");
    }

    private static String textOf(final String value) {
        return value == null ? "" : value.trim();
    }
}
