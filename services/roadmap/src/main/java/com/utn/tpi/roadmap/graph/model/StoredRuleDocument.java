package com.utn.tpi.roadmap.graph.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.dtos.RuleDtoMapper;
import com.utn.tpi.roadmap.rules.RuleGroup;

/**
 * Lossless stored rule property, separate from the editor's compiled/pruned
 * graph edges.
 */
public final class StoredRuleDocument {
    /**
     * Projection format required for lossless gate rule reads, not a business
     * parameter.
     */
    public static final int VERSION = 1;

    /**
     * Immutable codec configuration; uses the existing snake_case recursive
     * rule DTO.
     */
    private static final JsonMapper JSON = strictMapper();

    private StoredRuleDocument() {
    }

    private static JsonMapper strictMapper() {
        JsonMapper mapper = JsonMapper.builder().disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT).build();
        // HTTP RuleDto uses Jackson 3; this codec uses Jackson 2.
        mapper.coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
        return mapper;
    }

    /**
     * Encodes a stored tree without removing inactive or historically
     * completed leaves.
     * @param tree original stored tree, or null when there is no tree
     * @return document, or null to remove an obsolete property
     */
    public static String encode(RuleGroup tree) {
        if (tree == null) {
            return null;
        }
        try {
            return JSON.writeValueAsString(RuleDtoMapper.toDto(tree));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot encode projected stored rule", failure);
        }
    }

    /**
     * Decodes a required stored tree; an older/malformed projection must fall
     * back.
     * @param document original rule copied with the owner
     * @return unpruned tree
     */
    public static RuleGroup decode(String document) {
        if (document == null || document.isBlank()) {
            throw new IllegalStateException("Projected stored rule is missing");
        }
        try {
            RuleDto dto = JSON.readValue(document, RuleDto.class);
            requireGroup(dto);
            return RuleDtoMapper.toDomain(dto);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Projected stored rule is malformed", failure);
        }
    }

    private static void requireGroup(RuleDto group) {
        if (group == null || group.op() == null || group.operands() == null || group.elementId() != null
                || group.minXp() != null && group.minXp() < 0) {
            throw new IllegalStateException("Projected stored rule has an invalid group");
        }
        for (RuleDto child : group.operands()) {
            if (child == null || child.elementId() == null) {
                requireGroup(child);
            }
        }
    }
}
