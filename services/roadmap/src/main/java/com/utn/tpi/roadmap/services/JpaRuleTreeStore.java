package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.UnlockRuleGroupEntity;
import com.utn.tpi.roadmap.entities.UnlockRuleOperandEntity;
import com.utn.tpi.roadmap.repositories.UnlockRuleGroupRepository;
import com.utn.tpi.roadmap.repositories.UnlockRuleOperandRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Guarda los árboles de reglas en Postgres (V28, T-59.1). Editar una regla da
 * de baja el árbol anterior y guarda uno nuevo; nunca hay borrado físico
 * (RF-NFR-01).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class JpaRuleTreeStore implements RuleTreeStore {

    /** Grupos AND/OR de las reglas. */
    private final UnlockRuleGroupRepository groups;

    /** Hojas de las reglas. */
    private final UnlockRuleOperandRepository operands;

    /**
     * Elemento de un grupo con su lugar entre los hermanos.
     * @param order posición entre las hojas y los grupos hermanos
     * @param node hoja o grupo
     */
    private record Positioned(int order, RuleNode node) {
    }

    /**
     * Dueño de la regla que se está guardando.
     * @param id nodo o sección
     * @param type tipo de dueño
     * @param courseCohortId cohorte del curso del dueño
     */
    private record Owner(UUID id, RuleOwnerType type, UUID courseCohortId) {
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Optional<RuleGroup> find(UUID ownerId, RuleOwnerType type) {
        return Optional.ofNullable(findAll(List.of(ownerId), type).get(ownerId));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Map<UUID, RuleGroup> findAll(Collection<UUID> ownerIds, RuleOwnerType type) {
        if (ownerIds.isEmpty()) {
            return Map.of();
        }
        List<UnlockRuleGroupEntity> all = groups.findByOwnerIdInAndOwnerType(ownerIds, type);
        if (all.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<UnlockRuleOperandEntity>> operandsByGroup = operands
                .findByGroupIdIn(all.stream().map(UnlockRuleGroupEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(UnlockRuleOperandEntity::getGroupId));
        Map<UUID, List<UnlockRuleGroupEntity>> childrenByParent = all.stream()
                .filter(group -> group.getParentGroupId() != null)
                .collect(Collectors.groupingBy(UnlockRuleGroupEntity::getParentGroupId));
        Map<UUID, RuleGroup> trees = new LinkedHashMap<>();
        all.stream()
                .filter(group -> group.getParentGroupId() == null)
                .forEach(root -> trees.putIfAbsent(root.getOwnerId(), build(root, childrenByParent, operandsByGroup)));
        return trees;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<UUID> findOwnerIdsWithMinXp(UUID courseCohortId, RuleOwnerType type) {
        return groups.findOwnerIdsWithMinXp(courseCohortId, type);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public boolean isLeafReferenced(UUID elementId, RuleElementType elementType) {
        return operands.existsByElementIdAndElementType(elementId, elementType);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void replace(UUID ownerId, RuleOwnerType type, UUID courseCohortId, RuleGroup tree) {
        clear(ownerId, type);
        persist(new Owner(ownerId, type, courseCohortId), null, tree, 0);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void clear(UUID ownerId, RuleOwnerType type) {
        List<UnlockRuleGroupEntity> current = groups.findByOwnerIdAndOwnerType(ownerId, type);
        if (current.isEmpty()) {
            return;
        }
        operands.findByGroupIdIn(current.stream().map(UnlockRuleGroupEntity::getId).toList())
                .forEach(UnlockRuleOperandEntity::softDelete);
        current.forEach(UnlockRuleGroupEntity::softDelete);
        groups.flush();
    }

    private RuleGroup build(UnlockRuleGroupEntity group,
                            Map<UUID, List<UnlockRuleGroupEntity>> childrenByParent,
                            Map<UUID, List<UnlockRuleOperandEntity>> operandsByGroup) {
        List<Positioned> items = new ArrayList<>();
        operandsByGroup.getOrDefault(group.getId(), List.of())
                .forEach(operand -> items.add(new Positioned(operand.getSortOrder(),
                        new RuleLeaf(operand.getElementId(), operand.getElementType()))));
        childrenByParent.getOrDefault(group.getId(), List.of())
                .forEach(child -> items.add(new Positioned(child.getSortOrder(),
                        build(child, childrenByParent, operandsByGroup))));
        List<RuleNode> ordered = items.stream()
                .sorted(Comparator.comparingInt(Positioned::order))
                .map(Positioned::node)
                .toList();
        return new RuleGroup(group.getOp(), group.getMinXp(), ordered);
    }

    private static RuleElementType toElementType(RuleOwnerType type) {
        return type == RuleOwnerType.SECTION ? RuleElementType.SECTION : RuleElementType.NODE;
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private void persist(Owner owner, UUID parentId, RuleGroup tree, int order) {
        UnlockRuleGroupEntity entity = new UnlockRuleGroupEntity();
        entity.setCourseCohortId(owner.courseCohortId());
        entity.setOwnerId(owner.id());
        entity.setOwnerType(owner.type());
        entity.setParentGroupId(parentId);
        entity.setOp(tree.op());
        entity.setMinXp(tree.minXp());
        entity.setSortOrder(order);
        UUID groupId = groups.saveAndFlush(entity).getId();
        for (int position = 0; position < tree.operands().size(); position++) {
            RuleNode operand = tree.operands().get(position);
            if (operand instanceof RuleLeaf leaf) {
                UnlockRuleOperandEntity row = new UnlockRuleOperandEntity();
                row.setCourseCohortId(owner.courseCohortId());
                row.setGroupId(groupId);
                row.setElementId(leaf.elementId());
                row.setElementType(leaf.elementType() == null
                        ? toElementType(owner.type())
                        : leaf.elementType());
                row.setSortOrder(position);
                operands.save(row);
            } else {
                persist(owner, groupId, (RuleGroup) operand, position);
            }
        }
    }
}
