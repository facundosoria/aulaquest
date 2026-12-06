package com.utn.tpi.roadmap.dtos;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Pasaje entre el árbol de la API y el de dominio. */
class RuleDtoMapperTest {

    private final UUID a = UUID.randomUUID();

    private final UUID b = UUID.randomUUID();

    private final UUID c = UUID.randomUUID();

    private static RuleDto leafDto(UUID id) {
        return new RuleDto(null, null, null, id);
    }

    private static RuleDto groupDto(PrerequisiteMode op, Long minXp, RuleDto... operands) {
        return new RuleDto(op, minXp, List.of(operands), null);
    }

    private static void assertMalformed(RuleDto dto) {
        ApiException error = assertThrows(ApiException.class, () -> RuleDtoMapper.toDomain(dto));
        assertEquals(400, error.getStatusCode().value());
        assertEquals("error.rule.malformed", error.getDetailMessageCode());
    }

    @Test
    @DisplayName("un grupo plano pasa a dominio")
    void convertsAFlatGroup() {
        RuleGroup group = RuleDtoMapper.toDomain(groupDto(PrerequisiteMode.OR, null, leafDto(a), leafDto(b)));

        assertEquals(or(leaf(a), leaf(b)), group);
    }

    @Test
    @DisplayName("un árbol anidado pasa a dominio")
    void convertsANestedTree() {
        RuleDto dto = groupDto(PrerequisiteMode.AND, null, leafDto(a),
                groupDto(PrerequisiteMode.OR, null, leafDto(b), leafDto(c)));

        assertEquals(and(leaf(a), or(leaf(b), leaf(c))), RuleDtoMapper.toDomain(dto));
    }

    @Test
    @DisplayName("el XP mínimo pasa a dominio")
    void convertsMinXp() {
        RuleGroup group = RuleDtoMapper.toDomain(groupDto(PrerequisiteMode.AND, 250L, leafDto(a)));

        assertEquals(250L, group.minXp());
    }

    @Test
    @DisplayName("sin operador el grupo es AND")
    void defaultsToAnd() {
        RuleGroup group = RuleDtoMapper.toDomain(new RuleDto(null, null, List.of(leafDto(a)), null));

        assertEquals(PrerequisiteMode.AND, group.op());
    }

    @Test
    @DisplayName("sin lista de operandos el grupo queda vacío")
    void missingOperandsMeansEmpty() {
        RuleGroup group = RuleDtoMapper.toDomain(new RuleDto(PrerequisiteMode.AND, null, null, null));

        assertEquals(and(), group);
    }

    @Test
    @DisplayName("la raíz no puede ser una hoja")
    void rootCannotBeALeaf() {
        assertMalformed(leafDto(a));
    }

    @Test
    @DisplayName("un DTO nulo está mal formado")
    void nullIsMalformed() {
        assertMalformed(null);
    }

    @Test
    @DisplayName("una hoja con operador está mal formada")
    void leafWithOperatorIsMalformed() {
        assertMalformed(groupDto(PrerequisiteMode.AND, null,
                new RuleDto(PrerequisiteMode.OR, null, null, a)));
    }

    @Test
    @DisplayName("una hoja con XP mínimo está mal formada")
    void leafWithMinXpIsMalformed() {
        assertMalformed(groupDto(PrerequisiteMode.AND, null, new RuleDto(null, 5L, null, a)));
    }

    @Test
    @DisplayName("una hoja con operandos está mal formada")
    void leafWithOperandsIsMalformed() {
        assertMalformed(groupDto(PrerequisiteMode.AND, null, new RuleDto(null, null, List.of(), a)));
    }

    @Test
    @DisplayName("un operando nulo está mal formado")
    void nullOperandIsMalformed() {
        List<RuleDto> operands = new java.util.ArrayList<>();
        operands.add(null);

        assertMalformed(new RuleDto(PrerequisiteMode.AND, null, operands, null));
    }

    @Test
    @DisplayName("un grupo anidado mal formado también se rechaza")
    void nestedMalformedIsRejected() {
        RuleDto badChild = groupDto(PrerequisiteMode.OR, null, new RuleDto(PrerequisiteMode.AND, null, null, b));

        assertMalformed(groupDto(PrerequisiteMode.AND, null, leafDto(a), badChild));
    }

    @Test
    @DisplayName("de dominio a DTO una hoja lleva solo element_id")
    void leafDtoCarriesOnlyTheElement() {
        RuleDto dto = RuleDtoMapper.toDto(and(leaf(a)));

        RuleDto leaf = dto.operands().get(0);
        assertEquals(a, leaf.elementId());
        assertNull(leaf.op());
        assertNull(leaf.minXp());
        assertNull(leaf.operands());
    }

    @Test
    @DisplayName("de dominio a DTO un grupo lleva operador, XP y operandos y no lleva element_id")
    void groupDtoCarriesOperatorAndOperands() {
        RuleDto dto = RuleDtoMapper.toDto(or(leaf(a), leaf(b)).withMinXp(90L));

        assertEquals(PrerequisiteMode.OR, dto.op());
        assertEquals(90L, dto.minXp());
        assertEquals(2, dto.operands().size());
        assertNull(dto.elementId());
    }

    @Test
    @DisplayName("ida y vuelta: dominio, DTO y dominio da el mismo árbol")
    void roundTrip() {
        RuleGroup original = and(leaf(a), or(leaf(b), and(leaf(c)).withMinXp(40L)));

        assertEquals(original, RuleDtoMapper.toDomain(RuleDtoMapper.toDto(original)));
    }
}
