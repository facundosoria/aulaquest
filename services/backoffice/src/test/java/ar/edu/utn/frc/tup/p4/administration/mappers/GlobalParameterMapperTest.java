package ar.edu.utn.frc.tup.p4.administration.mappers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for GlobalParameterMapper")
class GlobalParameterMapperTest {

    private GlobalParameterMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new GlobalParameterMapper();
    }

    @Test
    @DisplayName("toDto_validEntityWithConsumers_mapsAllFieldsCorrectly")
    void toDto_validEntityWithConsumers_mapsAllFieldsCorrectly() {
        // GIVEN
        LocalDateTime now = LocalDateTime.now();
        GlobalParameter entity = GlobalParameter.builder()
                .id(UUID.randomUUID())
                .paramKey("PAR-01")
                .name("Default XP")
                .description("Default experience points")
                .value(Map.of("EASY", 10, "HARD", 50))
                .version(2)
                .status("ACTIVE")
                .valueType("JSON")
                .consumers("T03, T05 , T07")
                .parameterType("COURSE")
                .updatedBy("admin-123")
                .updatedAt(now)
                .build();

        // WHEN
        ParameterResponseDto dto = mapper.toDto(entity);

        // THEN
        assertNotNull(dto);
        assertEquals("PAR-01", dto.getKey());
        assertEquals("Default XP", dto.getName());
        assertEquals("Default experience points", dto.getDescription());
        assertEquals(Map.of("EASY", 10, "HARD", 50), dto.getValue());
        assertEquals(2, dto.getVersion());
        assertEquals("ACTIVE", dto.getStatus());
        assertEquals("JSON", dto.getValueType());
        assertEquals(List.of("T03", "T05", "T07"), dto.getConsumers());
        assertEquals("COURSE", dto.getParameterType());
        assertEquals(now, dto.getUpdatedAt());
    }

    @Test
    @DisplayName("toDto_entityWithNullOrBlankConsumers_returnsEmptyConsumersList")
    void toDto_entityWithNullOrBlankConsumers_returnsEmptyConsumersList() {
        // GIVEN
        GlobalParameter entityWithNullConsumers = GlobalParameter.builder()
                .paramKey("PAR-04")
                .name("Penalty")
                .consumers(null)
                .build();

        GlobalParameter entityWithBlankConsumers = GlobalParameter.builder()
                .paramKey("PAR-05")
                .name("Penalty 2")
                .consumers("   ")
                .build();

        // WHEN
        ParameterResponseDto dto1 = mapper.toDto(entityWithNullConsumers);
        ParameterResponseDto dto2 = mapper.toDto(entityWithBlankConsumers);

        // THEN
        assertNotNull(dto1);
        assertTrue(dto1.getConsumers().isEmpty());
        assertNotNull(dto2);
        assertTrue(dto2.getConsumers().isEmpty());
    }

    @Test
    @DisplayName("toDto_nullEntity_returnsNull")
    void toDto_nullEntity_returnsNull() {
        // GIVEN
        GlobalParameter entity = null;

        // WHEN
        ParameterResponseDto dto = mapper.toDto(entity);

        // THEN
        assertNull(dto);
    }

    @Test
    @DisplayName("toDto drops the consumer segments left blank between commas")
    void toDto_consumersWithBlankSegments_filtersThemOut() {
        // GIVEN a consumer list with empty segments between commas
        GlobalParameter entity = GlobalParameter.builder()
                .paramKey("PAR-07")
                .name("Market fee")
                .consumers("T03, ,T07,, T09 ")
                .build();

        // WHEN
        ParameterResponseDto dto = mapper.toDto(entity);

        // THEN the blank segments are dropped
        assertNotNull(dto);
        assertEquals(List.of("T03", "T07", "T09"), dto.getConsumers());
    }

    @Test
    @DisplayName("toDto_consumersWithASingleValue_mapsOneElement")
    void toDto_consumersWithASingleValue_mapsOneElement() {
        // GIVEN a consumer list with a single value
        GlobalParameter entity = GlobalParameter.builder()
                .paramKey("PAR-18")
                .name("Course coefficient")
                .consumers("T02")
                .build();

        // WHEN
        ParameterResponseDto dto = mapper.toDto(entity);

        // THEN the single value is mapped
        assertNotNull(dto);
        assertEquals(List.of("T02"), dto.getConsumers());
    }

    @Test
    @DisplayName("toHistoryDto_validEntity_mapsAllFieldsCorrectly")
    void toHistoryDto_validEntity_mapsAllFieldsCorrectly() {
        // GIVEN
        LocalDateTime now = LocalDateTime.now();
        GlobalParameterHistory history = GlobalParameterHistory.builder()
                .id(UUID.randomUUID())
                .paramKey("PAR-01")
                .value(30)
                .version(3)
                .reason("Adjusted value based on feedback")
                .updatedBy("admin-456")
                .updatedAt(now)
                .build();

        Object previousValue = 20;

        // WHEN
        ParameterHistoryResponseDto dto = mapper.toHistoryDto(history, previousValue);

        // THEN
        assertNotNull(dto);
        assertEquals(3, dto.getVersion());
        assertEquals(30, dto.getValue());
        assertEquals(20, dto.getPreviousValue());
        assertEquals("Adjusted value based on feedback", dto.getReason());
        assertEquals("admin-456", dto.getChangedBy());
        assertEquals(now, dto.getChangedAt());
    }

    @Test
    @DisplayName("toHistoryDto_organizationHistory_mapsEveryField")
    void toHistoryDto_organizationHistory_mapsEveryField() {
        // GIVEN
        LocalDateTime changedAt = LocalDateTime.now();
        OrganizationParameterHistory history = OrganizationParameterHistory.builder()
                .id(UUID.randomUUID())
                .organizationId(UUID.randomUUID())
                .paramKey("PAR-12")
                .value(Map.of("initial_lives", 4, "max_lives", 5))
                .version(3)
                .reason("Organization-specific adjustment")
                .updatedBy("admin-456")
                .updatedAt(changedAt)
                .build();

        // WHEN
        ParameterHistoryResponseDto dto = mapper.toHistoryDto(history, Map.of("initial_lives", 3));

        // THEN
        assertNotNull(dto);
        assertEquals(3, dto.getVersion());
        assertEquals(Map.of("initial_lives", 4, "max_lives", 5), dto.getValue());
        assertEquals(Map.of("initial_lives", 3), dto.getPreviousValue());
        assertEquals("Organization-specific adjustment", dto.getReason());
        assertEquals("admin-456", dto.getChangedBy());
        assertEquals(changedAt, dto.getChangedAt());
    }

    @Test
    @DisplayName("toHistoryDto_nullEntity_returnsNull")
    void toHistoryDto_nullEntity_returnsNull() {
        // GIVEN
        GlobalParameterHistory history = null;

        // WHEN
        ParameterHistoryResponseDto dto = mapper.toHistoryDto(history, null);

        // THEN
        assertNull(dto);
    }
}
