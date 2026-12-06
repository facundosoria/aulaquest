package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * One course document the learner can pick as tutor material.
 *
 * @param id document identifier, sent back in {@code document_ids}
 * @param name human-readable document name
 */
public record TutorMaterial(String id, String name) {
}
