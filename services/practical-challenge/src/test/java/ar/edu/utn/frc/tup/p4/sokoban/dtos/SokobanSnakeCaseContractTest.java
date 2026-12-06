package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the wire naming of the Sokoban DTOs: every owned key is snake_case, with no camelCase sibling.
 */
class SokobanSnakeCaseContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static void assertSnakeCaseKeys(JsonNode node) {
        if (node.isObject()) {
            node.propertyNames().forEach(name -> {
                assertTrue(name.matches("[a-z][a-z0-9]*(_[a-z0-9]+)*"), "not snake_case: " + name);
                assertSnakeCaseKeys(node.get(name));
            });
        } else if (node.isArray()) {
            StreamSupport.stream(node.spliterator(), false).forEach(SokobanSnakeCaseContractTest::assertSnakeCaseKeys);
        }
    }

    private static JsonNode tree(Object value) {
        return MAPPER.valueToTree(value);
    }

    @Test
    void levelResponsesUseSnakeCase() {
        CellDto cell = new CellDto(1, 2);
        GateResponse gate = new GateResponse(UUID.randomUUID(), 1, 2, "Maps", "desc",
                List.of(new GateCheckDto("p", "m")));
        JsonNode full = tree(new SokobanLevelResponse(UUID.randomUUID(), "c", 6, 5, List.of(cell), cell, cell, cell,
                List.of(gate), Instant.EPOCH));

        assertSnakeCaseKeys(full);
        assertTrue(full.has("grid_width") && full.has("player_start") && full.has("updated_at"));
        assertTrue(full.get("gates").get(0).get("checks").get(0).has("missing_message"));
    }

    @Test
    void publicLevelHasNoPatternNorMessage() {
        CellDto cell = new CellDto(1, 2);
        JsonNode view = tree(new PublicLevelResponse("c", 6, 5, List.of(), cell, cell, cell,
                List.of(new PublicGateResponse(UUID.randomUUID(), 1, 2, "Maps", "desc"))));

        assertSnakeCaseKeys(view);
        assertFalse(view.toString().contains("missing_message"));
        assertFalse(view.toString().contains("pattern"));
        assertFalse(view.toString().contains("checks"));
    }

    @Test
    void attemptResponsesUseSnakeCaseAndOmitAbsentParts() {
        CellDto cell = new CellDto(0, 0);
        AttemptStateResponse state = new AttemptStateResponse("c", cell, "down", cell, List.of(), 0, 2, false, 0,
                Instant.EPOCH, null, null);
        JsonNode quiet = tree(state);
        JsonNode blocked = tree(state.blockedBy(new BlockedGateResponse(UUID.randomUUID(), "Maps", "desc")));
        JsonNode failed = tree(new GateAttemptResponse(false, List.of("Call put"), null));

        assertSnakeCaseKeys(quiet);
        assertSnakeCaseKeys(blocked);
        assertFalse(quiet.has("blocked_by_gate") || quiet.has("completed_at"));
        assertTrue(blocked.has("blocked_by_gate"));
        assertEquals(List.of("passed", "failed_checks"), failed.propertyNames().stream().toList());
    }

    @Test
    void requestsReadSnakeCaseKeys() {
        SokobanLevelRequest level = MAPPER.readValue("""
                {"grid_width":6,"grid_height":5,"walls":[],"player_start":{"row":1,"col":1},
                 "box_start":{"row":1,"col":3},"goal":{"row":1,"col":5},
                 "gates":[{"row":1,"col":2,"topic":"t","description":"d",
                           "checks":[{"pattern":"p","missing_message":"m"}]}]}
                """, SokobanLevelRequest.class);

        assertEquals(6, level.gridWidth());
        assertEquals("m", level.gates().get(0).checks().get(0).missingMessage());
    }
}
