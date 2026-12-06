package com.utn.tpi.roadmap.graph.view;

import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;

import java.util.List;

/**
 * Las tres lecturas con las que se arma la vista de grafo (T-18.5).
 *
 * @param roadmap unidades y nodos, como los devuelve el editor
 * @param relations las cinco relaciones, como las devuelve /relations
 * @param hiddenTypes tipos ocultos para el alumno
 */
public record GraphSource(RoadmapResponse roadmap, List<RelationResponse> relations,
                          List<RelationType> hiddenTypes) {
}
