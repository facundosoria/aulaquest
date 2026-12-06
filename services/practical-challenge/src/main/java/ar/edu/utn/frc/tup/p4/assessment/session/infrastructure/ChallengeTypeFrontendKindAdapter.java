package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.stereotype.Component;

/** Reads the frontend kind persisted in the attempt's challenge type. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class ChallengeTypeFrontendKindAdapter implements FrontendKindPort {

    @Override
    public FrontendKind frontendKindOf(AttemptEntity attempt) {
        if (attempt == null || attempt.getPracticalChallenge() == null
                || attempt.getPracticalChallenge().getChallengeType() == null) {
            return FrontendKind.NONE;
        }
        FrontendKind frontendKind = attempt.getPracticalChallenge().getChallengeType().getFrontendKind();
        return frontendKind == null ? FrontendKind.NONE : frontendKind;
    }
}
