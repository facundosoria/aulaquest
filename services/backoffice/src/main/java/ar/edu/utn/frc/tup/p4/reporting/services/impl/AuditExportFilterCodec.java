package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.AuditExportFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks the filters of an audit export, keeps them in the job and reads them
 * back. They are stored with their wire names and ISO-8601 instants, so the
 * column reads like the request did; a filter not sent is not stored.
 */
@Component
@RequiredArgsConstructor
public class AuditExportFilterCodec {

    /** Mapper of the application, which reads the ISO-8601 instants back. */
    private final ObjectMapper objectMapper;

    // The filters are the ones of GET /audit: they only make sense on the export
    // of that history, and on any other report they would be ignored.
    /**
     * Refuses filters the export cannot apply.
     *
     * @param type type of the export
     * @param filters filters of the request, or null
     * @throws ResponseStatusException 400 on another type or an inverted period
     */
    public void check(final ExportType type, final AuditExportFiltersDto filters) {
        if (filters == null) {
            return;
        }
        if (type != ExportType.PARAMETERS_AUDIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "filters is accepted only for PARAMETERS_AUDIT exports");
        }
        if (filters.getFrom() != null && filters.getTo() != null && filters.getFrom().isAfter(filters.getTo())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "filters.from must not be after filters.to");
        }
        if (filters.getSort() != null && !filters.getSort().matches(AuditQueryDto.SORT_PATTERN)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "filters.sort is not a supported audit sort");
        }
        if (filters.getQ() != null && filters.getQ().length() > AuditQueryDto.MAX_TEXT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "filters.q must have at most 100 characters");
        }
    }

    /**
     * Turns the filters of the request into the value of the job column.
     *
     * @param filters filters of the request, or null
     * @return the filters by their wire names; null without filters
     */
    public Object toColumn(final AuditExportFiltersDto filters) {
        if (filters == null) {
            return null;
        }
        final Map<String, Object> column = new LinkedHashMap<>();
        putText(column, "resource", filters.getResource());
        putText(column, "actor_id", filters.getActorId());
        putText(column, "q", filters.getQ());
        putText(column, "sort", filters.getSort());
        if (filters.getCourseId() != null) {
            column.put("course_id", filters.getCourseId().toString());
        }
        if (filters.getEntityType() != null && !filters.getEntityType().isEmpty()) {
            column.put("entity_type", List.copyOf(filters.getEntityType()));
        }
        if (filters.getEventType() != null && !filters.getEventType().isEmpty()) {
            column.put("event_type", List.copyOf(filters.getEventType()));
        }
        putInstant(column, "from", filters.getFrom());
        putInstant(column, "to", filters.getTo());
        return column;
    }

    /**
     * Reads the filters a job stored.
     *
     * @param column value of the job column, or null
     * @return the filters of the history query; no filter when the job has none
     */
    public AuditHistoryFilter toFilter(final Object column) {
        if (column == null) {
            return AuditHistoryFilter.NONE;
        }
        final AuditExportFiltersDto filters = objectMapper.convertValue(column, AuditExportFiltersDto.class);
        check(ExportType.PARAMETERS_AUDIT, filters);
        return AuditHistoryFilter.of(AuditQueryDto.builder().resource(filters.getResource())
                .actorId(filters.getActorId()).eventType(filters.getEventType()).entityType(filters.getEntityType())
                .courseId(filters.getCourseId()).q(filters.getQ()).from(filters.getFrom()).to(filters.getTo()).build());
    }

    /** Reads the stored sort, preserving the default for older jobs.
     * @param column stored filter object, or null
     * @return public sort expression, or null for the default
     */
    public String toSort(final Object column) {
        if (column == null) {
            return null;
        }
        final AuditExportFiltersDto filters = objectMapper.convertValue(column, AuditExportFiltersDto.class);
        check(ExportType.PARAMETERS_AUDIT, filters);
        return filters.getSort();
    }

    /** Stores nonblank text using its public wire name.
     * @param column persisted filters
     * @param name wire field name
     * @param value optional text
     */
    private static void putText(final Map<String, Object> column, final String name, final String value) {
        if (StringUtils.hasText(value)) {
            column.put(name, value.trim());
        }
    }

    /** Stores an optional instant in the legacy ISO-8601 representation.
     * @param column persisted filters
     * @param name wire field name
     * @param value optional instant
     */
    private static void putInstant(final Map<String, Object> column, final String name, final Instant value) {
        if (value != null) {
            column.put(name, value.toString());
        }
    }
}
