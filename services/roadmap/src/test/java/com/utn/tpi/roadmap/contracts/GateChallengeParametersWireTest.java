package com.utn.tpi.roadmap.contracts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contrato aditivo del gate: {@code custom_parameters} viaja en snake_case y no
 * reemplaza ni renombra los campos existentes (skill {@code snake-case-wire-java}).
 */
class GateChallengeParametersWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("el gate serializa custom_parameters junto a los campos existentes")
    void gate_should_serializeChallengeParameters_withoutBreakingExistingFields() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        GateEvaluation evaluation = GateEvaluation.allowed(challengeId, AttemptType.NORMAL, true, courseId, false)
                .withChallengeParameters(new ChallengeParameters(3, 45, null, false));

        String json = mapper.writeValueAsString(evaluation);

        assertThat(json)
                .contains("\"custom_parameters\":{\"allowed_retries\":3,\"time_limit_minutes\":45,"
                        + "\"allowed_item_types\":null,\"is_exam\":false,\"difficulty\":null,"
                        + "\"uses_ai\":null,\"ai_roles\":null,\"items_allowed\":null}")
                .contains("\"challenge_id\":\"" + challengeId + "\"")
                .contains("\"attempt_type\":\"NORMAL\"")
                .contains("\"is_mandatory\":true")
                .contains("\"course_cohort_id\":\"" + courseId + "\"")
                .doesNotContain("xpBase", "xp_base", "allowedRetries", "timeLimitMinutes", "customParameters");
    }

    @Test
    @DisplayName("los nulls de parámetros viajan explícitos cuando el nodo no tiene override")
    void gate_should_keepExplicitNulls_when_parametersAreUnset() throws Exception {
        GateEvaluation evaluation = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.LLM, false,
                UUID.randomUUID(), true).withChallengeParameters(new ChallengeParameters(null, null, null, true));

        String json = mapper.writeValueAsString(evaluation);

        assertThat(json)
                .contains("\"custom_parameters\":{\"allowed_retries\":null,\"time_limit_minutes\":null,"
                        + "\"allowed_item_types\":null,\"is_exam\":true,\"difficulty\":null,"
                        + "\"uses_ai\":null,\"ai_roles\":null,\"items_allowed\":null}");
    }

    @Test
    @DisplayName("la política de IA del nodo viaja en custom_parameters")
    void gate_should_serializeAiOverride_when_nodeHasIt() throws Exception {
        GateEvaluation evaluation = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.NORMAL, false,
                UUID.randomUUID(), false).withChallengeParameters(new ChallengeParameters(null, null, null, false,
                null, false, List.of(), null));

        String json = mapper.writeValueAsString(evaluation);

        assertThat(json)
                .contains("\"uses_ai\":false,\"ai_roles\":[],\"items_allowed\":null")
                .contains("\"attempt_type\":\"NORMAL\"");
    }

    @Test
    @DisplayName("el tipo de intento que no consume vidas viaja como LLM")
    void gate_should_serializeNoLivesAttemptType() throws Exception {
        GateEvaluation evaluation = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.LLM, false,
                UUID.randomUUID(), false);

        assertThat(mapper.writeValueAsString(evaluation)).contains("\"attempt_type\":\"LLM\"");
    }

    @Test
    @DisplayName("sin resolver los parámetros quedan en null explícito, no desaparecen")
    void gate_should_serializeNullChallengeParameters_when_notResolved() throws Exception {
        GateEvaluation evaluation = GateEvaluation.blocked(com.utn.tpi.roadmap.models.GateReason.NO_LIVES,
                UUID.randomUUID(), AttemptType.NORMAL, false);

        assertThat(mapper.writeValueAsString(evaluation)).contains("\"custom_parameters\":null");
    }

    @Test
    @DisplayName("el payload no incluye monedas, inventario, fechas ni comisiones de otros servicios")
    void customParameters_should_notOwnOtherServicesData() throws Exception {
        String json = mapper.writeValueAsString(new ChallengeParameters(3, 45, null, false));

        assertThat(json)
                .doesNotContain("coins", "inventory", "available_from", "available_until", "group",
                        "course_id", "student_id", "xp_final", "xp_total");
    }
}
