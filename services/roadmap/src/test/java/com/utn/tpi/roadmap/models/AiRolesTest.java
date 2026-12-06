package com.utn.tpi.roadmap.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Catálogo de asistentes de IA del nodo")
class AiRolesTest {

    @Test
    @DisplayName("null significa sin override y no se confunde con la lista vacía")
    void nullMeansNoOverride() {
        assertThat(AiRoles.fromRequest(null)).isNull();
        assertThat(AiRoles.toWire(null)).isNull();

        assertThat(AiRoles.fromRequest(List.of())).isEmpty();
        assertThat(AiRoles.toWire("")).isEmpty();
    }

    @Test
    @DisplayName("guarda solo los códigos del catálogo, sin repetir y ordenados")
    void keepsTheCatalogOnly() {
        assertThat(AiRoles.fromRequest(List.of("CORRECTOR", "TUTOR", "CORRECTOR", "OTRO")))
                .isEqualTo("CORRECTOR,TUTOR");
        assertThat(AiRoles.fromRequest(List.of("TUTOR"))).isEqualTo("TUTOR");
        assertThat(AiRoles.fromRequest(List.of("OTRO"))).isEmpty();
    }

    @Test
    @DisplayName("devuelve los códigos guardados al wire")
    void readsBackTheStoredCodes() {
        assertThat(AiRoles.toWire("CORRECTOR,TUTOR")).containsExactly("CORRECTOR", "TUTOR");
        assertThat(AiRoles.toWire(" TUTOR ")).containsExactly("TUTOR");
    }

    @Test
    @DisplayName("ida y vuelta estable para los casos del editor")
    void roundTripsTheEditorsCases() {
        assertThat(AiRoles.toWire(AiRoles.fromRequest(List.of("TUTOR", "CORRECTOR"))))
                .containsExactly("CORRECTOR", "TUTOR");
        assertThat(AiRoles.toWire(AiRoles.fromRequest(List.of()))).isEmpty();
        assertThat(AiRoles.toWire(AiRoles.fromRequest(null))).isNull();
    }
}
