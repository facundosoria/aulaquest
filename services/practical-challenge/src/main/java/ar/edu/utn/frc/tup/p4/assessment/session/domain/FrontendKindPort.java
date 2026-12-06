package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

/**
 * Delivers the {@link FrontendKind} of an attempt.
 *
 * <p>The definitive source is the challenge type. Missing legacy associations
 * still resolve to {@link FrontendKind#NONE}.
 */
public interface FrontendKindPort {

    /**
     * Reads the frontend kind of an attempt.
     * @param attempt the attempt being served, may be null
     * @return the declared kind, NONE if undeclared; never null
     */
    FrontendKind frontendKindOf(AttemptEntity attempt);
}
