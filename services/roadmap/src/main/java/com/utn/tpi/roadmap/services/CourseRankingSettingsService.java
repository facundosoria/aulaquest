package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.dtos.RoadmapManagementDtos.RoadmapPatch;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.repositories.CourseRankingSettingsRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Guarda los ajustes del ranking de una cohorte.
 * La visibilidad tiene su tabla; el orden sale del roadmap principal (T-45.11).
 */
@Service
@RequiredArgsConstructor
public class CourseRankingSettingsService {

    /** Persistencia de la visibilidad. */
    private final CourseRankingSettingsRepository settings;

    /** Roadmaps de la cohorte, para encontrar el principal. */
    private final RoadmapRepository roadmaps;

    /** Edición de roadmaps, con sus validaciones. */
    private final RoadmapManagementService management;

    /** Permisos para la edición del roadmap principal. */
    private final RoadmapAuthorizationService authorization;

    /** Notifica a la caché una vez confirmada la transacción. */
    private final ApplicationEventPublisher events;

    record SettingsChanged(UUID courseCohortId) {
    }

    /**
     * Guarda la visibilidad y, si cambió, el orden del roadmap principal. Todo o nada.
     * @param courseCohortId cohorte administrada
     * @param request ajustes pedidos
     * @return ajustes efectivos después de guardar
     */
    @Transactional
    public RankingSettings save(UUID courseCohortId, RankingSettings request) {
        RoadmapEntity primary = roadmaps.findPrimaryForUpdate(courseCohortId).orElse(null);
        RoadmapManagementService.requireCourseNotArchived(courseCohortId,
                primary == null ? roadmaps.findAllByCourseCohortId(courseCohortId) : List.of(primary));
        requireApplicableOrder(courseCohortId, request.order(), primary != null);
        if (primary != null && primary.getRankingOrder() != request.order()) {
            authorization.requireCourseRoadmapsWrite();
            management.update(RoadmapRef.of(primary), new RoadmapPatch(null, null, null, request.order(), null, null));
        }
        settings.saveVisibility(courseCohortId, request.visibility(), request.compactHiddenFields(),
                request.fullHiddenFields());
        if (request.rules() != null) {
            settings.saveRules(courseCohortId, request.rules());
        }
        events.publishEvent(new SettingsChanged(courseCohortId));
        return request.rules() == null
                ? new RankingSettings(request.visibility(), request.order(), request.compactHiddenFields(),
                        request.fullHiddenFields(), settings.rulesOf(courseCohortId))
                : request;
    }

    /**
     * Aplica la misma condición al guardado y a la vista previa.
     * @param cohortId cohorte consultada
     * @param order orden pedido
     * @param hasPrimary si la cohorte tiene un roadmap principal
     */
    static void requireApplicableOrder(UUID cohortId, RankingOrder order, boolean hasPrimary) {
        if (!hasPrimary && order == RankingOrder.SCORE) {
            throw new ApiException(HttpStatus.CONFLICT, "ranking.order-requires-primary", cohortId);
        }
    }
}
