package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("HU39: validacion de marcadores e imagen")
class DragAndDropPayloadValidatorTest {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static ObjectNode payload() {
        return (ObjectNode) MAPPER.readTree("""
                {"image_url":"https://example.invalid/map.png","markers":["Capital"],
                 "zones":[{"id":"capital","shape":"point","x":100,"y":100}]}
                """);
    }

    private static ObjectNode criterion() {
        return (ObjectNode) MAPPER.readTree("""
                {"matches":[{"marker_index":0,"zone_id":"capital","shape":"point",
                             "x":100,"y":100,"tolerance":5}]}
                """);
    }

    private static PayloadValidator validator(final ItemType type) {
        return type == ItemType.DRAG_AND_DROP_IMAGE
                ? new DragAndDropImagePayloadValidator() : new DragAndDropMarkersPayloadValidator();
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"})
    @DisplayName("Acepta un alta con marcador, zona y criterio consistentes")
    void validate_shouldAccept_whenPointDataIsConsistent(final ItemType type) {
        assertThat(validator(type).validate(payload(), criterion())).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"})
    @DisplayName("TIP-05: cada marcador necesita exactamente un match")
    void rejectsUncoveredMarkers(final ItemType type) {
        ObjectNode payload = payload();
        payload.withArray("markers").add("Otro");
        assertThat(validator(type).validate(payload, criterion()))
                .contains(new PayloadViolation("criterion.matches", "item.criterion.drag_and_drop.incomplete_markers"));
    }

    static Stream<Arguments> malformedData() {
        return Stream.of(ItemType.DRAG_AND_DROP_MARKERS, ItemType.DRAG_AND_DROP_IMAGE)
                .flatMap(type -> Stream.of(
                        Arguments.of(type, "payload", "markers", "[]", "payload.markers",
                                "item.payload.drag_and_drop.markers_min_size"),
                        Arguments.of(type, "payload", "zones", "[]", "payload.zones",
                                "item.payload.drag_and_drop.zones_min_size"),
                        Arguments.of(type, "criterion", "matches", "[]", "criterion.matches",
                                "item.criterion.drag_and_drop.matches_min_size"),
                        Arguments.of(type, "zone", "id", "\"\"", "payload.zones",
                                "item.payload.drag_and_drop.zone_id_required"),
                        Arguments.of(type, "zone", "x", "-1", "payload.zones",
                                "item.payload.drag_and_drop.invalid_coordinates"),
                        Arguments.of(type, "zone", "y", "20001", "payload.zones",
                                "item.payload.drag_and_drop.invalid_coordinates"),
                        Arguments.of(type, "zone", "shape", "\"circle\"", "payload.zones",
                                "item.payload.drag_and_drop.zone_shape_not_supported"),
                        Arguments.of(type, "match", "marker_index", "1", "criterion.matches",
                                "item.criterion.drag_and_drop.unknown_marker_index"),
                        Arguments.of(type, "match", "zone_id", "\"unknown\"", "criterion.matches",
                                "item.criterion.drag_and_drop.unknown_zone_id"),
                        Arguments.of(type, "match", "x", "101", "criterion.matches",
                                "item.criterion.drag_and_drop.geometry_mismatch"),
                        Arguments.of(type, "match", "tolerance", "-1", "criterion.matches",
                                "item.criterion.drag_and_drop.tolerance_negative"),
                        Arguments.of(type, "match", "tolerance", "null", "criterion.matches",
                                "item.criterion.drag_and_drop.tolerance_negative")));
    }

    @ParameterizedTest(name = "{0}: {1}.{2} = {3}")
    @MethodSource("malformedData")
    @DisplayName("Rechaza datos mal armados e informa el campo y motivo")
    void validate_shouldReject_whenDataIsMalformed(final ItemType type, final String target,
            final String field, final String value, final String violationField, final String message) {
        ObjectNode payload = payload();
        ObjectNode criterion = criterion();
        ObjectNode node = switch (target) {
            case "payload" -> payload;
            case "criterion" -> criterion;
            case "zone" -> (ObjectNode) payload.path("zones").get(0);
            default -> (ObjectNode) criterion.path("matches").get(0);
        };
        node.set(field, MAPPER.readTree(value));

        assertThat(validator(type).validate(payload, criterion))
                .contains(new PayloadViolation(violationField, message));
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///etc/passwd", "ftp://example.com/map.png", "javascript:alert(1)",
            "data:image/png;base64,abc", "/map.png", "https://", "http://bad host/map.png", "//example.com/map.png"})
    @DisplayName("Rechaza esquemas y URLs no permitidos sin resolverlos")
    void validate_shouldReject_whenImageUrlIsInvalid(final String url) {
        ObjectNode payload = payload().put("image_url", url);

        assertThat(new DragAndDropImagePayloadValidator().validate(payload, criterion()))
                .contains(new PayloadViolation("payload.image_url", "item.payload.drag_and_drop_image.image_url_invalid"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "42", "\"\"", "\"   \""})
    @DisplayName("Exige una URL de imagen textual y no vacia")
    void validate_shouldReject_whenImageUrlIsMissing(final String value) {
        ObjectNode payload = payload();
        payload.set("image_url", MAPPER.readTree(value));

        assertThat(new DragAndDropImagePayloadValidator().validate(payload, criterion()))
                .contains(new PayloadViolation("payload.image_url", "item.payload.drag_and_drop_image.image_url_required"));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"})
    @DisplayName("Solo la variante sobre imagen admite zonas poligonales")
    void validate_shouldRestrictPolygons_whenVariantChanges(final ItemType type) {
        ObjectNode payload = payload();
        ObjectNode criterion = criterion();
        String points = "[{\"x\":10,\"y\":10},{\"x\":20,\"y\":10},{\"x\":20,\"y\":20}]";
        ObjectNode zone = (ObjectNode) payload.path("zones").get(0);
        ObjectNode match = (ObjectNode) criterion.path("matches").get(0);
        zone.put("shape", "polygon").set("points", MAPPER.readTree(points));
        match.put("shape", "polygon").set("points", MAPPER.readTree(points));

        var violations = validator(type).validate(payload, criterion);

        if (type == ItemType.DRAG_AND_DROP_IMAGE) {
            assertThat(violations).isEmpty();
        } else {
            assertThat(violations).contains(new PayloadViolation("payload.zones",
                    "item.payload.drag_and_drop.zone_shape_not_supported"));
        }
    }

    private static final String TWO_ZONES = """
            {"image_url":"https://example.invalid/map.png","markers":["A","B"],
             "zones":[{"id":"z1","shape":"point","x":10,"y":10},{"id":"z2","shape":"point","x":20,"y":20}]}
            """;

    /** Dos matches: el primero fijo (marcador 0 sobre z1); el segundo, el que cada test arma. */
    private static ObjectNode twoMatches(final int secondMarker, final String secondZone) {
        final int coordinate = "z1".equals(secondZone) ? 10 : 20;
        return (ObjectNode) MAPPER.readTree("""
                {"matches":[{"marker_index":0,"zone_id":"z1","shape":"point","x":10,"y":10,"tolerance":1},
                            {"marker_index":%d,"zone_id":"%s","shape":"point","x":%d,"y":%d,"tolerance":1}]}
                """.formatted(secondMarker, secondZone, coordinate, coordinate));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"})
    @DisplayName("HU107-CA1 · HU39: dos zonas con el mismo id se rechazan como duplicate_zone_id")
    void validate_shouldReject_whenZoneIdIsDuplicated(final ItemType type) {
        ObjectNode payload = (ObjectNode) MAPPER.readTree(TWO_ZONES);
        ((ObjectNode) payload.path("zones").get(1)).put("id", "z1");

        assertThat(validator(type).validate(payload, twoMatches(1, "z1")))
                .contains(new PayloadViolation("payload.zones", "item.payload.drag_and_drop.duplicate_zone_id"));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"})
    @DisplayName("HU107-CA1 · HU39: dos matches con el mismo marker_index se rechazan como duplicate_marker_index")
    void validate_shouldReject_whenMarkerIndexIsRepeated(final ItemType type) {
        assertThat(validator(type).validate(MAPPER.readTree(TWO_ZONES), twoMatches(0, "z2")))
                .containsExactly(new PayloadViolation("criterion.matches",
                        "item.criterion.drag_and_drop.duplicate_marker_index"));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"})
    @DisplayName("HU107-CA1 · HU39: dos matches contra la misma zona se rechazan como duplicate_zone_reference")
    void validate_shouldReject_whenZoneIsReferencedTwice(final ItemType type) {
        assertThat(validator(type).validate(MAPPER.readTree(TWO_ZONES), twoMatches(1, "z1")))
                .containsExactly(new PayloadViolation("criterion.matches",
                        "item.criterion.drag_and_drop.duplicate_zone_reference"));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"DRAG_AND_DROP_MARKERS", "DRAG_AND_DROP_IMAGE"})
    @DisplayName("HU107-CA1 · HU39: zonas y matches bien armados con dos marcadores se aceptan")
    void validate_shouldAccept_whenTwoMatchesAreConsistent(final ItemType type) {
        assertThat(validator(type).validate(MAPPER.readTree(TWO_ZONES), twoMatches(1, "z2"))).isEmpty();
    }

    static Stream<Arguments> branchCases() {
        return Stream.of(ItemType.DRAG_AND_DROP_MARKERS, ItemType.DRAG_AND_DROP_IMAGE)
                .flatMap(type -> Stream.of(
                        Arguments.of(type, "payload", "zones", "\"no-es-lista\"", "payload.zones",
                                "item.payload.drag_and_drop.zones_min_size"),
                        Arguments.of(type, "match", "marker_index", "\"a\"", "criterion.matches",
                                "item.criterion.drag_and_drop.unknown_marker_index"),
                        Arguments.of(type, "match", "marker_index", "-1", "criterion.matches",
                                "item.criterion.drag_and_drop.unknown_marker_index"),
                        Arguments.of(type, "match", "shape", "\"circle\"", "criterion.matches",
                                "item.criterion.drag_and_drop.geometry_mismatch"),
                        Arguments.of(type, "match", "x", "-1", "criterion.matches",
                                "item.criterion.drag_and_drop.geometry_mismatch")));
    }

    @ParameterizedTest(name = "{0}: {1}.{2} = {3}")
    @MethodSource("branchCases")
    @DisplayName("HU107-CA1 · HU39: zonas que no son lista, marker_index no entero o negativo y match de shape o coordenada invalidos")
    void validate_shouldReject_whenBranchInputsAreInvalid(final ItemType type, final String target,
            final String field, final String value, final String violationField, final String message) {
        final ObjectNode payload = payload();
        final ObjectNode criterion = criterion();
        final ObjectNode node = "payload".equals(target) ? payload : (ObjectNode) criterion.path("matches").get(0);
        node.set(field, MAPPER.readTree(value));

        assertThat(validator(type).validate(payload, criterion))
                .contains(new PayloadViolation(violationField, message));
    }
}
