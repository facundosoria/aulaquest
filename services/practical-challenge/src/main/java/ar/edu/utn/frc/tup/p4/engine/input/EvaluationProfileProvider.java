package ar.edu.utn.frc.tup.p4.engine.input;

import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;

import java.util.Optional;

/**
 * Resolves the rubric an evaluation is scored against. The current
 * implementation is in memory; a persisted one replaces it later.
 */
public interface EvaluationProfileProvider {

    /**
     * Finds a profile by id.
     * @param profileId the id of the profile
     * @return the profile, or empty if it is unknown
     */
    Optional<EvaluationProfile> findProfile(String profileId);

    /**
     * Id of the profile used when a request does not name one.
     * @return the default profile id
     */
    String defaultProfileId();
}
