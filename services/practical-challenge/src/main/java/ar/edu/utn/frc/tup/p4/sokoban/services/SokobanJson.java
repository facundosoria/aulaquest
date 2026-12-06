package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.sokoban.domain.Cell;
import ar.edu.utn.frc.tup.p4.sokoban.domain.GateCheck;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Reads and writes the JSON columns of the Sokoban tables. These values are persisted data, not wire contract, so
 * they keep the shape described by the data model: {@code {row, col}} cells and {@code {pattern, missingMessage}}
 * checks.
 */
@SuppressWarnings("PMD.CommentSize")
final class SokobanJson {

    /** Shared mapper; the persisted shapes are plain records and need no customization. */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private SokobanJson() {
    }

    static String write(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    static List<Cell> cells(String json) {
        return MAPPER.readValue(json, new TypeReference<>() { });
    }

    static List<GateCheck> checks(String json) {
        return MAPPER.readValue(json, new TypeReference<>() { });
    }

    static Set<UUID> gateIds(String json) {
        List<UUID> ids = MAPPER.readValue(json, new TypeReference<>() { });
        return new LinkedHashSet<>(ids);
    }

    static Map<String, Integer> counts(String json) {
        Map<String, Integer> read = MAPPER.readValue(json, new TypeReference<>() { });
        return new TreeMap<>(read);
    }
}
