package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.spec.Issues;
import ar.edu.utn.frc.tup.p4.criteria.spec.NormalizedRubric;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.criteria.spec.ValidationOutcome;
import ar.edu.utn.frc.tup.p4.dtos.CriteriaView;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Bridges the stored rubric profiles and the rubric document: rebuilds the document of a stored
 * profile, validates it, and presents its criteria block with the weights the engine really uses.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CriteriaRubricSupport {

    /** Key of the applicability revision inside the stored criteria block. */
    private static final String REVISION_KEY = "applicability_revision";

    /**
     * Validator of rubric documents.
     */
    private final RubricValidator validator;

    /**
     * Reader and writer of rubric documents.
     */
    private final RubricCodec codec;

    /**
     * The closed catalog of criteria.
     */
    private final CriteriaCatalog catalog;

    /**
     * Rebuilds the document of a stored rubric.
     * @param profile the rubric as the engine reads it
     * @param presetName name of the preset the rubric is based on
     * @param presetVersion version of that preset
     * @return the document
     */
    public RubricDocument documentOf(EvaluationProfile profile, String presetName, int presetVersion) {
        RubricDocument.Weights weights = new RubricDocument.Weights(weight(profile, DimensionType.CORRECTNESS),
                weight(profile, DimensionType.PERFORMANCE), weight(profile, DimensionType.COMPLEXITY),
                weight(profile, DimensionType.STYLE));
        BigDecimal threshold = profile.getCorrectnessThreshold();
        List<String> styleChecks = Arrays.stream(StyleCheck.values())
                .filter(profile.getStyleChecks()::contains).map(StyleCheck::name).toList();
        RubricDocument.Base base = new RubricDocument.Base(presetName, presetVersion, weights,
                threshold == null ? null : threshold.setScale(0, RoundingMode.HALF_UP).intValue(), styleChecks);
        RubricDocument.Criteria criteria = profile.getCriteria() == null ? null : new RubricDocument.Criteria(
                weight(profile, DimensionType.CUSTOM_CRITERIA), profile.getCriteria().pendingPolicy(),
                profile.getCriteria().items(), profile.getCriteria().applicabilityRevision());
        return new RubricDocument(RubricDocument.SCHEMA_VERSION, profile.getLanguage(), base, criteria);
    }

    /**
     * Validates a document, as the one of a stored rubric.
     * @param document the document
     * @return the outcome
     */
    public ValidationOutcome validate(RubricDocument document) {
        return validate(document, false);
    }

    /**
     * Validates a document, as the one of a stored rubric.
     * @param document the document
     * @param refactoring whether it configures a refactoring challenge
     * @return the outcome
     */
    public ValidationOutcome validate(RubricDocument document, boolean refactoring) {
        return validator.validate(codec.toTree(frozen(document)), refactoring);
    }

    /**
     * Presents the criteria block of a rubric.
     * @param document the document of the rubric
     * @param normalized the validated rubric, or null if the stored document no longer validates
     * @return the block, or null when the rubric has no criteria
     */
    public CriteriaView viewOf(RubricDocument document, NormalizedRubric normalized) {
        RubricDocument.Criteria criteria = document.criteria();
        if (criteria == null) {
            return null;
        }
        List<CriteriaView.Item> items = new ArrayList<>();
        for (int index = 0; index < criteria.items().size(); index++) {
            RubricDocument.Item item = criteria.items().get(index);
            NormalizedRubric.ItemWeight weight = normalized == null ? null : normalized.effective().items().get(index);
            items.add(new CriteriaView.Item(item.criterionId(),
                    catalog.find(item.criterionId()).map(check -> check.descriptor().name()).orElse(item.criterionId()),
                    item.enabled(), item.importance() == null ? null : item.importance().name(), item.exactWeight(),
                    item.params(), applicability(item, document), weight == null ? null : weight.weightInBlock(),
                    weight == null ? null : weight.weightOfTotal(), item.component(),
                    item.componentLanguage() == null ? null : item.componentLanguage().name(),
                    applicabilityReason(item, document)));
        }
        return new CriteriaView(criteria.blockWeight(), criteria.pendingPolicy().name(), items);
    }

    /**
     * The criteria block as the JSON stored next to the weight of its dimension.
     * @param criteria the block
     * @return compact JSON with the keys of the schema
     */
    public String criteriaJson(RubricDocument.Criteria criteria) {
        return codec.toJson(codec.criteriaTree(criteria));
    }

    /**
     * The criteria block as it is stored when a rubric is saved. A block that does not say which applicability it
     * was written with is stamped with the current one, so it keeps scoring the same when the catalog grows; a
     * block that already carries a revision, as a stored one being saved again, keeps it.
     * @param criteria the block of the validated rubric
     * @return compact JSON with the keys of the schema and the revision
     */
    public String criteriaJsonForStorage(RubricDocument.Criteria criteria) {
        if (criteria.applicabilityRevision() != null) {
            return criteriaJson(criteria);
        }
        return criteriaJson(new RubricDocument.Criteria(criteria.blockWeight(), criteria.pendingPolicy(),
                criteria.items(), ApplicabilityRevision.CURRENT));
    }

    /**
     * Whether two stored criteria blocks are the same, ignoring the order of keys and the spacing the
     * database may have changed.
     * @param stored the JSON of the stored block, or null if the rubric has none
     * @param candidate the JSON of the new block, or null if it has none
     * @return true when both are absent or equal
     */
    public boolean sameCriteria(String stored, String candidate) {
        if (stored == null || candidate == null) {
            return stored == null && candidate == null;
        }
        Issues issues = new Issues();
        Object left = codec.parse(stored, RubricCodec.Format.JSON, issues);
        Object right = codec.parse(candidate, RubricCodec.Format.JSON, issues);
        if (left instanceof Map<?, ?> storedBlock && right instanceof Map<?, ?> candidateBlock
                && !storedBlock.containsKey(REVISION_KEY)) {
            // A block stored before the field does not change version just because the candidate carries the current revision.
            Map<Object, Object> withoutRevision = new java.util.LinkedHashMap<>(candidateBlock);
            withoutRevision.remove(REVISION_KEY);
            right = withoutRevision;
        }
        return left != null && left.equals(right);
    }

    /**
     * Writes a document as YAML.
     * @param document the document
     * @return the YAML text
     */
    public String yaml(RubricDocument document) {
        return codec.toYaml(document);
    }

    /**
     * Writes a document as an ordered tree, for JSON.
     * @param document the document
     * @return the tree
     */
    public Map<String, Object> tree(RubricDocument document) {
        return codec.toTree(document);
    }

    // A stored document without a revision keeps the applicability it had when it was saved, so it is validated
    // as a legacy one instead of being read with the catalog of today.
    private static RubricDocument frozen(RubricDocument document) {
        RubricDocument.Criteria criteria = document.criteria();
        if (criteria == null || criteria.applicabilityRevision() != null) {
            return document;
        }
        return new RubricDocument(document.schemaVersion(), document.language(), document.base(),
                new RubricDocument.Criteria(criteria.blockWeight(), criteria.pendingPolicy(), criteria.items(),
                        ApplicabilityRevision.LEGACY));
    }

    /**
     * What a partial criterion leaves out, or why a criterion does not apply to the language.
     * @param item the item of the rubric
     * @param document the rubric, which tells the language and the revision the support is read at
     * @return the reason in Spanish, empty when the criterion applies fully
     */
    public String applicabilityReason(RubricDocument.Item item, RubricDocument document) {
        Integer revision = document.criteria() == null ? null : document.criteria().applicabilityRevision();
        return applicabilityReason(item, document.language(), ApplicabilityRevision.ofStored(revision));
    }

    /**
     * What a partial criterion leaves out, or why a criterion does not apply to the language, read at one
     * applicability revision.
     * @param item the item of the rubric
     * @param language the language of the rubric
     * @param revision the applicability revision the weights were computed with
     * @return the reason in Spanish, empty when the criterion applies fully
     */
    public String applicabilityReason(RubricDocument.Item item, ProgrammingLanguage language, int revision) {
        return catalog.find(item.criterionId())
                .map(check -> check.descriptor().supportFor(item.languageIn(language), revision).reason())
                .orElse("");
    }

    private String applicability(RubricDocument.Item item, RubricDocument document) {
        Integer revision = document.criteria() == null ? null : document.criteria().applicabilityRevision();
        return catalog.find(item.criterionId())
                .map(check -> check.descriptor().supportFor(item.languageIn(document.language()), revision)
                        .applicability().name())
                .orElse("NOT_APPLICABLE");
    }

    private int weight(EvaluationProfile profile, DimensionType dimension) {
        return profile.weightOf(dimension).intValue();
    }
}
