package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.BadgeDtos.BadgeRequest;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Reglas de una insignia del profesor que van más allá de los campos: el valor
 * pedido debe tener sentido y la regla no puede repetir la de otra insignia.
 */
@Component
@RequiredArgsConstructor
public class BadgeRuleValidator {

    /** XP más alto que se puede pedir (la curva por defecto termina en 17.000). */
    private static final int MAX_XP = 1_000_000;

    /** Racha más larga que se puede pedir: un año. */
    private static final int MAX_STREAK_DAYS = 365;

    /** Porcentaje superior más alto del ranking que se puede pedir. */
    private static final int MAX_TOP_PERCENT = 50;

    /** Tope de niveles de PAR-09, si la curva del curso no se puede leer. */
    private static final int MAX_LEVELS = 200;

    /** Parámetros del curso: su curva de niveles marca el nivel más alto. */
    private final EffectiveCourseParameterService parameters;

    /**
     * El valor pedido debe tener sentido para el criterio: XP hasta un millón,
     * racha hasta 365 días, porcentaje hasta 50 y nivel hasta los de la curva.
     * @param courseCohortId cohorte
     * @param criterion criterio pedido
     * @param value valor pedido; null si el criterio no lo lleva
     */
    public void requireValueInRange(UUID courseCohortId, BadgeCriterion criterion, Integer value) {
        if (value == null || !criterion.requiresValue()) {
            return;
        }
        int max = switch (criterion) {
            case MIN_XP -> MAX_XP;
            case MAX_STREAK -> MAX_STREAK_DAYS;
            case ZONE_P90 -> MAX_TOP_PERCENT;
            default -> levelsOf(courseCohortId);
        };
        if (value < 1 || value > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "badge.value-out-of-range", criterion, max);
        }
    }

    /**
     * Insignia visible con la regla pedida (criterio y valor, o criterio y nodo).
     * @param self la que se edita; no se compara consigo misma
     * @param visible insignias visibles del curso
     * @param req datos pedidos
     * @param needsNode si la regla apunta a un nodo
     * @return la repetida, o null
     */
    public BadgeEntity repeatedRule(BadgeEntity self, List<BadgeEntity> visible, BadgeRequest req,
                                    boolean needsNode) {
        BadgeCriterion criterion = req.criterion();
        Integer value = criterion.requiresValue() ? req.criterionValue() : null;
        UUID nodeId = req.nodeId();
        return visible.stream()
                .filter(b -> !b.getId().equals(self.getId()))
                .filter(b -> needsNode
                        ? nodeId != null && nodeId.equals(b.getNodeId()) && b.getCriterion() == criterion
                        : b.getCriterion() == criterion && Objects.equals(b.getCriterionValue(), value)
                                && b.getNodeId() == null)
                .findFirst().orElse(null);
    }

    /**
     * Niveles de la curva del curso; si no se puede leer, el máximo de Backoffice.
     * @param courseCohortId cohorte
     * @return cantidad de niveles
     */
    private int levelsOf(UUID courseCohortId) {
        try {
            int levels = parameters.levelCurve(courseCohortId).size();
            return levels > 0 ? levels : MAX_LEVELS;
        } catch (RuntimeException unavailable) {
            return MAX_LEVELS;
        }
    }

    /**
     * Los criterios del sistema no se ofrecen al profesor, ni al crear ni al
     * editar. Una insignia anterior que ya los usa se sigue editando mientras
     * no cambie de criterio.
     * @param badge insignia, ya guardada o nueva
     * @param req datos pedidos
     */
    static void requireAllowedCriterion(BadgeEntity badge, BadgeRequest req) {
        boolean systemOnly = req.type() == BadgeType.CROSS_CUTTING && req.criterion().systemOnly();
        boolean unchanged = badge.getId() != null && badge.getType() == req.type()
                && badge.getCriterion() == req.criterion();
        if (systemOnly && !unchanged) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "badge.criterion-not-allowed", req.criterion());
        }
    }

    /**
     * Si el pedido crea la insignia o cambia su regla (criterio, valor o nodo).
     * @param badge insignia, ya guardada o nueva
     * @param req datos pedidos
     * @param needsNode si la regla apunta a un nodo
     * @return true si la regla es nueva o distinta de la guardada
     */
    static boolean ruleChanged(BadgeEntity badge, BadgeRequest req, boolean needsNode) {
        BadgeCriterion criterion = req.criterion();
        Integer value = criterion.requiresValue() ? req.criterionValue() : null;
        return badge.getId() == null || badge.getCriterion() != criterion
                || !Objects.equals(badge.getCriterionValue(), value)
                || !Objects.equals(badge.getNodeId(), needsNode ? req.nodeId() : null);
    }
}
