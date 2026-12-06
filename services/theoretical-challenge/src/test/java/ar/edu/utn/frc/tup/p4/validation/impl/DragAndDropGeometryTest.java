package ar.edu.utn.frc.tup.p4.validation.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** HU39 / HU107-CA1: geometria pura de arrastrar y soltar (coordenadas, poligonos, igualdad y tolerancia). */
class DragAndDropGeometryTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String TRIANGLE = "{\"shape\":\"polygon\",\"points\":"
            + "[{\"x\":0,\"y\":0},{\"x\":10,\"y\":0},{\"x\":0,\"y\":10}]}";

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "20000", "150.5"})
    @DisplayName("HU107-CA1 · HU39: las coordenadas dentro de [0, 20000] son validas")
    void coordinatesInsideTheCanvasAreValid(final String value) {
        assertThat(DragAndDropGeometry.isValidCoordinate(json(value))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.1", "20000.1", "\"10\"", "null", "true"})
    @DisplayName("HU107-CA1 · HU39: fuera de rango o no numericas, las coordenadas son invalidas")
    void coordinatesOutsideTheCanvasOrNonNumericAreInvalid(final String value) {
        assertThat(DragAndDropGeometry.isValidCoordinate(json(value))).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU39: un punto necesita x e y validas")
    void aPointNeedsBothCoordinates() {
        assertThat(DragAndDropGeometry.isValidPointShape(json("{\"x\":1,\"y\":2}"))).isTrue();
        assertThat(DragAndDropGeometry.isValidPointShape(json("{\"x\":1}"))).isFalse();
        assertThat(DragAndDropGeometry.isValidPointShape(json("{\"x\":1,\"y\":-2}"))).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU39: un triangulo con vertices validos es un poligono valido")
    void aTriangleIsAValidPolygon() {
        assertThat(DragAndDropGeometry.isValidPolygonShape(json(TRIANGLE))).isTrue();
    }

    @Test
    @DisplayName("HU107-CA1 · HU39: un poligono con menos de 3 puntos o sin array de points es invalido")
    void aPolygonNeedsAtLeastThreePoints() {
        assertThat(DragAndDropGeometry.isValidPolygonShape(
                json("{\"points\":[{\"x\":0,\"y\":0},{\"x\":1,\"y\":1}]}"))).isFalse();
        assertThat(DragAndDropGeometry.isValidPolygonShape(json("{\"points\":\"0,0 1,1 2,2\"}"))).isFalse();
        assertThat(DragAndDropGeometry.isValidPolygonShape(json("{}"))).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU39: un vertice que no es objeto o tiene coordenadas invalidas invalida el poligono")
    void aBadVertexInvalidatesThePolygon() {
        assertThat(DragAndDropGeometry.isValidPolygonShape(
                json("{\"points\":[{\"x\":0,\"y\":0},{\"x\":1,\"y\":1},[2,2]]}"))).isFalse();
        assertThat(DragAndDropGeometry.isValidPolygonShape(
                json("{\"points\":[{\"x\":0,\"y\":0},{\"x\":1,\"y\":1},{\"x\":99999,\"y\":2}]}"))).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU39: dos puntos son la misma geometria solo si coinciden shape, x e y")
    void samePointGeometry() {
        final JsonNode point = json("{\"shape\":\"point\",\"x\":5,\"y\":6}");

        assertThat(DragAndDropGeometry.sameGeometry(point, json("{\"shape\":\"point\",\"x\":5,\"y\":6}"))).isTrue();
        assertThat(DragAndDropGeometry.sameGeometry(point, json("{\"shape\":\"point\",\"x\":5,\"y\":7}"))).isFalse();
        assertThat(DragAndDropGeometry.sameGeometry(point, json("{\"shape\":\"point\",\"x\":4,\"y\":6}"))).isFalse();
        assertThat(DragAndDropGeometry.sameGeometry(point, json(TRIANGLE))).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU39: dos poligonos son iguales solo con los mismos vertices en el mismo orden")
    void samePolygonGeometry() {
        final JsonNode triangle = json(TRIANGLE);

        assertThat(DragAndDropGeometry.sameGeometry(triangle, json(TRIANGLE))).isTrue();
        assertThat(DragAndDropGeometry.sameGeometry(triangle, json("{\"shape\":\"polygon\",\"points\":"
                + "[{\"x\":0,\"y\":0},{\"x\":10,\"y\":0},{\"x\":0,\"y\":10},{\"x\":5,\"y\":5}]}"))).isFalse();
        assertThat(DragAndDropGeometry.sameGeometry(triangle, json("{\"shape\":\"polygon\",\"points\":"
                + "[{\"x\":0,\"y\":0},{\"x\":10,\"y\":0},{\"x\":1,\"y\":10}]}"))).isFalse();
        assertThat(DragAndDropGeometry.sameGeometry(triangle, json("{\"shape\":\"polygon\",\"points\":\"x\"}"))).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU39: una forma desconocida nunca es igual a si misma")
    void anUnknownShapeIsNeverTheSameGeometry() {
        final JsonNode circle = json("{\"shape\":\"circle\",\"x\":1,\"y\":1}");

        assertThat(DragAndDropGeometry.sameGeometry(circle, circle)).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU41: un punto acepta la entrega a distancia euclidea menor o igual a la tolerancia")
    void aPointMatchUsesEuclideanDistance() {
        final JsonNode match = json("{\"shape\":\"point\",\"x\":0,\"y\":0,\"tolerance\":5}");

        assertThat(DragAndDropGeometry.isWithinTolerance(match, 3, 4)).isTrue();
        assertThat(DragAndDropGeometry.isWithinTolerance(match, 3, 4.1)).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU41: un poligono acepta lo de adentro y lo que queda a tolerancia del borde")
    void aPolygonMatchAcceptsInsideAndNearTheEdge() {
        final JsonNode match = json("{\"shape\":\"polygon\",\"tolerance\":2,\"points\":"
                + "[{\"x\":0,\"y\":0},{\"x\":10,\"y\":0},{\"x\":0,\"y\":10}]}");

        assertThat(DragAndDropGeometry.isWithinTolerance(match, 2, 2)).isTrue();
        assertThat(DragAndDropGeometry.isWithinTolerance(match, 5, -2)).isTrue();
        assertThat(DragAndDropGeometry.isWithinTolerance(match, 5, -2.1)).isFalse();
        assertThat(DragAndDropGeometry.isWithinTolerance(match, 9, 9)).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU41: una arista de largo cero no rompe la distancia al borde (no da NaN)")
    void aDegenerateEdgeStillMeasuresTheDistance() {
        final JsonNode match = json("{\"shape\":\"polygon\",\"tolerance\":2,\"points\":"
                + "[{\"x\":0,\"y\":0},{\"x\":0,\"y\":0},{\"x\":10,\"y\":0}]}");

        assertThat(DragAndDropGeometry.isWithinTolerance(match, 5, 2)).isTrue();
        assertThat(DragAndDropGeometry.isWithinTolerance(match, 5, 2.5)).isFalse();
    }
}
