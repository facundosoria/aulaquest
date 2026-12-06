package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.AuditExportFiltersDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AuditExportFilterCodec")
@Tag("unit")
class AuditExportFilterCodecTest {

    /** Checks both the text-length boundary and the first invalid length. */
    @Test
    @DisplayName("Search accepts 100 characters and rejects 101")
    void check_searchLength_enforcesEndpointBoundary() {
        // GIVEN
        AuditExportFiltersDto filters = AuditExportFiltersDto.builder().q("x".repeat(100)).build();
        // WHEN
        codec.check(ExportType.PARAMETERS_AUDIT, filters);
        filters.setQ("x".repeat(101));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> codec.check(ExportType.PARAMETERS_AUDIT, filters));
        // THEN
        assertThat(error.getStatusCode().value()).isEqualTo(400);
    }

    /** Validates optional periods and rejects filters on unrelated reports. */
    @Test
    @DisplayName("Optional periods keep inclusive boundaries and reject inverted ranges")
    void check_periodAndReportType_validatesRequest() {
        // GIVEN
        AuditExportFiltersDto filters = AuditExportFiltersDto.builder().from(FROM).build();
        // WHEN
        codec.check(ExportType.COHORT_SUMMARY, null);
        codec.check(ExportType.PARAMETERS_AUDIT, filters);
        filters.setTo(FROM);
        codec.check(ExportType.PARAMETERS_AUDIT, filters);
        filters.setFrom(TO);
        // THEN
        assertThrows(ResponseStatusException.class, () -> codec.check(ExportType.PARAMETERS_AUDIT, filters));
        assertThrows(ResponseStatusException.class, () -> codec.check(ExportType.COHORT_SUMMARY, filters));
    }

    /** Verifies every new filter survives the persisted job representation. */
    @Test
    @DisplayName("New audit filters and sort survive a job column round trip")
    void toFilter_newFields_roundTrips() {
        // GIVEN
        UUID course = new UUID(0, 3);
        AuditExportFiltersDto filters = AuditExportFiltersDto.builder().entityType(List.of("GLOBAL_PARAMETER"))
                .courseId(course).q(" PAR-12 ").sort("entity_name,asc").build();
        // WHEN
        Object column = codec.toColumn(filters);
        AuditHistoryFilter result = codec.toFilter(column);
        // THEN
        assertThat(column).isEqualTo(Map.of("entity_type", List.of("GLOBAL_PARAMETER"),
                "course_id", course.toString(), "q", "PAR-12", "sort", "entity_name,asc"));
        assertThat(result.entityTypes()).containsExactly("GLOBAL_PARAMETER");
        assertThat(result.courseId()).isEqualTo(course);
        assertThat(result.text()).isEqualTo("PAR-12");
        assertThat(codec.toSort(column)).isEqualTo("entity_name,asc");
    }

    /** Reads a real legacy JSON shape rather than a newly constructed DTO. */
    @Test
    @DisplayName("Old job JSON without new fields retains its filters and default order")
    void toFilter_oldStoredJson_preservesDefaults() throws Exception {
        // GIVEN
        Object column = new ObjectMapper().readValue("""
                {"resource":"PAR-12","actorId":"staff","eventType":["PARAMETER_CHANGED"],
                 "from":"2026-10-15T03:00:00Z","to":"2026-10-23T02:59:00Z"}
                """, Map.class);
        // WHEN
        AuditHistoryFilter result = codec.toFilter(column);
        // THEN
        assertThat(result.resource()).isEqualTo("PAR-12");
        assertThat(result.actorId()).isEqualTo("staff");
        assertThat(result.eventTypes()).containsExactly("PARAMETER_CHANGED");
        assertThat(result.from()).isEqualTo(FROM);
        assertThat(result.to()).isEqualTo(TO);
        assertThat(result.entityTypes()).isEmpty();
        assertThat(result.courseId()).isNull();
        assertThat(result.text()).isNull();
        assertThat(codec.toSort(column)).isNull();
        assertThat(codec.toSort(null)).isNull();
    }

    /** Invalid persisted or requested ordering must not silently change results.
     * @param sort invalid expression
     */
    @ParameterizedTest
    @ValueSource(strings = {"version,desc", "entity_key,sideways", "occurred_at,asc,desc"})
    @DisplayName("Invalid sort is rejected with 400")
    void check_invalidSort_rejectsRequestAndStoredJob(String sort) {
        // GIVEN
        AuditExportFiltersDto filters = AuditExportFiltersDto.builder().sort(sort).build();
        // WHEN
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> codec.check(ExportType.PARAMETERS_AUDIT, filters));
        // THEN
        assertThat(error.getStatusCode().value()).isEqualTo(400);
        assertThrows(ResponseStatusException.class, () -> codec.toSort(Map.of("sort", sort)));
        assertThrows(ResponseStatusException.class, () -> codec.toFilter(Map.of("sort", sort)));
    }

    private static final Instant FROM = Instant.parse("2026-10-15T03:00:00Z");
    private static final Instant TO = Instant.parse("2026-10-23T02:59:00Z");

    /** Same configuration as the application mapper (MappersConfig). */
    private final AuditExportFilterCodec codec =
            new AuditExportFilterCodec(new ObjectMapper().registerModule(new JavaTimeModule()));

    @Test
    @DisplayName("toColumn without filters leaves the column empty")
    void toColumn_null_returnsNull() {
        // GIVEN / WHEN / THEN
        assertThat(codec.toColumn(null)).isNull();
    }

    @Test
    @DisplayName("toColumn keeps the filters by their wire names, trimmed, with ISO-8601 instants")
    void toColumn_everyFilter_usesWireNamesAndIsoInstants() {
        // GIVEN
        AuditExportFiltersDto filters = AuditExportFiltersDto.builder()
                .resource(" PAR-13 ")
                .actorId("usr-1")
                .eventType(List.of("PARAMETER_CHANGED"))
                .from(FROM)
                .to(TO)
                .build();

        // WHEN
        Object column = codec.toColumn(filters);

        // THEN
        assertThat(column).isEqualTo(Map.of(
                "resource", "PAR-13",
                "actor_id", "usr-1",
                "event_type", List.of("PARAMETER_CHANGED"),
                "from", "2026-10-15T03:00:00Z",
                "to", "2026-10-23T02:59:00Z"));
    }

    @Test
    @DisplayName("toColumn leaves out the filters that were not sent or are blank")
    void toColumn_missingAndBlankFilters_areLeftOut() {
        // GIVEN
        AuditExportFiltersDto filters = AuditExportFiltersDto.builder()
                .resource("   ")
                .eventType(List.of())
                .entityType(List.of())
                .to(TO)
                .build();

        // WHEN
        Object column = codec.toColumn(filters);

        // THEN
        assertThat(column).isEqualTo(Map.of("to", "2026-10-23T02:59:00Z"));
    }

    @Test
    @DisplayName("toFilter of an empty column is no filter at all")
    void toFilter_null_returnsNone() {
        // GIVEN / WHEN / THEN
        assertThat(codec.toFilter(null)).isEqualTo(AuditHistoryFilter.NONE);
    }

    @Test
    @DisplayName("toFilter reads back what toColumn stored")
    void toFilter_storedColumn_givesTheSameFilters() {
        // GIVEN a column as the job stores it
        Object column = codec.toColumn(AuditExportFiltersDto.builder()
                .resource("PAR-13")
                .actorId("usr-1")
                .eventType(List.of("PARAMETER_CHANGED", "PARAMETER_DEFINITION_CREATED"))
                .from(FROM)
                .to(TO)
                .build());

        // WHEN
        AuditHistoryFilter filter = codec.toFilter(column);

        // THEN
        assertThat(filter.resource()).isEqualTo("PAR-13");
        assertThat(filter.actorId()).isEqualTo("usr-1");
        assertThat(filter.eventTypes()).containsExactlyInAnyOrder("PARAMETER_CHANGED", "PARAMETER_DEFINITION_CREATED");
        assertThat(filter.from()).isEqualTo(FROM);
        assertThat(filter.to()).isEqualTo(TO);
    }
}
