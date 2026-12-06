package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.PlanRegradeProfiles;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * The profile a retest runs an attempt graded by a global plan with: the language of its plan and the sandbox
 * of that language's toolchain. It carries only the weight the runner needs to complete a run; the grade of the
 * attempt is computed from the criteria of its plan, never from this profile.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class PlanRetestProfiles implements PlanRegradeProfiles {

    /** Identifier of the profile, which names no stored rubric. */
    static final String PROFILE_ID = "plan-retest";

    /** Codec of the plan document. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Weight of the only dimension the profile declares. */
    private static final BigDecimal FULL_WEIGHT = BigDecimal.valueOf(100);

    /** Persistence of the plan of the attempt. */
    private final RetestRepository retests;

    /** Toolchains, which give the sandbox image of each language. */
    private final ToolchainRegistry toolchains;

    /**
     * Creates the provider.
     * @param retestRepository persistence of the plan of the attempt
     * @param toolchainRegistry the toolchains
     */
    public PlanRetestProfiles(RetestRepository retestRepository, ToolchainRegistry toolchainRegistry) {
        this.retests = retestRepository;
        this.toolchains = toolchainRegistry;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<EvaluationProfile> forPlanAttempt(AttemptEntity attempt) {
        return retests.findPlanDocument(attempt.getId()).flatMap(content -> {
            var language = JSON.readValue(content, GradingPlanDocument.class).language();
            return toolchains.find(language).map(toolchain -> EvaluationProfile.builder().id(PROFILE_ID).version(1)
                    .language(language).sandboxImageId(toolchain.descriptor().sandboxImageId())
                    .correctnessThreshold(BigDecimal.ZERO).weight(DimensionType.CORRECTNESS, FULL_WEIGHT).build());
        });
    }
}
