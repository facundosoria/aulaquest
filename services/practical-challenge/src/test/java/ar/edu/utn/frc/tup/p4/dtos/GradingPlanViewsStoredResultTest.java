package ar.edu.utn.frc.tup.p4.dtos;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Stored grading results written before the pending state existed must still be readable. */
class GradingPlanViewsStoredResultTest {

    /** Same configuration as the mapper that reads the stored results. */
    private static final JsonMapper JSON = JsonMapper.builder().enable(
            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
            DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private static String stored(String itemExtra, String resultExtra) {
        return "{\"plan_version_id\":\"8e359545-260c-44f7-a281-7f21b57e3fdc\",\"automatic_grade\":80,"
                + "\"suggested_pass\":true,\"failed_minimum_item_ids\":[],\"items\":[{\"item_id\":\"a\","
                + "\"source\":\"DETERMINISTIC\",\"weight\":100,\"not_applicable\":false,\"priority\":1,\"score\":80,"
                + "\"contribution\":80" + itemExtra + "}]" + resultExtra + "}";
    }

    @Test
    void aStoredItemWithoutAiPendingIsNotPending() throws Exception {
        var result = JSON.readValue(stored("", ""), GradingPlanViews.Result.class);
        assertThat(result.items().get(0).aiPending()).isFalse();
        assertThat(result.provisional()).isFalse();
    }

    @Test
    void aStoredItemWithNullAiPendingIsNotPending() throws Exception {
        var result = JSON.readValue(stored(",\"ai_pending\":null", ",\"provisional\":null"),
                GradingPlanViews.Result.class);
        assertThat(result.items().get(0).aiPending()).isFalse();
        assertThat(result.provisional()).isFalse();
    }

    @Test
    void aStoredPendingItemStaysPending() throws Exception {
        var result = JSON.readValue(stored(",\"ai_pending\":true", ",\"provisional\":true"),
                GradingPlanViews.Result.class);
        assertThat(result.items().get(0).aiPending()).isTrue();
        assertThat(result.provisional()).isTrue();
    }

    @Test
    void theWireFormatKeepsEmittingBooleans() throws Exception {
        var result = JSON.readValue(stored(",\"ai_pending\":null", ""), GradingPlanViews.Result.class);
        var tree = JSON.readTree(JSON.writeValueAsString(result));
        assertThat(tree.get("provisional").isBoolean()).isTrue();
        assertThat(tree.get("items").get(0).get("ai_pending").isBoolean()).isTrue();
        assertThat(tree.get("items").get(0).get("ai_pending").asBoolean()).isFalse();
    }
}
