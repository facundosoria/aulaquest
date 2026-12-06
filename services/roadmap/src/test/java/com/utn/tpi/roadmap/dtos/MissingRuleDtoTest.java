package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.ProgressDtos.MissingRule;
import com.utn.tpi.roadmap.dtos.ProgressDtos.MissingSubsection;
import com.utn.tpi.roadmap.dtos.ProgressDtos.NodeProgressView;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.NodeStatus;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** T-59.5: el faltante de una regla viaja en el avance con el mismo árbol y en snake_case. */
class MissingRuleDtoTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private final UUID a = UUID.randomUUID();

    private final UUID b = UUID.randomUUID();

    private final UUID c = UUID.randomUUID();

    @Test
    @DisplayName("sin faltante no hay DTO")
    void from_should_returnNull_when_thereIsNoGap() {
        assertNull(MissingRule.from(null));
    }

    @Test
    @DisplayName("el DTO conserva el operador, el XP, los elementos y los grupos hijos")
    void from_should_keepTheShapeOfTheGap() {
        RuleGap gap = new RuleGap(PrerequisiteMode.AND, 200L, List.of(a),
                List.of(new RuleGap(PrerequisiteMode.OR, 0L, List.of(b, c), List.of())));

        MissingRule dto = MissingRule.from(gap);

        assertEquals(PrerequisiteMode.AND, dto.op());
        assertEquals(200L, dto.missingXp());
        assertEquals(List.of(a), dto.missingElements());
        assertEquals(1, dto.missingGroups().size());
        assertEquals(PrerequisiteMode.OR, dto.missingGroups().getFirst().op());
        assertEquals(List.of(b, c), dto.missingGroups().getFirst().missingElements());
        assertTrue(dto.missingGroups().getFirst().missingGroups().isEmpty());
    }

    @Test
    @DisplayName("el faltante se serializa en snake_case, también en los grupos hijos")
    void missing_should_serializeInSnakeCase() throws Exception {
        RuleGap gap = new RuleGap(PrerequisiteMode.AND, 0L, List.of(),
                List.of(new RuleGap(PrerequisiteMode.OR, 30L, List.of(b), List.of())));

        JsonNode json = mapper.valueToTree(MissingRule.from(gap));

        assertEquals("AND", json.get("op").asText());
        assertEquals(0, json.get("missing_xp").asInt());
        assertTrue(json.get("missing_elements").isEmpty());
        JsonNode child = json.get("missing_groups").get(0);
        assertEquals("OR", child.get("op").asText());
        assertEquals(30, child.get("missing_xp").asInt());
        assertEquals(b.toString(), child.get("missing_elements").get(0).asText());
        assertFalse(json.has("missingXp"));
    }

    @Test
    @DisplayName("la vista del nodo solo trae missing y unit_missing cuando existen")
    void nodeView_should_omitTheMissingFieldsWhenTheyAreNull() {
        JsonNode enabled = mapper.valueToTree(new NodeProgressView(a, NodeStatus.ENABLED, null));
        JsonNode other = mapper.valueToTree(new NodeProgressView(a, NodeStatus.LOCKED, NodeBlockReason.NO_LIVES));
        assertTrue(enabled.get("completion_countable").asBoolean());

        assertFalse(enabled.has("missing"));
        assertFalse(enabled.has("unit_missing"));
        assertTrue(enabled.has("block_reason"), "block_reason sigue viajando aunque sea null");
        assertFalse(other.has("missing"));
        assertEquals("no_lives", other.get("block_reason").asText());
    }

    @Test
    @DisplayName("la vista distingue la regla del nodo de la de su unidad")
    void nodeView_should_tellTheNodeRuleFromTheUnitRule() {
        MissingRule rule = new MissingRule(PrerequisiteMode.OR, 0L, List.of(b, c), List.of());

        JsonNode node = mapper.valueToTree(
                new NodeProgressView(a, NodeStatus.LOCKED, NodeBlockReason.PREREQUISITE_PENDING, true, rule, null));
        JsonNode unit = mapper.valueToTree(
                new NodeProgressView(a, NodeStatus.LOCKED, NodeBlockReason.UNIT_PREREQUISITE_PENDING, true, null, rule));

        assertTrue(node.has("missing"));
        assertFalse(node.has("unit_missing"));
        assertTrue(unit.has("unit_missing"));
        assertFalse(unit.has("missing"));
    }

    @Test
    @DisplayName("T-58.2: nombra las zonas de cada grupo con su unidad")
    void from_should_nameTheZonesOfEachGroup_when_theResolverKnowsTheirParent() {
        UUID unitOfB = UUID.randomUUID();
        UUID unitOfC = UUID.randomUUID();
        Map<UUID, UUID> parents = Map.of(b, unitOfB, c, unitOfC);
        RuleGap gap = new RuleGap(PrerequisiteMode.AND, 0L, List.of(a, b),
                List.of(new RuleGap(PrerequisiteMode.OR, 0L, List.of(c), List.of())));

        MissingRule dto = MissingRule.from(gap, id -> Optional.ofNullable(parents.get(id)));

        assertEquals(List.of(new MissingSubsection(b, unitOfB)), dto.missingSubsections());
        assertEquals(List.of(a, b), dto.missingElements(), "las zonas siguen entre los elementos");
        assertEquals(List.of(new MissingSubsection(c, unitOfC)), dto.missingGroups().getFirst().missingSubsections());
    }

    @Test
    @DisplayName("T-58.2: sin zonas, missing_subsections no viaja")
    void missing_should_omitTheSubsections_when_noElementIsAZone() {
        RuleGap gap = new RuleGap(PrerequisiteMode.AND, 0L, List.of(a),
                List.of(new RuleGap(PrerequisiteMode.OR, 0L, List.of(b), List.of())));

        JsonNode json = mapper.valueToTree(MissingRule.from(gap, id -> Optional.empty()));

        assertFalse(json.has("missing_subsections"));
        assertFalse(json.get("missing_groups").get(0).has("missing_subsections"));
    }

    @Test
    @DisplayName("T-58.2: la zona y su unidad viajan en snake_case")
    void missing_should_serializeTheZonesInSnakeCase() {
        UUID unit = UUID.randomUUID();
        RuleGap gap = new RuleGap(PrerequisiteMode.OR, 0L, List.of(a, b), List.of());

        JsonNode json = mapper.valueToTree(MissingRule.from(gap, id -> id.equals(b) ? Optional.of(unit)
                : Optional.empty()));

        JsonNode zones = json.get("missing_subsections");
        assertEquals(1, zones.size());
        assertEquals(b.toString(), zones.get(0).get("section_id").asText());
        assertEquals(unit.toString(), zones.get(0).get("parent_section_id").asText());
        assertFalse(zones.get(0).has("sectionId"));
    }

    @Test
    @DisplayName("T-58.2: sin quien resuelva padres, el faltante no nombra zonas")
    void from_should_notNameZones_when_noResolverIsGiven() {
        MissingRule dto = MissingRule.from(new RuleGap(PrerequisiteMode.AND, 0L, List.of(a), List.of()));

        assertTrue(dto.missingSubsections().isEmpty());
    }
}
