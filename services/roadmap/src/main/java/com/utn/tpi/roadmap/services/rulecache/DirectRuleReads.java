package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lecturas de reglas contra la base, tal como las hacían PrerequisiteService
 * y SectionPrerequisiteService antes de la caché (T-18.4).
 */
@Component
@RequiredArgsConstructor
public final class DirectRuleReads implements RuleReads {

    /** Árboles de reglas guardados (HU-59). */
    private final RuleTreeStore ruleStore;

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Aristas planas entre nodos. */
    private final NodePrerequisiteRepository nodePrerequisites;

    /** Unidades vigentes. */
    private final SectionRepository sections;

    /** Aristas planas entre unidades. */
    private final SectionPrerequisiteRepository sectionPrerequisites;

    @Override
    public Optional<RuleGroup> tree(UUID ownerId, RuleOwnerType type) {
        return ruleStore.find(ownerId, type);
    }

    @Override
    public PrerequisiteMode nodeMode(UUID nodeId) {
        return nodes.findById(nodeId).map(NodeEntity::getPrerequisiteMode).map(DirectRuleReads::orAnd)
                .orElse(PrerequisiteMode.AND);
    }

    @Override
    public List<UUID> nodeRequirements(UUID nodeId) {
        return nodePrerequisites.findByNodeId(nodeId).stream()
                .map(NodePrerequisiteEntity::getPrerequisiteNodeId)
                .toList();
    }

    @Override
    public Set<UUID> activeNodes(Collection<UUID> nodeIds) {
        return nodes.findAllById(nodeIds).stream().map(NodeEntity::getId).collect(Collectors.toSet());
    }

    @Override
    public PrerequisiteMode sectionMode(UUID sectionId) {
        return sections.findById(sectionId).map(SectionEntity::getPrerequisiteMode).map(DirectRuleReads::orAnd)
                .orElse(PrerequisiteMode.AND);
    }

    @Override
    public List<UUID> sectionRequirements(UUID sectionId) {
        return sectionPrerequisites.findBySectionId(sectionId).stream()
                .map(SectionPrerequisiteEntity::getPrerequisiteSectionId)
                .toList();
    }

    @Override
    public boolean countsAsRequirement(UUID sectionId) {
        // Una zona de una unidad oculta tampoco le llega al alumno (T-58.2).
        return sections.findById(sectionId)
                .filter(SectionEntity::isVisibleToStudent)
                .isPresent();
    }

    @Override
    public Optional<UUID> parentOf(UUID sectionId) {
        return sections.findById(sectionId).map(SectionEntity::parentSectionId);
    }

    private static PrerequisiteMode orAnd(PrerequisiteMode mode) {
        return mode == null ? PrerequisiteMode.AND : mode;
    }
}
