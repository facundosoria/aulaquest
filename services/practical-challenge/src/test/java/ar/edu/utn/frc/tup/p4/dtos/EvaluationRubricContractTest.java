package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Equivalent owned-wire contract coverage for every new rubric DTO. */
class EvaluationRubricContractTest {
    @Test
    void everyOwnedRecordMemberHasExplicitSnakeCaseAnnotation() throws Exception {
        for (Class<?> type : new Class<?>[]{EvaluationRubricRequest.class, EvaluationRubricResponse.class,
                EvaluationRubricResponse.Weights.class, EvaluationProfileLibraryRequest.class}) {
            for (var component : type.getRecordComponents()) {
                JsonProperty property = type.getDeclaredField(component.getName()).getAnnotation(JsonProperty.class);
                assertNotNull(property, component.getName());
                assertTrue(property.value().matches("[a-z]+(_[a-z]+)*"), property.value());
            }
        }
    }

    @Test
    void completeCustomRoundTripPreservesZerosAndExactReference() {
        var json = JsonMapper.builder().build();
        var request = new EvaluationRubricRequest("custom", "introductory", BigDecimal.ONE,
                Map.of("correctness", BigDecimal.valueOf(100), "performance", BigDecimal.ZERO,
                    "complexity", BigDecimal.ZERO, "style", BigDecimal.ZERO));
        assertEquals(request, json.readValue(json.writeValueAsString(request), EvaluationRubricRequest.class));
        var response = new EvaluationRubricResponse("custom", UUID.randomUUID(), "challenge-example", 3,
                "introductory", 1, ProgrammingLanguage.JAVA, 50.0, new EvaluationRubricResponse.Weights(100, 0, 0, 0),
                java.util.List.of("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL"),
                java.util.List.of("correctness", "performance", "complexity", "style"),
                java.util.List.of("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL", "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH",
                        "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS"), null, null, null);
        var tree = json.readTree(json.writeValueAsString(response));
        assertEquals(100, tree.get("weights").get("correctness").asInt());
        assertEquals(0, tree.get("weights").get("style").asInt());
        assertEquals(3, tree.get("profile_version").asInt());
        assertEquals(response.evaluationProfileId().toString(), tree.get("evaluation_profile_id").asText());
        assertEquals(Set.of("mode", "evaluation_profile_id", "profile_name", "profile_version", "preset_name",
                "preset_version", "language", "correctness_threshold", "correctness_minimum", "weights", "style_checks",
                "applicable_dimensions", "available_style_checks"),
                json.readValue(json.writeValueAsString(response), Map.class).keySet());
    }

    @Test
    void libraryProfilesTravelAsSnakeCaseAndStayOutOfOtherResponses() {
        var json = JsonMapper.builder().build();
        var save = json.readValue("{\"name\":\"Mine\",\"preset_name\":\"introductory\",\"preset_version\":1,"
                + "\"weights\":{\"correctness\":100,\"performance\":0,\"complexity\":0,\"style\":0},"
                + "\"style_checks\":[\"NAMING\"]}", EvaluationProfileLibraryRequest.class);
        assertEquals("Mine", save.name());
        assertEquals("introductory", save.presetName());
        assertEquals(java.util.List.of("NAMING"), save.styleChecks());
        var id = UUID.randomUUID();
        var select = json.readValue("{\"mode\":\"library\",\"library_profile_id\":\"" + id + "\"}",
                EvaluationRubricRequest.class);
        assertEquals(id, select.libraryProfileId());
        var response = new EvaluationRubricResponse("custom", id, "library-x", 1, "introductory", 1,
                ProgrammingLanguage.JAVA, 50.0, new EvaluationRubricResponse.Weights(100, 0, 0, 0),
                java.util.List.of(), java.util.List.of(), java.util.List.of(), null, null, "Mine");
        assertEquals("Mine", json.readTree(json.writeValueAsString(response)).get("library_name").asText());
        assertTrue(!json.readTree(json.writeValueAsString(new EvaluationRubricResponse("preset", id, "intro", 1,
                "intro", 1, ProgrammingLanguage.JAVA, 50.0, new EvaluationRubricResponse.Weights(100, 0, 0, 0),
                java.util.List.of(), java.util.List.of(), java.util.List.of(), null, null, null))).has("library_name"));
        assertThrows(Exception.class, () -> json.readValue("{\"name\":\"x\",\"presetName\":\"y\"}",
                EvaluationProfileLibraryRequest.class));
    }

    @Test
    void styleChecksTravelAsSnakeCaseAndAreOptionalInTheRequest() {
        var json = JsonMapper.builder().build();
        String body = "{\"mode\":\"custom\",\"preset_name\":\"introductory\",\"preset_version\":1,"
                + "\"weights\":{\"correctness\":100,\"performance\":0,\"complexity\":0,\"style\":0}";

        EvaluationRubricRequest withoutChecks = json.readValue(body + "}", EvaluationRubricRequest.class);
        EvaluationRubricRequest withChecks = json.readValue(body + ",\"style_checks\":[\"NAMING\"]}",
                EvaluationRubricRequest.class);

        assertEquals(null, withoutChecks.styleChecks());
        assertEquals(java.util.List.of("NAMING"), withChecks.styleChecks());
    }
}
