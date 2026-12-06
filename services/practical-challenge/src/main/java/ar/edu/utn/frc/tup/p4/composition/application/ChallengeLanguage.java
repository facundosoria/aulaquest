package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Optional;

/** Reads the programming language a challenge was created with. */
public final class ChallengeLanguage {

    private ChallengeLanguage() {
    }

    /**
     * The language of the profile of the challenge type.
     * @param challenge the challenge, may be null
     * @return the language, empty when the catalog entry names none or an unknown one
     */
    public static Optional<ProgrammingLanguage> of(PracticalChallengeEntity challenge) {
        if (challenge == null || challenge.getChallengeType() == null
                || challenge.getChallengeType().getProfile() == null
                || challenge.getChallengeType().getProfile().getLanguage() == null) {
            return Optional.empty();
        }
        return ProgrammingLanguage.fromStoredName(challenge.getChallengeType().getProfile().getLanguage().getName());
    }
}
