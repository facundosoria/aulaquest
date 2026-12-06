package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

/**
 * Tells whether the repository of an attempt can run in the assessment
 * environment (SES-013). The real rule belongs to HU-24; until then a mock
 * adapter answers it.
 */
public interface EnvironmentEligibilityPort {

    /**
     * Checks the eligibility of an attempt.
     * @param attempt the attempt asking for a session
     * @return true when the environment is enabled for it
     */
    boolean isEligible(AttemptEntity attempt);
}
