package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.HiddenRelationTypeEntity;
import com.utn.tpi.roadmap.entities.NodeRelationEntity;
import com.utn.tpi.roadmap.entities.SectionRelationEntity;
import com.utn.tpi.roadmap.entities.TypedRelationEntity;
import com.utn.tpi.roadmap.repositories.HiddenRelationTypeRepository;
import com.utn.tpi.roadmap.repositories.NodeRelationRepository;
import com.utn.tpi.roadmap.repositories.SectionRelationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Copia de las relaciones con tipo de un roadmap (V38, T-65.5) al clonarlo
 * (HU-71, T-71.1): entre nodos, entre unidades y los tipos ocultos. Corre
 * dentro de la transacción de {@link RoadmapCloner}.
 */
@Component
@RequiredArgsConstructor
public class TypedRelationCloner {

    /** Relaciones entre nodos. */
    private final NodeRelationRepository nodeRelations;

    /** Relaciones entre unidades. */
    private final SectionRelationRepository sectionRelations;

    /** Tipos de relación que el profesor oculta en el mapa. */
    private final HiddenRelationTypeRepository hiddenTypes;

    /**
     * Copia lo vigente con las puntas traducidas; sin punta copiada, se descarta.
     * @param original roadmap original
     * @param copy roadmap destino
     * @param nodeIds nodo original → copia
     * @param sectionIds unidad original → copia
     * @return ids de relaciones originales y copiadas
     */
    public Map<UUID, UUID> copy(UUID original, UUID copy, Map<UUID, UUID> nodeIds, Map<UUID, UUID> sectionIds) {
        Map<UUID, UUID> relationIds = new HashMap<>();
        nodeRelations.findByRoadmapIdOrderByCreatedAtAsc(original).forEach(relation ->
                relink(relation, copy, nodeIds, NodeRelationEntity::new, nodeRelations::save, relationIds));
        sectionRelations.findByRoadmapIdOrderByCreatedAtAsc(original).forEach(relation ->
                relink(relation, copy, sectionIds, SectionRelationEntity::new, sectionRelations::save, relationIds));
        hiddenTypes.findByRoadmapId(original).forEach(hidden -> {
            HiddenRelationTypeEntity twin = new HiddenRelationTypeEntity();
            twin.setRoadmapId(copy);
            twin.setRelationType(hidden.getRelationType());
            hiddenTypes.save(twin);
        });
        return relationIds;
    }

    private static <T extends TypedRelationEntity> void relink(T relation, UUID copy, Map<UUID, UUID> ids,
                                                             Supplier<T> factory, Function<T, T> save,
                                                             Map<UUID, UUID> relationIds) {
        UUID source = ids.get(relation.getSourceId());
        UUID target = ids.get(relation.getTargetId());
        if (source == null || target == null) {
            return;
        }
        T twin = factory.get();
        twin.setRoadmapId(copy);
        twin.setSourceId(source);
        twin.setTargetId(target);
        twin.setRelationType(relation.getRelationType());
        twin.setLabel(relation.getLabel());
        twin.setVisible(relation.isVisible());
        relationIds.put(relation.getId(), save.apply(twin).getId());
    }
}
