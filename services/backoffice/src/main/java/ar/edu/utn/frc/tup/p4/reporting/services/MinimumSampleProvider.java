package ar.edu.utn.frc.tup.p4.reporting.services;

import java.util.UUID;

/**
 * Provider resolving the minimum CSAT sample size (HU14 / D-08).
 * Ensures individual student privacy under PAR-18.
 */
public interface MinimumSampleProvider {

    /**
     * Resolves the minimum sample size configured in PAR-18, or returns default 5.
     *
     * @return minimum required responses to publish satisfaction metrics
     */
    int getMinimumSample();

    /**
     * Resolves PAR-18 for an explicit organization, for a thread that has no
     * request to say which one (an asynchronous export job), or returns default 5.
     *
     * @param organizationId organization whose minimum applies
     * @return minimum required people to publish satisfaction metrics
     */
    int getMinimumSample(UUID organizationId);
}
