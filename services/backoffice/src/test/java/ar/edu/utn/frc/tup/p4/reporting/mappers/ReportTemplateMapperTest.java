package ar.edu.utn.frc.tup.p4.reporting.mappers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mapper keeps the definition of a template as a JSON document in the
 * entity, so the entity does not depend on the DTOs, and rebuilds it on read.
 * The owner never comes from the request: the caller sets it.
 */
@Tag("unit")
class ReportTemplateMapperTest {

    private static final String OWNER = "usr-professor-1";

    private ObjectMapper objectMapper;

    private ReportTemplateMapper mapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
        mapper = new ReportTemplateMapper(objectMapper);
    }

    private static ReportConfigDto config() {
        return ReportConfigDto.builder()
                .courseId("C-1")
                .metrics(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS))
                .groupBy(List.of(ReportDimension.WEEK))
                .riskLevels(List.of(RiskLevel.RED))
                .from(LocalDate.of(2026, 9, 1))
                .to(LocalDate.of(2026, 9, 30))
                .build();
    }

    private static ReportTemplateDto template() {
        return ReportTemplateDto.builder().name("Weekly approval").courseId("C-1").config(config()).favorite(true).build();
    }

    @Test
    @DisplayName("The mapper is a Spring component, injectable like the other mappers")
    void annotations_reportTemplateMapper_isASpringComponent() {
        // GIVEN: the mapper class
        Class<ReportTemplateMapper> type = ReportTemplateMapper.class;

        // WHEN
        boolean isComponent = AnnotatedElementUtils.hasAnnotation(type, Component.class);

        // THEN
        assertTrue(isComponent);
    }

    @Test
    @DisplayName("A new entity takes the owner from the caller and the rest from the template")
    void toEntity_template_setsOwnerNameCourseFavoriteAndJsonConfig() {
        // GIVEN
        ReportTemplateDto template = template();

        // WHEN
        ReportTemplate entity = mapper.toEntity(OWNER, template);

        // THEN
        assertNull(entity.getId());
        assertEquals(OWNER, entity.getOwnerId());
        assertEquals("Weekly approval", entity.getName());
        assertEquals("C-1", entity.getCourseId());
        assertTrue(entity.isFavorite());
        assertEquals("APPROVAL_RATE", entity.getConfig().get("metrics").get(0).asText());
        assertEquals("2026-09-01", entity.getConfig().get("from").asText());
    }

    @Test
    @DisplayName("The configuration survives the trip to JSON and back, dates and enums included")
    void toDto_savedEntity_roundTripsTheConfiguration() {
        // GIVEN
        ReportTemplate entity = mapper.toEntity(OWNER, template());
        entity.setId(7L);

        // WHEN
        ReportTemplateDto dto = mapper.toDto(entity);

        // THEN
        assertEquals(7L, dto.getId());
        assertEquals("Weekly approval", dto.getName());
        assertEquals("C-1", dto.getCourseId());
        assertTrue(dto.isFavorite());
        assertEquals(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS), dto.getConfig().getMetrics());
        assertEquals(List.of(ReportDimension.WEEK), dto.getConfig().getGroupBy());
        assertEquals(List.of(RiskLevel.RED), dto.getConfig().getRiskLevels());
        assertEquals(LocalDate.of(2026, 9, 1), dto.getConfig().getFrom());
        assertEquals(LocalDate.of(2026, 9, 30), dto.getConfig().getTo());
    }

    @Test
    @DisplayName("Replacing the definition updates name, course, favorite and configuration, never the owner or the id")
    void apply_newDefinition_updatesEverythingButTheOwnerAndTheId() {
        // GIVEN
        ReportTemplate entity = mapper.toEntity(OWNER, template());
        entity.setId(7L);
        ReportConfigDto otherConfig = ReportConfigDto.builder().metrics(List.of(ReportMetric.FAILURE_RATE)).build();
        ReportTemplateDto replacement = ReportTemplateDto.builder().id(99L).name("Failures").courseId(null)
                .config(otherConfig).favorite(false).build();

        // WHEN
        mapper.apply(entity, replacement);

        // THEN
        assertEquals(7L, entity.getId());
        assertEquals(OWNER, entity.getOwnerId());
        assertEquals("Failures", entity.getName());
        assertNull(entity.getCourseId());
        assertFalse(entity.isFavorite());
        assertEquals("FAILURE_RATE", entity.getConfig().get("metrics").get(0).asText());
    }

    @Test
    @DisplayName("A stored configuration with a field this version does not know still reads")
    void toDto_storedConfigWithUnknownField_stillReads() {
        // GIVEN: a document written by a newer version
        ReportTemplate entity = mapper.toEntity(OWNER, template());
        ((ObjectNode) entity.getConfig()).put("addedLater", "x");

        // WHEN
        ReportTemplateDto dto = mapper.toDto(entity);

        // THEN
        assertEquals(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS), dto.getConfig().getMetrics());
    }

    @Test
    @DisplayName("A new configuration is stored with the snake_case keys of the HTTP wire")
    void toEntity_template_storesSnakeCaseKeys() {
        // GIVEN
        ReportTemplateDto template = template();

        // WHEN
        JsonNode config = mapper.toEntity(OWNER, template).getConfig();

        // THEN
        assertEquals("C-1", config.get("course_id").asText());
        assertEquals("WEEK", config.get("group_by").get(0).asText());
        assertEquals("RED", config.get("risk_levels").get(0).asText());
        assertFalse(config.has("courseId"));
        assertFalse(config.has("groupBy"));
        assertFalse(config.has("riskLevels"));
    }

    @Test
    @DisplayName("A template saved before the snake_case wire keeps its course, dimensions and risk filter")
    void toDto_storedConfigWithCamelCaseKeys_keepsCourseDimensionsAndRiskLevels() throws Exception {
        // GIVEN: a row written with the old camelCase keys
        ReportTemplate entity = new ReportTemplate();
        entity.setId(7L);
        entity.setOwnerId(OWNER);
        entity.setName("Saved before the migration");
        entity.setCourseId("C-1");
        entity.setConfig(objectMapper.readTree("""
                {"courseId": "C-1", "metrics": ["APPROVAL_RATE"],
                 "groupBy": ["WEEK", "CHALLENGE"], "riskLevels": ["RED"]}"""));

        // WHEN
        ReportConfigDto config = mapper.toDto(entity).getConfig();

        // THEN
        assertEquals("C-1", config.getCourseId());
        assertEquals(List.of(ReportDimension.WEEK, ReportDimension.CHALLENGE), config.getGroupBy());
        assertEquals(List.of(RiskLevel.RED), config.getRiskLevels());
        assertEquals(List.of(ReportMetric.APPROVAL_RATE), config.getMetrics());
    }

    @Test
    @DisplayName("A stored configuration that no longer matches the allow-list is reported, not hidden")
    void toDto_storedConfigWithUnknownMetric_isRejected() {
        // GIVEN: a metric that left the allow-list
        ReportTemplate entity = mapper.toEntity(OWNER, template());
        ((ArrayNode) entity.getConfig().get("metrics")).add("REMOVED_METRIC");

        // WHEN
        Executable reading = () -> mapper.toDto(entity);

        // THEN
        assertThrows(IllegalStateException.class, reading);
    }
}
