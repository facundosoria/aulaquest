package com.utn.tpi.roadmap.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HU-14, T-14.1: el vocabulario de progreso deriva del gate sin desviarse. */
class NodeBlockReasonTest {

    @ParameterizedTest
    @EnumSource(GateReason.class)
    @DisplayName("cada motivo del gate tiene su equivalente en progreso, con el mismo nombre y valor JSON")
    void from_should_mapEveryGateReasonToTheSameWireValue(GateReason reason) {
        NodeBlockReason mapped = NodeBlockReason.from(reason);

        assertEquals(reason.name(), mapped.name());
        assertEquals(reason.value(), mapped.value());
    }

    @Test
    @DisplayName("el único motivo propio de progreso es node_unavailable")
    void nodeBlockReason_should_addOnlyNodeUnavailableOnTopOfTheGate() {
        List<String> gateNames = Arrays.stream(GateReason.values()).map(Enum::name).toList();

        List<String> extra = Arrays.stream(NodeBlockReason.values()).map(Enum::name)
                .filter(name -> !gateNames.contains(name)).toList();

        assertEquals(List.of("NODE_UNAVAILABLE"), extra);
        assertEquals("node_unavailable", NodeBlockReason.NODE_UNAVAILABLE.value());
    }

    @Test
    @DisplayName("los valores JSON son snake_case y no se repiten")
    void value_should_beUniqueSnakeCase() {
        List<String> values = Arrays.stream(NodeBlockReason.values()).map(NodeBlockReason::value).toList();

        assertEquals(values.size(), values.stream().distinct().count());
        assertTrue(values.stream().allMatch(value -> value.matches("[a-z]+(_[a-z]+)*")));
    }
}
