package ar.edu.utn.frc.tup.p4.tutor.web.dto;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;

import java.util.List;

/**
 * Material the learner can pick for the tutor.
 *
 * @param items selectable documents, each with its id and name
 */
public record TutorMaterialsResponse(List<TutorMaterial> items) {
}
