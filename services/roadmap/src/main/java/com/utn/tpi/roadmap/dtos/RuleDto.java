package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleElementType;

import java.util.List;
import java.util.UUID;

/**
 * Árbol de una regla de desbloqueo en la API (HU-59). Un mismo tipo sirve para
 * los dos elementos del árbol: una hoja trae solo {@code element_id}; un grupo
 * trae {@code op}, {@code operands} y, si hace falta, {@code min_xp}.
 * <pre>
 * {"op": "AND", "operands": [
 *   {"element_id": "A"},
 *   {"op": "OR", "operands": [{"element_id": "B"}, {"element_id": "C"}]}]}
 * </pre>
 * @param op cómo se combinan los operandos del grupo; AND si falta
 * @param minXp XP mínimo del grupo, mayor o igual a 0
 * @param operands hojas y grupos hijos del grupo
 * @param elementId nodo o sección requerida, solo en las hojas
 * @param elementType tipo de la hoja; si falta se hereda del dueño de la regla
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record RuleDto(PrerequisiteMode op,
                      @JsonProperty("min_xp") @JsonDeserialize(using = StrictMinXpDeserializer.class) Long minXp,
                      List<RuleDto> operands,
                      @JsonProperty("element_id") UUID elementId,
                      @JsonProperty("element_type") RuleElementType elementType) {

    /**
     * Hoja heredada sin tipo explícito: el tipo lo decide el dueño de la regla.
     * @param flatOp operador; nulo en las hojas
     * @param flatMinXp XP mínimo; nulo en las hojas
     * @param flatOperands operandos; nulo en las hojas
     * @param flatElementId nodo o sección requerida
     */
    public RuleDto(PrerequisiteMode flatOp, Long flatMinXp, List<RuleDto> flatOperands, UUID flatElementId) {
        this(flatOp, flatMinXp, flatOperands, flatElementId, null);
    }
}
