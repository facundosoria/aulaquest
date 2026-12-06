package ar.edu.utn.frc.tup.p4.administration.services.llm.model;

import java.util.function.Supplier;

/**
 * Serializes the deploys of evaluator models, so the free candidate slot is
 * read and taken by one deploy at a time (audit BO-001). A deploy that finds
 * another one running fails fast instead of waiting for it.
 */
public interface EvaluatorDeployLock {

    /**
     * Runs the action unless another deploy runs in any instance, in which
     * case it fails with CONFLICT. The lock is released when the action
     * ends, whether it succeeds or fails.
     * @param action reads the free slot and deploys the model
     * @param <T> result type of the action
     * @return the result of the action
     */
    <T> T runExclusively(Supplier<T> action);
}
