package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Elegibilidad de las hojas de una regla, mirando el roadmap y la estructura.
 * <p>
 * Reglas del producto:
 * <ul>
 *   <li>Cualquier nodo, sección o subsección del mismo roadmap puede ser
 *       prerrequisito, sin importar el orden: antes o después.</li>
 *   <li>Un nodo opcional nunca puede ser prerrequisito de otro elemento, aunque
 *       sí puede tener sus propias reglas.</li>
 *   <li>El inicio y el fin de una unidad nunca son prerrequisitos.</li>
 *   <li>Nadie se exige a sí mismo, ni un nodo a su propia unidad, ni una unidad
 *       a uno de sus propios nodos: eso dejaría el elemento imposible de abrir.</li>
 *   <li>Un nodo de recuperación de vida no es prerrequisito de nada ni tiene
 *       prerrequisitos propios, porque se ofrece apenas el alumno se queda sin
 *       vidas. Las reglas de su unidad sí lo alcanzan.</li>
 * </ul>
 * Los ciclos que cruzan niveles los decide {@link DependencyGraphService}.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RuleLeafEligibility {

    /** Nodos del roadmap. */
    private final NodeRepository nodes;

    /** Secciones y subsecciones del roadmap. */
    private final SectionRepository sections;

    /** Aristas planas que tienen al nodo como prerrequisito. */
    private final NodePrerequisiteRepository prerequisites;

    /** Árboles de reglas guardados, para saber quién exige al nodo. */
    private final RuleTreeStore rules;

    /**
     * Valida las hojas de la regla de un nodo.
     * @param owner nodo dueño de la regla
     * @param tree regla propuesta
     * @throws ApiException 400 si una hoja no puede ser prerrequisito
     */
    @Transactional(readOnly = true)
    public void requireEligibleForNode(NodeEntity owner, RuleGroup tree) {
        if (!tree.isEmpty()) {
            requireNotRecoveryOwner(owner);
        }
        UUID roadmapId = owner.getSection().getRoadmap().getId();
        for (RuleLeaf leaf : tree.leafNodes(RuleElementType.NODE)) {
            if (leaf.effectiveElementType(RuleElementType.NODE) == RuleElementType.SECTION) {
                SectionEntity section = sectionInRoadmap(leaf.elementId(), roadmapId, owner.getId());
                if (isSameOrAncestor(section, owner.getSection())) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "rule.self-reference", leaf.elementId());
                }
            } else {
                NodeEntity node = nodeInRoadmap(leaf.elementId(), roadmapId, owner.getId());
                requireBlockable(node, owner.getId());
            }
        }
    }

    /**
     * Valida las hojas de la regla de una sección.
     * @param owner sección dueña de la regla
     * @param tree regla propuesta
     * @throws ApiException 400 si una hoja no puede ser prerrequisito
     */
    @Transactional(readOnly = true)
    public void requireEligibleForSection(SectionEntity owner, RuleGroup tree) {
        UUID roadmapId = owner.getRoadmap().getId();
        for (RuleLeaf leaf : tree.leafNodes(RuleElementType.SECTION)) {
            if (leaf.effectiveElementType(RuleElementType.SECTION) == RuleElementType.SECTION) {
                // La contención y el autociclo se resuelven después, en
                // GraphService, con los códigos que ya conoce el editor.
                sectionInRoadmap(leaf.elementId(), roadmapId, owner.getId());
            } else {
                NodeEntity node = nodeInRoadmap(leaf.elementId(), roadmapId, owner.getId());
                requireBlockable(node, owner.getId());
                if (isSameOrAncestor(owner, node.getSection())) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "rule.self-reference", leaf.elementId());
                }
            }
        }
    }

    /**
     * Valida una arista suelta de nodo a nodo, como las del endpoint de
     * prerrequisitos: el nodo exigido tiene que poder bloquear.
     * @param prerequisite nodo que pasaría a ser prerrequisito
     * @throws ApiException 400 si es un nodo opcional o una frontera
     */
    @Transactional(readOnly = true)
    public void requireBlockable(NodeEntity prerequisite) {
        requireBlockable(prerequisite, prerequisite.getId());
    }

    /**
     * Valida una arista suelta de nodo a nodo, como las del endpoint de
     * prerrequisitos: el nodo exigido tiene que poder bloquear.
     * @param prerequisite nodo que pasaría a ser prerrequisito
     * @param ownerId nodo o unidad que lo exige, para el error
     * @throws ApiException 400 si es un nodo opcional, una frontera o una recuperación
     */
    @Transactional(readOnly = true)
    public void requireBlockable(NodeEntity prerequisite, UUID ownerId) {
        if (!prerequisite.isMandatory()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "rule.optional-prerequisite", prerequisite.getId());
        }
        if (prerequisite.getType().isBoundary()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.boundary-no-prerequisites",
                    prerequisite.getId());
        }
        // Una recuperación de vida solo se ofrece sin vidas: nunca puede bloquear a otro elemento.
        if (prerequisite.getLivesPolicy() == LivesPolicy.RECOVERY) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.recovery-prerequisite",
                    ownerId, prerequisite.getId());
        }
    }

    /**
     * Impide que un nodo de recuperación de vida tenga prerrequisitos propios:
     * se ofrece apenas el alumno se queda sin vidas (las reglas de su unidad sí
     * lo alcanzan).
     * Se llama con el lock del roadmap tomado y lee la política vigente en la
     * base, no la de la entidad: esa pudo cargarse antes del lock, mientras otra
     * transacción convertía el nodo en recuperación.
     * @param owner nodo que exigiría el prerrequisito
     * @throws ApiException 400 si el nodo es de recuperación
     */
    @Transactional(readOnly = true)
    public void requireNotRecoveryOwner(NodeEntity owner) {
        if (nodes.livesPolicyOf(owner.getId()) == LivesPolicy.RECOVERY) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.recovery-has-prerequisites",
                    owner.getId());
        }
    }

    /**
     * Impide marcar como recuperación un nodo que todavía tiene prerrequisitos
     * propios: la recuperación tiene que poder abrirse apenas faltan vidas.
     * @param nodeId nodo que pasaría a recuperación
     * @param currentPolicy política vigente
     * @param livesPolicy política pedida
     * @throws ApiException 409 si el nodo todavía exige algo
     */
    @Transactional(readOnly = true)
    public void requireRecoveryNodeHasNoPrerequisites(UUID nodeId, LivesPolicy currentPolicy,
            LivesPolicy livesPolicy) {
        if (currentPolicy == LivesPolicy.RECOVERY || livesPolicy != LivesPolicy.RECOVERY) {
            return;
        }
        // Como al evaluar, una hoja que apunta a un nodo o una sección dados de baja ya no exige nada.
        boolean requires = !prerequisites.findByNodeId(nodeId).isEmpty()
                || rules.find(nodeId, RuleOwnerType.NODE)
                        .map(tree -> tree.prune(RuleElementType.NODE, nodes::existsById, sections::existsById))
                        .filter(tree -> !tree.isEmpty()).isPresent();
        if (requires) {
            throw new ApiException(HttpStatus.CONFLICT, "node.recovery-node-has-prerequisites", nodeId);
        }
    }

    /**
     * Impide marcar como recuperación un nodo que otro nodo o unidad todavía
     * exige: la recuperación solo se ofrece sin vidas y no puede bloquear.
     * @param nodeId nodo que pasaría a recuperación
     * @param currentPolicy política vigente
     * @param livesPolicy política pedida
     * @throws ApiException 409 si el nodo ya es prerrequisito vigente
     */
    @Transactional(readOnly = true)
    public void requireRecoveryNodeHasNoDependents(UUID nodeId, LivesPolicy currentPolicy,
            LivesPolicy livesPolicy) {
        // Solo importa la transición hacia recuperación: un nodo ya recuperado no
        // vuelve a fallar por una referencia vieja al editar otro campo.
        if (currentPolicy == LivesPolicy.RECOVERY || livesPolicy != LivesPolicy.RECOVERY) {
            return;
        }
        boolean referenced = !prerequisites.findByPrerequisiteNodeId(nodeId).isEmpty()
                || rules.isLeafReferenced(nodeId, RuleElementType.NODE);
        if (referenced) {
            throw new ApiException(HttpStatus.CONFLICT, "node.recovery-node-referenced", nodeId);
        }
    }

    /**
     * Indica si {@code ancestor} es la sección misma o uno de sus ancestros.
     * @param ancestor posible ancestro
     * @param section sección desde la que se sube por los padres
     * @return true si la sección es el ancestro o uno de sus descendientes
     */
    private static boolean isSameOrAncestor(SectionEntity ancestor, SectionEntity section) {
        for (SectionEntity current = section; current != null; current = current.getParentSection()) {
            if (current.getId().equals(ancestor.getId())) {
                return true;
            }
        }
        return false;
    }

    private NodeEntity nodeInRoadmap(UUID nodeId, UUID roadmapId, Object ownerId) {
        return nodes.findById(nodeId)
                .filter(node -> roadmapId.equals(node.getSection().getRoadmap().getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "node.prerequisite-invalid", ownerId, nodeId));
    }

    private SectionEntity sectionInRoadmap(UUID sectionId, UUID roadmapId, Object ownerId) {
        return sections.findById(sectionId)
                .filter(section -> roadmapId.equals(section.getRoadmap().getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "section.prerequisite-invalid", ownerId, sectionId));
    }
}
