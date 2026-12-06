package com.utn.tpi.roadmap.dtos;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * Pasa el árbol de la API ({@link RuleDto}) al de dominio ({@link RuleGroup}) y
 * al revés. Solo valida que el JSON tenga forma de árbol; qué reglas se aceptan
 * lo decide {@code RuleTreeValidator}.
 */
public final class RuleDtoMapper {

    private RuleDtoMapper() {
    }

    /**
     * Árbol de dominio a partir del DTO de la raíz.
     * @param dto grupo raíz; no puede ser una hoja
     * @return el grupo de dominio
     * @throws ApiException 400 si el DTO no es un árbol bien formado
     */
    public static RuleGroup toDomain(RuleDto dto) {
        if (dto == null || dto.elementId() != null) {
            throw malformed();
        }
        return toGroup(dto);
    }

    /**
     * DTO de un árbol de dominio.
     * @param group grupo raíz
     * @return el DTO equivalente
     */
    public static RuleDto toDto(RuleGroup group) {
        List<RuleDto> operands = group.operands().stream().map(RuleDtoMapper::toDto).toList();
        return new RuleDto(group.op(), group.minXp(), operands, null);
    }

    private static RuleDto toDto(RuleNode node) {
        if (node instanceof RuleLeaf leaf) {
            return new RuleDto(null, null, null, leaf.elementId(), leaf.elementType());
        }
        return toDto((RuleGroup) node);
    }

    private static RuleGroup toGroup(RuleDto dto) {
        List<RuleNode> operands = dto.operands() == null
                ? List.of()
                : dto.operands().stream().map(RuleDtoMapper::toNode).toList();
        return new RuleGroup(dto.op(), dto.minXp(), operands);
    }

    private static RuleNode toNode(RuleDto dto) {
        if (dto == null) {
            throw malformed();
        }
        if (dto.elementId() == null) {
            return toGroup(dto);
        }
        if (dto.op() != null || dto.minXp() != null || dto.operands() != null) {
            throw malformed();
        }
        return new RuleLeaf(dto.elementId(), dto.elementType());
    }

    private static ApiException malformed() {
        return new ApiException(HttpStatus.BAD_REQUEST, "rule.malformed");
    }
}
