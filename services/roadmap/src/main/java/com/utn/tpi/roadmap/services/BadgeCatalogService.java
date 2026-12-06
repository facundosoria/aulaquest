package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeRequest;
import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeResponse;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.CourseBadgeExclusionEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeIconKey;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CourseBadgeExclusionRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Catálogo de insignias del curso (HU-20, T-20.2): las del sistema, solo de
 * lectura, y las que crea y edita el profesor de la cohorte. El dueño de la
 * cohorte lo valida el controller.
 */
@Service
@RequiredArgsConstructor
public class BadgeCatalogService {

    /** Aviso por SSE al staff del curso (#508); ausente en tests que no lo ejercitan. */
    @Autowired(required = false)
    private CourseEventSink events = CourseEventSink.NONE;

    /** Catálogo de insignias. */
    private final BadgeRepository badges;

    /** Otorgamientos, para saber si alguien ya ganó la insignia. */
    private final BadgeAwardRepository awards;

    /** Nodos, para comprobar que el de la insignia es del curso. */
    private final NodeRepository nodes;

    /** Insignias del sistema que el profesor apagó, por cohorte. */
    private final CourseBadgeExclusionRepository exclusions;

    /** Reglas de valor y de regla repetida. */
    private final BadgeRuleValidator rules;

    /**
     * Insignias del sistema más las de la cohorte, por nombre.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return el catálogo vigente
     */
    @Transactional(readOnly = true)
    public List<BadgeResponse> list(UUID courseCohortId) {
        Set<UUID> hidden = new HashSet<>(exclusions.findBadgeIdsByCourseCohortId(courseCohortId));
        return visible(courseCohortId).stream()
                .sorted(Comparator.comparing(BadgeEntity::getName, String.CASE_INSENSITIVE_ORDER))
                .map(b -> BadgeResponse.of(b, hidden.contains(b.getId())))
                .toList();
    }

    /**
     * Apaga o reactiva una insignia del sistema en la cohorte (idempotente).
     * Lo ya ganado se conserva; las del profesor se dan de baja (400).
     * @param courseCohortId cohorte
     * @param badgeId insignia del sistema
     * @param hidden {@code true} la apaga
     * @return la insignia con su estado
     */
    @Transactional
    public BadgeResponse changeVisibility(UUID courseCohortId, UUID badgeId, boolean hidden) {
        BadgeEntity badge = visible(courseCohortId).stream()
                .filter(b -> b.getId().equals(badgeId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "badge.not-found", badgeId));
        if (badge.getOrigin() != BadgeOrigin.SYSTEM) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "badge.not-system", badgeId);
        }
        boolean already = exclusions.existsByCourseCohortIdAndBadgeId(courseCohortId, badgeId);
        if (hidden && !already) {
            exclusions.saveAndFlush(CourseBadgeExclusionEntity.builder()
                    .courseCohortId(courseCohortId).badgeId(badgeId).createdAt(Instant.now()).build());
        } else if (!hidden && already) {
            exclusions.deleteByCourseCohortIdAndBadgeId(courseCohortId, badgeId);
        }
        events.badgesChanged(courseCohortId, CourseEventSink.CATALOG, badgeId, null);
        return BadgeResponse.of(badge, hidden);
    }

    /**
     * Crea una insignia del profesor en la cohorte.
     * @param courseCohortId cohorte
     * @param req datos
     * @return la insignia creada
     */
    @Transactional
    public BadgeResponse create(UUID courseCohortId, BadgeRequest req) {
        BadgeEntity badge = newTeacherBadge(courseCohortId);
        BadgeEntity saved = badges.save(apply(badge, badge, courseCohortId, req));
        events.badgesChanged(courseCohortId, CourseEventSink.CATALOG, saved.getId(), null);
        return BadgeResponse.of(saved);
    }

    private static BadgeEntity newTeacherBadge(UUID courseCohortId) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setCourseCohortId(courseCohortId);
        badge.setOrganizationId(OrganizationContext.requireCurrent());
        return badge;
    }

    /**
     * Edita una insignia del profesor; las del sistema son fijas.
     * @param courseCohortId cohorte
     * @param badgeId insignia
     * @param req datos
     * @return la insignia editada
     */
    @Transactional
    public BadgeResponse update(UUID courseCohortId, UUID badgeId, BadgeRequest req) {
        BadgeEntity badge = visible(courseCohortId).stream()
                .filter(b -> b.getId().equals(badgeId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "badge.not-found", badgeId));
        if (badge.getOrigin() == BadgeOrigin.SYSTEM) {
            throw new ApiException(HttpStatus.FORBIDDEN, "badge.system-readonly", badgeId);
        }
        boolean needsNode = req.type() == BadgeType.PER_NODE || req.criterion().requiresNode();
        boolean nodeChanged = needsNode && !Objects.equals(badge.getNodeId(), req.nodeId());
        if (BadgeRuleValidator.ruleChanged(badge, req, needsNode) && (nodeChanged || awards.existsByBadgeId(badgeId))) {
            // Quien la ganó se queda con la regla con la que la ganó (DEC-005):
            // la vieja se da de baja y la regla nueva es otra insignia, pendiente para todos.
            // Con otro nodo también: conservar created_at haría retroactiva a la nueva.
            badge.softDelete();
            BadgeEntity replacement = badges.save(apply(newTeacherBadge(courseCohortId), badge, courseCohortId, req));
            events.badgesChanged(courseCohortId, CourseEventSink.CATALOG, replacement.getId(), null);
            return BadgeResponse.of(replacement);
        }
        BadgeEntity edited = apply(badge, badge, courseCohortId, req);
        events.badgesChanged(courseCohortId, CourseEventSink.CATALOG, edited.getId(), null);
        return BadgeResponse.of(edited);
    }

    /**
     * Da de baja lógica una insignia del profesor (HU-20, T-30.2); las del
     * sistema son fijas (403). La insignia deja de estar en el catálogo y no se
     * puede volver a otorgar, pero los otorgamientos ya hechos se conservan
     * (DEC-005). Una insignia ajena al curso no existe para este profesor (404).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param badgeId insignia
     */
    @Transactional
    public void delete(UUID courseCohortId, UUID badgeId) {
        BadgeEntity badge = visible(courseCohortId).stream()
                .filter(b -> b.getId().equals(badgeId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "badge.not-found", badgeId));
        if (badge.getOrigin() == BadgeOrigin.SYSTEM) {
            throw new ApiException(HttpStatus.FORBIDDEN, "badge.system-readonly", badgeId);
        }
        badge.softDelete();
        events.badgesChanged(courseCohortId, CourseEventSink.CATALOG, badgeId, null);
    }

    /**
     * Del sistema y de la cohorte, sin las dadas de baja.
     * @param courseCohortId cohorte
     * @return las insignias visibles en el curso
     */
    private List<BadgeEntity> visible(UUID courseCohortId) {
        return badges.findVisibleForOrganization(OrganizationContext.requireCurrent(), courseCohortId);
    }

    /**
     * Valida y copia los datos del request sobre la insignia.
     * @param badge insignia a completar
     * @param previous insignia que se reemplaza, o la misma si se edita
     * @param courseCohortId cohorte
     * @param req datos
     * @return la misma insignia, ya completa
     */
    private BadgeEntity apply(BadgeEntity badge, BadgeEntity previous, UUID courseCohortId, BadgeRequest req) {
        BadgeRuleValidator.requireAllowedCriterion(previous, req);
        String name = req.name().trim();
        if (!BadgeIconKey.isValid(req.iconCode())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "badge.icon-invalid", req.iconCode());
        }
        BadgeCriterion criterion = req.criterion();
        // Una insignia vieja de ZONE_P90 sin porcentaje se puede seguir editando tal cual.
        boolean legacyUnvalued = previous.getId() != null && previous.getCriterion() == criterion
                && previous.getCriterionValue() == null && req.criterionValue() == null;
        if (criterion.requiresValue() && !legacyUnvalued
                && (req.criterionValue() == null || req.criterionValue() < 1)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "badge.value-required", criterion);
        }
        rules.requireValueInRange(courseCohortId, criterion, req.criterionValue());
        boolean needsNode = req.type() == BadgeType.PER_NODE || criterion.requiresNode();
        if (needsNode) {
            requireNodeOfCourse(courseCohortId, req.nodeId());
        }
        if (visible(courseCohortId).stream().anyMatch(b -> b.getName().equalsIgnoreCase(name)
                && !b.getId().equals(badge.getId()))) {
            throw new ApiException(HttpStatus.CONFLICT, "badge.duplicate-name", name);
        }
        // Una vieja que repite otra se sigue editando mientras su regla no cambie.
        BadgeEntity same = BadgeRuleValidator.ruleChanged(badge, req, needsNode)
                ? rules.repeatedRule(badge, visible(courseCohortId), req, needsNode) : null;
        if (same != null) {
            throw new ApiException(HttpStatus.CONFLICT, "badge.duplicate-rule", same.getName());
        }
        badge.setName(name);
        badge.setDescription(req.description());
        badge.setType(req.type());
        badge.setCriterion(criterion);
        badge.setCriterionValue(criterion.requiresValue() ? req.criterionValue() : null);
        badge.setNodeId(needsNode ? req.nodeId() : null);
        badge.setIconCode(req.iconCode());
        badge.setIconTier(req.iconTier());
        return badge;
    }

    /**
     * El nodo debe venir y ser del roadmap de la cohorte.
     * @param courseCohortId cohorte
     * @param nodeId nodo pedido
     */
    private void requireNodeOfCourse(UUID courseCohortId, UUID nodeId) {
        if (nodeId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "badge.node-required");
        }
        UUID nodeCohort = nodes.findById(nodeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId))
                .getSection().getRoadmap().getCourseCohortId();
        if (!courseCohortId.equals(nodeCohort)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "node.not-found", nodeId);
        }
    }
}
