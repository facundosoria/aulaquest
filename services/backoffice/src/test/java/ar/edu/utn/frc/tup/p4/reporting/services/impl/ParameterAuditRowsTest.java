package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.services.AuditExportReadService;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Tests audit cells independently of persistence and directory adapters. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Audit export rows")
class ParameterAuditRowsTest {
    /** Owning organization. */
    private static final UUID ORGANIZATION = new UUID(0, 1);
    /** The filter of an export with no narrowing: every entry but the exports of reports. */
    private static final AuditHistoryFilter EXPORTABLE = ParameterAuditRows.exportable(AuditHistoryFilter.NONE);
    /** Person identifier used only for directory lookup. */
    private static final String ACTOR = "10000000-0000-4000-8000-000000000001";
    /** Professor identifier stored in an assignment snapshot. */
    private static final String PROFESSOR = "20000000-0000-4000-8000-000000000002";
    /** Course of a cohort entry. */
    private static final UUID COURSE = new UUID(0, 9);
    /** Administration read boundary. */
    @Mock
    private AuditExportReadService reader;
    /** Directory adapter. */
    @Mock
    private ExportNameResolver names;
    /** Report time configuration. */
    @Mock
    private ReportEngineProperties properties;
    /** Subject under test. */
    @InjectMocks
    private ParameterAuditRows rows;

    /** Checks column order, words, historical names and repository order. */
    @Test
    @DisplayName("Stored names win, cells are worded and rows keep the database order")
    void build_creationsAndStoredNames_preservesOrderAndWordsCells() {
        // GIVEN
        AuditEntry creation = entry("Historical name");
        creation.setEventType("PARAMETER_DEFINITION_CREATED");
        creation.setNewValue("Created");
        creation.setOccurredAt(Instant.parse("2026-10-01T12:00:00Z"));
        AuditEntry change = entry("Another historical name");
        change.setOldValue(Map.of("initial_lives", 3));
        change.setNewValue(Map.of("initial_lives", 5));
        stubZone();
        when(reader.findEntries(EXPORTABLE, "entity_name,asc", ORGANIZATION,
                ParameterAuditRows.MAX_AUDIT_ROWS)).thenReturn(List.of(creation, change));
        // WHEN
        List<List<String>> result = rows.build(null, "entity_name,asc", ORGANIZATION);
        // THEN
        assertThat(ParameterAuditRows.HEADERS).containsExactly("Fecha", "Evento", "Tipo", "Recurso", "Antes",
                "Después", "Motivo", "Responsable");
        assertThat(result.get(0)).containsExactly("01/10/2026 12:00", "Creación de parámetro", "Parámetro global",
                "Lives (PAR-12)", "", "Created", "Reason", "Historical name");
        assertThat(result.get(1).get(4)).isEqualTo("Vidas iniciales: 3");
        assertThat(result.get(1).get(5)).isEqualTo("Vidas iniciales: 5");
        assertThat(result.get(1).get(7)).isEqualTo("Another historical name");
        verifyNoInteractions(names);
    }

    /** Checks name fallback and never exposes an identifier as a name.
     * @param name unusable directory response
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", ACTOR, "Name 10000000-0000-4000-8000-000000000001"})
    @DisplayName("Unusable stored and directory names say the person is not identified")
    void build_unusableNames_usesNeutralLabel(String name) {
        // GIVEN
        AuditEntry entry = entry(ACTOR);
        when(reader.findEntries(any(), any(), eq(ORGANIZATION), eq(ParameterAuditRows.MAX_AUDIT_ROWS)))
                .thenReturn(List.of(entry));
        when(names.studentNames(Set.of(ACTOR), ORGANIZATION))
                .thenReturn(name == null ? null : Map.of(ACTOR, name));
        // WHEN
        List<List<String>> result = rows.build(null, "occurred_at,desc", ORGANIZATION);
        // THEN
        assertThat(result.getFirst().get(7)).isEqualTo("Responsable no identificado");
    }

    /** Missing historical actors are resolved in a single batch. */
    @Test
    @DisplayName("Missing historical names use one batched directory call")
    void build_missingStoredNames_usesDirectoryBatch() {
        // GIVEN
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(entry(null), entry(" ")));
        when(names.studentNames(Set.of(ACTOR), ORGANIZATION)).thenReturn(Map.of(ACTOR, "Directory name"));
        // WHEN
        List<List<String>> result = rows.build(null, ORGANIZATION);
        // THEN
        assertThat(result).allSatisfy(row -> assertThat(row.get(7)).isEqualTo("Directory name"));
        verify(names).studentNames(Set.of(ACTOR), ORGANIZATION);
    }

    /** Values and reasons retain text around redacted identifiers. */
    @Test
    @DisplayName("Snapshots and reasons redact UUIDs without losing surrounding text")
    void build_identifiersInSnapshots_redactsIdentifiers() {
        // GIVEN
        AuditEntry entry = entry("Name");
        entry.setOldValue(Map.of("user", ACTOR));
        entry.setNewValue("after " + ACTOR);
        entry.setReason("reason " + ACTOR);
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(entry));
        // WHEN
        List<String> result = rows.build(null, ORGANIZATION).getFirst();
        // THEN
        assertThat(result.get(4)).isEqualTo("User: [id]");
        assertThat(result.get(5)).isEqualTo("after [id]");
        assertThat(result.get(6)).isEqualTo("reason [id]");
    }

    /** The platform, other services and missing authors each say who they are.
     * @param actorId stored author marker
     */
    @ParameterizedTest
    @ValueSource(strings = {"SYSTEM", "SYSTEM_ALIGN", "system_align"})
    @DisplayName("System actor markers read as the platform itself")
    void build_systemActor_readsAsSystem(String actorId) {
        // GIVEN
        AuditEntry entry = entry(null);
        entry.setActorId(actorId);
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(entry));
        // WHEN
        List<String> result = rows.build(null, ORGANIZATION).getFirst();
        // THEN
        assertThat(result.get(7)).isEqualTo("Sistema");
        verifyNoInteractions(names);
    }

    /** Another service of the platform is named as such; no author at all is not identified. */
    @Test
    @DisplayName("A service actor reads as a service and a missing actor as not identified")
    void build_serviceAndMissingActors_useTheirLabels() {
        // GIVEN
        AuditEntry service = entry(null);
        service.setActorId("course-service");
        service.setActorKind("SERVICE");
        AuditEntry missing = entry(null);
        missing.setActorId(null);
        missing.setActorKind("SYSTEM");
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(service, missing));
        // WHEN
        List<List<String>> result = rows.build(null, ORGANIZATION);
        // THEN
        assertThat(result.get(0).get(7)).isEqualTo("Servicio");
        assertThat(result.get(1).get(7)).isEqualTo("Responsable no identificado");
        verifyNoInteractions(names);
    }

    /** The export of a report is reading activity, kept only when the filter asks for it. */
    @Test
    @DisplayName("A report export, when asked for, is worded like any other entry")
    void build_reportExportAskedFor_isWorded() {
        // GIVEN
        AuditEntry export = entry("Ana");
        export.setEventType(ParameterAuditRows.REPORT_EXPORTED);
        export.setEntityType("REPORT_EXPORT");
        export.setEntityKey("PARAMETERS_AUDIT");
        export.setEntityLabel("PARAMETERS_AUDIT");
        AuditHistoryFilter onlyExports = AuditHistoryFilter.of(null, null, List.of("REPORT_EXPORTED"), null, null);
        when(reader.findEntries(onlyExports, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(export));
        // WHEN
        List<List<String>> asked = rows.build(onlyExports, null, ORGANIZATION);
        // THEN
        assertThat(asked).hasSize(1);
        assertThat(asked.getFirst().get(1)).isEqualTo("Exportación de reporte");
        assertThat(asked.getFirst().get(3)).isEqualTo("Auditoría de parámetros");
    }

    /** A cohort known only by its key takes its course name; professors are named, never identified. */
    @Test
    @DisplayName("Cohort assignments name the course, the role and the professor")
    void build_professorAssignment_namesCourseRoleAndProfessor() {
        // GIVEN
        AuditEntry named = assignment(PROFESSOR);
        AuditEntry unnamed = assignment("30000000-0000-4000-8000-000000000003");
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(named, unnamed));
        when(names.courseNames(Set.of(COURSE.toString()))).thenReturn(Map.of(COURSE.toString(), "Programación III"));
        when(names.studentNames(any(), eq(ORGANIZATION))).thenReturn(Map.of(PROFESSOR, "María Fernández"));
        // WHEN
        List<List<String>> result = rows.build(null, ORGANIZATION);
        // THEN
        assertThat(result.get(0)).containsExactly("", "Docente asignado", "Comisión de curso",
                "Programación III (COH-1C07CC86)", "",
                "Rol: Profesor de solo lectura · Docente: María Fernández", "", "Responsable no identificado");
        assertThat(result.get(1).get(5)).isEqualTo("Rol: Profesor de solo lectura · Docente: sin nombre registrado");
        assertThat(String.join(" ", result.get(1))).doesNotContain("30000000");
    }

    /** Values are worded: booleans, dates, statuses and the AI switch. */
    @Test
    @DisplayName("Booleans, dates, statuses and the AI switch are worded")
    void build_typedValues_areWorded() {
        // GIVEN
        AuditEntry setting = entry("Ana");
        setting.setOldValue(false);
        setting.setNewValue(true);
        AuditEntry cohort = entry("Ana");
        cohort.setEntityType("COURSE_COHORT");
        cohort.setEntityKey("COH-03B73204");
        cohort.setEntityLabel("Programación III");
        Map<String, Object> activated = new LinkedHashMap<>();
        activated.put("status", "ACTIVE");
        activated.put("start_date", "2026-11-14");
        activated.put("ai_enabled", true);
        activated.put("filters", Map.of("from", "2026-11-09T03:00:00Z"));
        cohort.setNewValue(activated);
        stubZone();
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(setting, cohort));
        // WHEN
        List<List<String>> result = rows.build(null, ORGANIZATION);
        // THEN
        assertThat(result.get(0).get(4)).isEqualTo("No");
        assertThat(result.get(0).get(5)).isEqualTo("Sí");
        assertThat(result.get(1).get(3)).isEqualTo("Programación III (COH-03B73204)");
        assertThat(result.get(1).get(5)).isEqualTo("Estado: Activo · Fecha de inicio: 14/11/2026"
                + " · Inteligencia artificial: Activada · Filtros: Desde: 09/11/2026 03:00");
    }

    /** The language of the report words the headers and the cells. */
    @Test
    @DisplayName("An English report words headers and cells in English")
    void build_english_wordsHeadersAndCells() {
        // GIVEN
        AuditEntry entry = entry(null);
        entry.setActorId("SYSTEM");
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(entry));
        // WHEN
        List<String> result = rows.build(null, null, ORGANIZATION, "en").getFirst();
        // THEN
        assertThat(ParameterAuditRows.headersIn(ReportTexts.of("en"))).contains("Date", "Event", "After");
        assertThat(result.get(1)).isEqualTo("Parameter update");
        assertThat(result.get(7)).isEqualTo("System");
    }

    /** Unknown codes are made readable instead of shown raw. */
    @Test
    @DisplayName("Unknown events and types are made readable")
    void build_unknownCodes_areMadeReadable() {
        // GIVEN
        AuditEntry entry = entry("Ana");
        entry.setEventType("BADGE_GRANTED");
        entry.setEntityType("BADGE");
        when(reader.findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(List.of(entry));
        // WHEN
        List<String> result = rows.build(null, ORGANIZATION).getFirst();
        // THEN
        assertThat(result.get(1)).isEqualTo("Badge granted");
        assertThat(result.get(2)).isEqualTo("Badge");
    }

    /** Precheck limit delegates using the shared MAX_AUDIT_ROWS constant. */
    @Test
    @DisplayName("exceedsLimit forwards the normalized filter, tenant and MAX_AUDIT_ROWS cap")
    void exceedsLimit_withFilter_delegatesWithMaxAuditRows() {
        // GIVEN
        when(reader.exceedsLimit(EXPORTABLE, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS))
                .thenReturn(true);
        // WHEN
        boolean result = rows.exceedsLimit(null, ORGANIZATION);
        // THEN
        assertThat(result).isTrue();
        verify(reader).exceedsLimit(EXPORTABLE, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS);
    }

    /** The existence check, the limit and the rows ask the same filter, exports left out. */
    @Test
    @DisplayName("Existence, limit and rows share one predicate that leaves report exports out")
    void exportable_default_leavesReportExportsOutOfEveryQuery() {
        // GIVEN
        when(reader.findEntries(any(), any(), eq(ORGANIZATION), eq(ParameterAuditRows.MAX_AUDIT_ROWS)))
                .thenReturn(List.of());
        // WHEN
        rows.hasRows(null, ORGANIZATION);
        rows.exceedsLimit(null, ORGANIZATION);
        rows.build(null, ORGANIZATION);
        // THEN
        assertThat(EXPORTABLE.excludedEventTypes()).containsExactly(ParameterAuditRows.REPORT_EXPORTED);
        verify(reader).hasEntries(EXPORTABLE, ORGANIZATION);
        verify(reader).exceedsLimit(EXPORTABLE, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS);
        verify(reader).findEntries(EXPORTABLE, null, ORGANIZATION, ParameterAuditRows.MAX_AUDIT_ROWS);
    }

    /** Asked for by its event type, the exports are read like any other entry. */
    @Test
    @DisplayName("A filter that names report exports keeps them in the query")
    void exportable_filterNamingExports_keepsThem() {
        // GIVEN
        AuditHistoryFilter onlyExports = AuditHistoryFilter.of(null, null, List.of("REPORT_EXPORTED"), null, null);
        // WHEN
        AuditHistoryFilter effective = ParameterAuditRows.exportable(onlyExports);
        // THEN
        assertThat(effective).isSameAs(onlyExports);
        assertThat(effective.excludedEventTypes()).isEmpty();
    }

    private void stubZone() {
        lenient().when(properties.getZoneId()).thenReturn(ZoneOffset.UTC);
    }

    /** Creates an audit entry without invoking any recorder.
     * @param actorName stored historical name
     * @return fixture row
     */
    private static AuditEntry entry(String actorName) {
        AuditEntry entry = new AuditEntry();
        entry.setOrganizationId(ORGANIZATION);
        entry.setEventType("PARAMETER_CHANGED");
        entry.setEntityType("GLOBAL_PARAMETER");
        entry.setEntityKey("PAR-12");
        entry.setEntityLabel("Lives");
        entry.setActorId(ACTOR);
        entry.setActorName(actorName);
        entry.setReason("Reason");
        return entry;
    }

    /** A professor assignment the course service sent without a name.
     * @param professorId professor of the snapshot
     * @return fixture row
     */
    private static AuditEntry assignment(String professorId) {
        AuditEntry entry = entry(null);
        entry.setEventType("PROFESSOR_ASSIGNED");
        entry.setEntityType("COURSE_COHORT");
        entry.setEntityKey("COH-1C07CC86");
        entry.setEntityLabel("COH-1C07CC86");
        entry.setCourseId(COURSE);
        entry.setActorId(null);
        entry.setActorKind("SYSTEM");
        entry.setReason(null);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("role", "PROFESSOR_READ_ONLY");
        value.put("professor_id", professorId);
        value.put("professor_name", null);
        entry.setNewValue(value);
        return entry;
    }
}
