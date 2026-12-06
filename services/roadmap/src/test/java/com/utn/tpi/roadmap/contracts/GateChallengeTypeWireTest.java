package com.utn.tpi.roadmap.contracts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.ChallengeType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Additive gate contract (#377): {@code challenge_type} travels in snake_case, is informational
 * only and survives every copy method (skill {@code snake-case-wire-java}).
 */
class GateChallengeTypeWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private final UUID cohort = UUID.randomUUID();

    @Test
    @DisplayName("an exam exposes the modality of its challenge on the wire")
    void gate_should_serializeChallengeType() {
        GateEvaluation evaluation = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.EXAM, true, cohort, true)
                .withChallengeType(ChallengeType.THEORETICAL);

        JsonNode json = mapper.valueToTree(evaluation);

        assertThat(json.get("challenge_type").asText()).isEqualTo("THEORETICAL");
        assertThat(json.get("attempt_type").asText()).isEqualTo("EXAM");
        assertThat(json.has("challengeType")).isFalse();
    }

    @Test
    @DisplayName("an unknown modality serializes challenge_type as an explicit null")
    void gate_should_serializeNull_when_modalityIsUnknown() {
        JsonNode json = mapper.valueToTree(GateEvaluation.allowed(UUID.randomUUID(), AttemptType.NORMAL, true,
                cohort, false));

        assertThat(json.has("challenge_type")).isTrue();
        assertThat(json.get("challenge_type").isNull()).isTrue();
    }

    @Test
    @DisplayName("every copy keeps challenge_type and the decision")
    void copies_should_keepChallengeType() {
        GateEvaluation allowed = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.EXAM, true, cohort, true)
                .withChallengeType(ChallengeType.PRACTICAL);
        GateEvaluation blocked = GateEvaluation.blocked(GateReason.PREREQUISITE_PENDING, UUID.randomUUID(),
                AttemptType.EXAM, true, cohort, true).withChallengeType(ChallengeType.PRACTICAL);

        for (GateEvaluation base : List.of(allowed, blocked)) {
            GateEvaluation copy = base.withChallengeParameters(new ChallengeParameters(3, 45, null, true))
                    .withAiRoles(List.of("TUTOR")).withAiAllowed(true)
                    .withChallengeId(UUID.randomUUID()).withCourseSectionId(UUID.randomUUID());
            assertThat(copy.challengeType()).isEqualTo(ChallengeType.PRACTICAL);
            assertThat(copy.eligible()).isEqualTo(base.eligible());
            assertThat(copy.reason()).isEqualTo(base.reason());
        }
    }

    @Test
    @DisplayName("the modality comes from the challenge node types only")
    void challengeType_should_mapOnlyChallengeNodeTypes() {
        assertThat(ChallengeType.of(NodeType.THEORETICAL_CHALLENGE)).isEqualTo(ChallengeType.THEORETICAL);
        assertThat(ChallengeType.of(NodeType.PRACTICAL_CHALLENGE)).isEqualTo(ChallengeType.PRACTICAL);
        assertThat(ChallengeType.of(NodeType.EXAM)).isNull();
        assertThat(ChallengeType.of(NodeType.CONTENT)).isNull();
        assertThat(ChallengeType.of(null)).isNull();
    }
}
