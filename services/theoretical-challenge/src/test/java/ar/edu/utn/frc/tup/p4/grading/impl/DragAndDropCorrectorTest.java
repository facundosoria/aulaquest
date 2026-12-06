package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("HU39: correccion por coordenadas y tolerancias")
class DragAndDropCorrectorTest {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String POINT = """
            {"matches":[{"marker_index":0,"shape":"point","x":100,"y":100,"tolerance":5}]}
            """;

    static Stream<Arguments> pointCases() {
        return Stream.of(new DragAndDropMarkersCorrector(), new DragAndDropImageCorrector())
                .flatMap(corrector -> Stream.of(
                        Arguments.of(corrector, 100, 100, "1"),
                        Arguments.of(corrector, 102, 102, "1"),
                        Arguments.of(corrector, 103, 104, "1"),
                        Arguments.of(corrector, 103, 104.001, "0"),
                        Arguments.of(corrector, 104, 104, "0"),
                        Arguments.of(corrector, 95, 100, "1"),
                        Arguments.of(corrector, 94.999, 100, "0")));
    }

    private static JsonNode drop(final double x, final double y) {
        var response = MAPPER.createObjectNode();
        response.putArray("drops").addObject().put("marker_index", 0).put("x", x).put("y", y);
        return response;
    }

    @ParameterizedTest
    @MethodSource("pointCases")
    @DisplayName("Marcadores e imagen usan distancia euclidea con limite inclusivo")
    void score_shouldRespectTolerance_whenPointIsNearBoundary(final Corrector corrector,
            final double x, final double y, final String expected) {
        assertThat(corrector.score(MAPPER.readTree(POINT), drop(x, y))).isEqualByComparingTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"15,15,1", "10,15,1", "8,15,1", "7.999,15,0", "20,22,1", "22.001,20,0", "8,8,0"})
    @DisplayName("Imagen acepta interior, borde y margen del poligono, pero no su exterior lejano")
    void score_shouldRespectPolygonTolerance_whenDropIsNearEdge(final double x, final double y,
            final String expected) {
        JsonNode criterion = MAPPER.readTree("""
                {"matches":[{"marker_index":0,"shape":"polygon","tolerance":2,"points":[
                  {"x":10,"y":10},{"x":20,"y":10},{"x":20,"y":20},{"x":10,"y":20}]}]}
                """);

        assertThat(new DragAndDropImageCorrector().score(criterion, drop(x, y))).isEqualByComparingTo(expected);
    }

    static Stream<Arguments> responseCases() {
        return Stream.of(new DragAndDropMarkersCorrector(), new DragAndDropImageCorrector())
                .flatMap(corrector -> Stream.of(
                        Arguments.of(corrector, "null", "0"),
                        Arguments.of(corrector, "{}", "0"),
                        Arguments.of(corrector, "{\"drops\":[]}", "0"),
                        Arguments.of(corrector, "{\"drops\":[{\"marker_index\":0,\"x\":100,\"y\":100}]}", "0"),
                        Arguments.of(corrector, """
                                {"drops":[{"marker_index":0,"x":100,"y":100},
                                  {"marker_index":1,"x":200,"y":200},{"marker_index":2,"x":0,"y":0}]}
                                """, "0"),
                        Arguments.of(corrector, """
                                {"drops":[{"marker_index":1,"x":200,"y":200},
                                  {"marker_index":0,"x":100,"y":100}]}
                                """, "1"),
                        Arguments.of(corrector, """
                                {"drops":[{"marker_index":0,"x":100,"y":100},
                                  {"marker_index":1,"x":100,"y":100}]}
                                """, "0.5"),
                        Arguments.of(corrector, """
                                {"drops":[{"marker_index":0,"x":"100","y":100},
                                  {"marker_index":1,"x":200,"y":200}]}
                                """, "0.5")));
    }

    @ParameterizedTest
    @MethodSource("responseCases")
    @DisplayName("Rechaza cantidades distintas y calcula puntaje parcial por identidad del marcador")
    void score_shouldValidateCountAndScoreByMarker_whenResponsesVary(final Corrector corrector,
            final String response, final String expected) {
        JsonNode criterion = MAPPER.readTree("""
                {"matches":[{"marker_index":0,"shape":"point","x":100,"y":100,"tolerance":0},
                            {"marker_index":1,"shape":"point","x":200,"y":200,"tolerance":0}]}
                """);

        assertThat(corrector.score(criterion, MAPPER.readTree(response))).isEqualByComparingTo(expected);
    }
}
