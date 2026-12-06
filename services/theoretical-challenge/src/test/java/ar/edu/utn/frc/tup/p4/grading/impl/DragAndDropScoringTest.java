package ar.edu.utn.frc.tup.p4.grading.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU39: direct tests of the shared drag-and-drop scoring, focused on the malformed-response paths
 * (wrong drop count, duplicated markers, non numeric coordinates) that must score 0 instead of
 * pairing indexes by chance or throwing.
 */
@DisplayName("DragAndDropScoring: malformed responses and partial credit")
class DragAndDropScoringTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final JsonNode TWO_POINTS = json("""
            {"matches":[
              {"marker_index":0,"shape":"point","x":10,"y":10,"tolerance":2},
              {"marker_index":1,"shape":"point","x":50,"y":50,"tolerance":2}]}
            """);

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    @Test
    @DisplayName("both markers inside their zone score 1")
    void score_allHits_isOne() {
        final JsonNode response = json("""
                {"drops":[{"marker_index":1,"x":50,"y":51},{"marker_index":0,"x":10,"y":10}]}
                """);

        assertThat(DragAndDropScoring.score(TWO_POINTS, response)).isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("one of two markers inside its zone scores 0.5 (drops are matched by marker_index, not by position)")
    void score_partialHit_isFraction() {
        final JsonNode response = json("""
                {"drops":[{"marker_index":1,"x":10,"y":10},{"marker_index":0,"x":10,"y":10}]}
                """);

        assertThat(DragAndDropScoring.score(TWO_POINTS, response)).isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("a response with fewer or more drops than zones is not graded")
    void score_wrongDropCount_isZero() {
        final JsonNode fewer = json("{\"drops\":[{\"marker_index\":0,\"x\":10,\"y\":10}]}");
        final JsonNode more = json("""
                {"drops":[{"marker_index":0,"x":10,"y":10},{"marker_index":1,"x":50,"y":50},
                          {"marker_index":2,"x":1,"y":1}]}
                """);

        assertThat(DragAndDropScoring.score(TWO_POINTS, fewer)).isEqualByComparingTo("0");
        assertThat(DragAndDropScoring.score(TWO_POINTS, more)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a repeated marker_index keeps the first drop, so the second marker stays unanswered")
    void score_duplicatedMarker_keepsFirstDrop() {
        final JsonNode response = json("""
                {"drops":[{"marker_index":0,"x":10,"y":10},{"marker_index":0,"x":50,"y":50}]}
                """);

        assertThat(DragAndDropScoring.score(TWO_POINTS, response)).isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("non numeric coordinates or a missing marker_index count as a miss, never as an error")
    void score_malformedDrop_isAMiss() {
        final JsonNode response = json("""
                {"drops":[{"marker_index":0,"x":"10","y":10},{"x":50,"y":50}]}
                """);

        assertThat(DragAndDropScoring.score(TWO_POINTS, response)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("null, non-object responses and criteria without matches score 0")
    void score_invalidShapes_areZero() {
        assertThat(DragAndDropScoring.score(TWO_POINTS, null)).isEqualByComparingTo("0");
        assertThat(DragAndDropScoring.score(TWO_POINTS, json("[]"))).isEqualByComparingTo("0");
        assertThat(DragAndDropScoring.score(TWO_POINTS, json("{\"drops\":\"x\"}"))).isEqualByComparingTo("0");
        assertThat(DragAndDropScoring.score(json("{}"), json("{\"drops\":[]}"))).isEqualByComparingTo("0");
        assertThat(DragAndDropScoring.score(json("{\"matches\":[]}"), json("{\"drops\":[]}")))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a polygon zone accepts a drop inside it even with zero tolerance")
    void score_polygonInside_isHit() {
        final JsonNode criterion = json("""
                {"matches":[{"marker_index":0,"shape":"polygon","tolerance":0,
                  "points":[{"x":0,"y":0},{"x":100,"y":0},{"x":100,"y":100},{"x":0,"y":100}]}]}
                """);

        assertThat(DragAndDropScoring.score(criterion, json("{\"drops\":[{\"marker_index\":0,\"x\":50,\"y\":50}]}")))
                .isEqualByComparingTo("1");
        assertThat(DragAndDropScoring.score(criterion, json("{\"drops\":[{\"marker_index\":0,\"x\":101,\"y\":50}]}")))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("the fraction keeps precision for thirds before the caller rounds the points")
    void score_thirds_keepsPrecision() {
        final JsonNode criterion = json("""
                {"matches":[
                  {"marker_index":0,"shape":"point","x":1,"y":1,"tolerance":0},
                  {"marker_index":1,"shape":"point","x":2,"y":2,"tolerance":0},
                  {"marker_index":2,"shape":"point","x":3,"y":3,"tolerance":0}]}
                """);
        final JsonNode response = json("""
                {"drops":[{"marker_index":0,"x":1,"y":1},{"marker_index":1,"x":9,"y":9},
                          {"marker_index":2,"x":9,"y":9}]}
                """);

        assertThat(DragAndDropScoring.score(criterion, response).doubleValue()).isCloseTo(1.0 / 3, org.assertj.core.data.Offset.offset(1e-12));
    }
}
