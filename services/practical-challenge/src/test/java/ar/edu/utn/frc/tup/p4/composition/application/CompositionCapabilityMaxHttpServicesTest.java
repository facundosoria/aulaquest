package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CompositionCapabilityMaxHttpServicesTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode capabilities(CompositionLimits limits) throws Exception {
        CompositionCapabilitiesResponse response =
                new CompositionCapabilityService(definition -> Optional.empty(), limits).capabilities();
        return JSON.readTree(JSON.writeValueAsString(response));
    }

    @Test
    void publishesTheConfiguredHttpServicesLimitNextToTheComponentBudget() throws Exception {
        JsonNode json = capabilities(new CompositionLimits(6, 2, 4));

        assertThat(json.get("max_http_services").asInt()).isEqualTo(2);
        assertThat(json.get("max_components").asInt()).isEqualTo(6);
    }

    @Test
    void reflectsANonDefaultLimit() throws Exception {
        JsonNode json = capabilities(new CompositionLimits(8, 5, 4));

        assertThat(json.get("max_http_services").asInt()).isEqualTo(5);
        assertThat(json.get("max_components").asInt()).isEqualTo(8);
    }
}
