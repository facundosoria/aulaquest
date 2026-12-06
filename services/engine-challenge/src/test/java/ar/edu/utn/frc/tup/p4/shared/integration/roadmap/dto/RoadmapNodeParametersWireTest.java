package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wire shape of the Roadmap eligibility response with the optional node parameters (#302).
 *
 * <p>The gate is a server-to-server contract: these names are what Roadmap publishes and
 * what the engine parses, so a rename on either side breaks here first.
 */
@DisplayName("Roadmap eligibility wire with custom_parameters")
class RoadmapNodeParametersWireTest {

    private final JsonMapper objectMapper = JsonMapper.builder().findAndAddModules().build();

    @Test
    void parsesCustomParametersWithTheirSnakeCaseNames() throws Exception {
        String body = """
                {
                  "eligible": true,
                  "reason": null,
                  "is_mandatory": true,
                  "attempt_type": "NORMAL",
                  "custom_parameters": {
                    "time_limit_minutes": 45,
                    "allowed_retries": 2,
                    "allowed_item_types": ["SHIELD", "BOOST_XP"],
                    "is_exam": true,
                    "difficulty": "hard"
                  }
                }""";

        RoadmapEligibilityResponse response = objectMapper.readValue(body, RoadmapEligibilityResponse.class);

        assertThat(response.eligible()).isTrue();
        assertThat(response.customParameters()).isNotNull();
        assertThat(response.customParameters().timeLimitMinutes()).isEqualTo(45);
        assertThat(response.customParameters().allowedRetries()).isEqualTo(2);
        assertThat(response.customParameters().allowedItemTypes()).containsExactly("SHIELD", "BOOST_XP");
        assertThat(response.customParameters().isExam()).isTrue();
        assertThat(response.customParameters().difficulty()).isEqualTo("hard");
    }

    @Test
    void parsesCustomDifficultyKeyFromGate() throws Exception {
        String body = """
                {
                  "eligible": true,
                  "custom_parameters": {
                    "difficulty": "expert"
                  }
                }""";

        RoadmapEligibilityResponse response = objectMapper.readValue(body, RoadmapEligibilityResponse.class);

        assertThat(response.customParameters()).isNotNull();
        assertThat(response.customParameters().difficulty()).isEqualTo("expert");
    }

    @Test
    void keepsAnAbsentOrEmptyCustomParametersBlockMeaningNoOverride() throws Exception {
        RoadmapEligibilityResponse absent = objectMapper.readValue(
                "{\"eligible\": true, \"reason\": null}", RoadmapEligibilityResponse.class);
        assertThat(absent.customParameters()).isNull();

        RoadmapEligibilityResponse emptyList = objectMapper.readValue(
                "{\"eligible\": true, \"custom_parameters\": {\"allowed_item_types\": []}}",
                RoadmapEligibilityResponse.class);
        assertThat(emptyList.customParameters()).isNotNull();
        assertThat(emptyList.customParameters().allowedItemTypes()).isEqualTo(List.of());
        assertThat(emptyList.customParameters().timeLimitMinutes()).isNull();
        assertThat(emptyList.customParameters().isExam()).isNull();
    }

    @Test
    void ignoresUnknownFieldsTheGateMayAddLater() throws Exception {
        RoadmapEligibilityResponse response = objectMapper.readValue(
                "{\"eligible\": true, \"custom_parameters\": {\"future_knob\": 1, \"is_exam\": false}}",
                RoadmapEligibilityResponse.class);

        assertThat(response.customParameters()).isNotNull();
        assertThat(response.customParameters().isExam()).isFalse();
    }
}
