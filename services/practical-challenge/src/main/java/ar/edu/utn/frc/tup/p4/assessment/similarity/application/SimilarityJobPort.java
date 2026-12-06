package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

/** Registers a frozen attempt for the similarity comparison. */
@SuppressWarnings("PMD.CommentSize")
public interface SimilarityJobPort {

    /**
     * Registers the attempt, once. It never throws: a failure here must not break the delivery.
     * @param attempt the attempt that has just been frozen, with a delivered commit
     */
    void register(AttemptEntity attempt);
}
