package ar.edu.utn.frc.tup.p4.administration.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@DisplayName("Tests unitarios para la entidad GlobalParameterHistory")
class GlobalParameterHistoryTest {

    @Test
    @DisplayName("Debe instanciar y asignar atributos correctamente mediante Builder")
    void builder_atributosCompletos_instanciaValida() {
        // GIVEN
        UUID id = UUID.randomUUID();
        String paramKey = "PAR-13";
        Integer value = 5;
        Integer version = 2;
        String reason = "Ajuste de reintentos por Sprint 1";
        String updatedBy = "USR-ADMIN-01";
        LocalDateTime updatedAt = LocalDateTime.now();

        // WHEN
        GlobalParameterHistory history = GlobalParameterHistory.builder()
                .id(id)
                .paramKey(paramKey)
                .value(value)
                .version(version)
                .reason(reason)
                .updatedBy(updatedBy)
                .updatedAt(updatedAt)
                .build();

        // THEN
        assertNotNull(history);
        assertEquals(id, history.getId());
        assertEquals(paramKey, history.getParamKey());
        assertEquals(value, history.getValue());
        assertEquals(version, history.getVersion());
        assertEquals(reason, history.getReason());
        assertEquals(updatedBy, history.getUpdatedBy());
        assertEquals(updatedAt, history.getUpdatedAt());
    }

    @Test
    @DisplayName("Debe permitir modificar propiedades mediante setters")
    void setters_modificarPropiedades_valoresActualizados() {
        // GIVEN
        GlobalParameterHistory history = new GlobalParameterHistory();
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        // WHEN
        history.setId(id);
        history.setParamKey("PAR-04");
        history.setValue(20);
        history.setVersion(3);
        history.setReason("Modificación acordada");
        history.setUpdatedBy("USR-ADMIN-02");
        history.setUpdatedAt(now);

        // THEN
        assertEquals(id, history.getId());
        assertEquals("PAR-04", history.getParamKey());
        assertEquals(20, history.getValue());
        assertEquals(3, history.getVersion());
        assertEquals("Modificación acordada", history.getReason());
        assertEquals("USR-ADMIN-02", history.getUpdatedBy());
        assertEquals(now, history.getUpdatedAt());
    }
}
