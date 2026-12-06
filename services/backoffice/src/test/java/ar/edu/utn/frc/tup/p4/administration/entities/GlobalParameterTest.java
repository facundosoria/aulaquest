package ar.edu.utn.frc.tup.p4.administration.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@Tag("unit")
@DisplayName("Unit tests for GlobalParameter entity")
class GlobalParameterTest {

    @Test
    @DisplayName("builder should instantiate and set all attributes correctly")
    void builder_fullAttributes_validInstance() {
        // GIVEN
        UUID id = UUID.randomUUID();
        String paramKey = "PAR-01";
        String name = "XP base por dificultad";
        String description = "XP base según dificultad";
        Map<String, Integer> value = Map.of("easy", 100, "medium", 250, "hard", 500);
        Integer version = 1;
        String updatedBy = "USR-ADMIN-01";
        LocalDateTime updatedAt = LocalDateTime.now();

        // WHEN
        GlobalParameter parameter = GlobalParameter.builder()
                .id(id)
                .paramKey(paramKey)
                .name(name)
                .description(description)
                .value(value)
                .version(version)
                .status("CONFIRMED")
                .valueType("OBJECT")
                .consumers("T03")
                .updatedBy(updatedBy)
                .updatedAt(updatedAt)
                .build();

        // THEN
        assertNotNull(parameter);
        assertEquals(id, parameter.getId());
        assertEquals(paramKey, parameter.getParamKey());
        assertEquals(name, parameter.getName());
        assertEquals(description, parameter.getDescription());
        assertEquals(value, parameter.getValue());
        assertEquals(version, parameter.getVersion());
        assertEquals("CONFIRMED", parameter.getStatus());
        assertEquals("OBJECT", parameter.getValueType());
        assertEquals("T03", parameter.getConsumers());
        assertEquals(updatedBy, parameter.getUpdatedBy());
        assertEquals(updatedAt, parameter.getUpdatedAt());
    }

    @Test
    @DisplayName("setters and default constructor should allow modifying properties correctly")
    void setters_modifyProperties_valuesUpdated() {
        // GIVEN
        GlobalParameter parameter = new GlobalParameter();
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        // WHEN
        parameter.setId(id);
        parameter.setParamKey("PAR-13");
        parameter.setName("Máximo de reintentos");
        parameter.setDescription("Límite de intentos");
        parameter.setValue(3);
        parameter.setVersion(2);
        parameter.setStatus("CONFIRMED");
        parameter.setValueType("INTEGER");
        parameter.setConsumers("T03");
        parameter.setUpdatedBy("USR-ADMIN-02");
        parameter.setUpdatedAt(now);

        // THEN
        assertEquals(id, parameter.getId());
        assertEquals("PAR-13", parameter.getParamKey());
        assertEquals("Máximo de reintentos", parameter.getName());
        assertEquals("Límite de intentos", parameter.getDescription());
        assertEquals(3, parameter.getValue());
        assertEquals(2, parameter.getVersion());
        assertEquals("CONFIRMED", parameter.getStatus());
        assertEquals("INTEGER", parameter.getValueType());
        assertEquals("T03", parameter.getConsumers());
        assertEquals("USR-ADMIN-02", parameter.getUpdatedBy());
        assertEquals(now, parameter.getUpdatedAt());
    }
}
