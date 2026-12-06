package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Lecturas de reglas desde la foto del roadmap (T-18.4). Lo que la foto no
 * conoce, o fuera de una consulta de solo lectura, se lee de la base.
 */
@Primary
@Component
@RequiredArgsConstructor
public final class CachedRuleReads implements RuleReads {

    /** Fotos por roadmap. */
    private final RoadmapRuleCache cache;

    /** Lecturas contra la base. */
    private final DirectRuleReads direct;

    @Override
    public Optional<RuleGroup> tree(UUID ownerId, RuleOwnerType type) {
        // Un dueño conocido sin árbol es una respuesta (usa la lista plana),
        // no un hueco de la foto: no se va a la base.
        Optional<OwnerRules> owner = ownerOf(ownerId, type);
        return owner.isPresent() ? owner.get().tree() : direct.tree(ownerId, type);
    }

    @Override
    public PrerequisiteMode nodeMode(UUID nodeId) {
        return ownerOf(nodeId, RuleOwnerType.NODE).map(OwnerRules::mode).orElseGet(() -> direct.nodeMode(nodeId));
    }

    @Override
    public List<UUID> nodeRequirements(UUID nodeId) {
        return ownerOf(nodeId, RuleOwnerType.NODE).map(OwnerRules::requirements)
                .orElseGet(() -> direct.nodeRequirements(nodeId));
    }

    @Override
    public Set<UUID> activeNodes(Collection<UUID> nodeIds) {
        // Las hojas de un árbol son del mismo roadmap que su dueño (lo valida
        // el editor): alcanza con la foto del roadmap de la primera.
        return nodeIds.stream().findFirst()
                .flatMap(cache::rulesOwning)
                .flatMap(rules -> rules.activeAmong(nodeIds))
                .orElseGet(() -> direct.activeNodes(nodeIds));
    }

    @Override
    public PrerequisiteMode sectionMode(UUID sectionId) {
        return ownerOf(sectionId, RuleOwnerType.SECTION).map(OwnerRules::mode)
                .orElseGet(() -> direct.sectionMode(sectionId));
    }

    @Override
    public List<UUID> sectionRequirements(UUID sectionId) {
        return ownerOf(sectionId, RuleOwnerType.SECTION).map(OwnerRules::requirements)
                .orElseGet(() -> direct.sectionRequirements(sectionId));
    }

    @Override
    public boolean countsAsRequirement(UUID sectionId) {
        return cache.rulesOwning(sectionId).flatMap(rules -> rules.countsAsRequirement(sectionId))
                .orElseGet(() -> direct.countsAsRequirement(sectionId));
    }

    @Override
    public Optional<UUID> parentOf(UUID sectionId) {
        // La foto solo responde por sus unidades vigentes: el resto va a la base.
        Optional<RoadmapRules> rules = cache.rulesOwning(sectionId)
                .filter(found -> found.section(sectionId).isPresent());
        return rules.isPresent() ? rules.get().parentOf(sectionId) : direct.parentOf(sectionId);
    }

    private Optional<OwnerRules> ownerOf(UUID ownerId, RuleOwnerType type) {
        return cache.rulesOwning(ownerId)
                .flatMap(rules -> type == RuleOwnerType.NODE ? rules.node(ownerId) : rules.section(ownerId));
    }
}
