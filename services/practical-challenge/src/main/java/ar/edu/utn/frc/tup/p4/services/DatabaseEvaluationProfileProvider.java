package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.input.EvaluationProfileProvider;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Resolves the evaluation profile from the database: the newest active
 * version of the profile with the given name, with its dimension weights.
 */
@Component
@RequiredArgsConstructor
public class DatabaseEvaluationProfileProvider implements EvaluationProfileProvider {

    /**
     * Id of the profile used when a request names none.
     */
    static final String DEFAULT_PROFILE_ID = "introductory";

    /**
     * Stored profiles.
     */
    private final EvaluationProfileJpaRepository profileRepository;

    /**
     * Stored weights of the profiles' dimensions.
     */
    private final ProfileDimensionWeightJpaRepository weightRepository;

    /**
     * Maps a stored profile to the engine's rubric.
     */
    private final EvaluationProfileMapper profileMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<EvaluationProfile> findProfile(String profileId) {
        return profileRepository.findFirstByNameAndActiveTrueOrderByVersionDesc(profileId)
                .map(profile -> profileMapper.toProfile(profile,
                        weightRepository.findAllByEvaluationProfileId(profile.getId())));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String defaultProfileId() {
        return DEFAULT_PROFILE_ID;
    }
}
