package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.spec.Issues;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricReader;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;

import lombok.NoArgsConstructor;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Rebuilds the engine's {@link EvaluationProfile} from its persisted rubric.
 */
@Component
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class EvaluationProfileMapper {

    /**
     * Reads the stored criteria block, which is held as JSON next to the weight of its dimension.
     */
    private final RubricReader criteriaReader = new RubricReader();

    /**
     * Parses the stored criteria block.
     */
    private final RubricCodec codec = new RubricCodec();

    /**
     * Maps a stored profile and its weights to the engine's rubric. The id of
     * the rubric is the name of the stored profile.
     * @param profile the stored profile
     * @param weights the stored weight of each dimension
     * @return the rubric the engine scores with
     */
    public EvaluationProfile toProfile(EvaluationProfileEntity profile, List<ProfileDimensionWeightEntity> weights) {
        EvaluationProfile.EvaluationProfileBuilder builder = EvaluationProfile.builder()
                .id(profile.getName())
                .version(profile.getVersion())
                .language(profile.getLanguage())
                .sandboxImageId(profile.getSandboxImageId())
                .styleChecks(StyleCheck.fromStored(profile.getStyleChecks()))
                .correctnessThreshold(profile.getCorrectnessThreshold() == null
                        ? BigDecimal.ZERO
                        : BigDecimal.valueOf(profile.getCorrectnessThreshold()));
        for (ProfileDimensionWeightEntity weight : weights) {
            DimensionType dimension = DimensionType.valueOf(weight.getDimension());
            builder.weight(dimension, BigDecimal.valueOf(weight.getWeight()));
            if (dimension == DimensionType.CUSTOM_CRITERIA) {
                builder.criteria(storedCriteria(weight));
            }
        }
        return builder.build();
    }

    private RubricDocument.Criteria storedCriteria(ProfileDimensionWeightEntity weight) {
        Issues issues = new Issues();
        Object tree = codec.parse(weight.getParams(), RubricCodec.Format.JSON, issues);
        RubricDocument.Criteria criteria = tree == null ? null : criteriaReader.readCriteria(tree, issues);
        if (criteria == null || issues.hasErrors()) {
            throw new IllegalStateException("The stored criteria of the rubric cannot be read: "
                    + (issues.errors().isEmpty() ? "empty" : issues.errors().get(0).path()));
        }
        return criteria;
    }
}
