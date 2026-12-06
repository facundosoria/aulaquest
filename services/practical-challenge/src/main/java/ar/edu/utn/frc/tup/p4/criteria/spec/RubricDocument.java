package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * A rubric as an author writes it, in JSON or YAML: the four base dimensions and a block of
 * configurable criteria. The schema is closed; every field has a fixed meaning.
 *
 * @param schemaVersion version of this schema, always 1 today
 * @param language language of the solutions the rubric scores
 * @param base the base dimensions
 * @param criteria the criteria block, or null for a rubric without criteria
 */
@SuppressWarnings("PMD.CommentSize")
public record RubricDocument(Integer schemaVersion, ProgrammingLanguage language, Base base, Criteria criteria) {

    /** The only schema version that exists. */
    public static final int SCHEMA_VERSION = 1;

    /**
     * The base block: the four dimensions the engine always had.
     *
     * @param presetName published preset the rubric is based on, or null for the default of the language
     * @param presetVersion exact version of the preset
     * @param weights points of the final grade of each base dimension
     * @param correctnessThreshold minimum correctness, 0 to 100; below it the other dimensions do not count
     * @param styleChecks style criteria to evaluate; null means the defaults of the language
     */
    public record Base(String presetName, Integer presetVersion, Weights weights, Integer correctnessThreshold,
            List<String> styleChecks) {
    }

    /**
     * Points of the final grade of each base dimension. Together with the block weight they add up to 100.
     *
     * @param correctness weight of correctness
     * @param performance weight of performance
     * @param complexity weight of complexity
     * @param style weight of style
     */
    public record Weights(Integer correctness, Integer performance, Integer complexity, Integer style) {
    }

    /**
     * The criteria block.
     *
     * @param blockWeight points of the final grade the whole block takes
     * @param pendingPolicy what the block does when a criterion could not be evaluated
     * @param items the criteria, in display order
     * @param applicabilityRevision revision of the catalog applicability the block was saved with; null for a block
     *        stored before the field, which keeps the applicability it had then
     */
    public record Criteria(Integer blockWeight, PendingPolicy pendingPolicy, List<Item> items,
            Integer applicabilityRevision) {

        /**
         * Block without a revision, as written before the field existed.
         * @param points points of the final grade the whole block takes
         * @param policy what the block does when a criterion could not be evaluated
         * @param entries the criteria, in display order
         */
        public Criteria(Integer points, PendingPolicy policy, List<Item> entries) {
            this(points, policy, entries, null);
        }
    }

    /**
     * One criterion of the block.
     *
     * @param criterionId id of the criterion in the catalog
     * @param enabled whether it counts; a disabled criterion is kept but ignored
     * @param importance level of importance; exclusive with the exact weight
     * @param exactWeight percentage of the block; exclusive with the importance
     * @param params the parameters, with the defaults filled in once normalized
     * @param component id of the component of the challenge composition the criterion measures, or null to measure
     *        every file with the language of the rubric, as before
     * @param componentRoot repository directory of the component; resolved by the server when the rubric is saved
     * @param componentLanguage language of the component; resolved by the server when the rubric is saved
     */
    public record Item(String criterionId, Boolean enabled, Importance importance, BigDecimal exactWeight,
            Map<String, Object> params, String component, String componentRoot, ProgrammingLanguage componentLanguage) {

        /**
         * An item that measures the whole solution, as every item written before components existed.
         * @param id id of the criterion in the catalog
         * @param counts whether it counts
         * @param level level of importance
         * @param weight percentage of the block
         * @param values the parameters
         */
        public Item(String id, Boolean counts, Importance level, BigDecimal weight, Map<String, Object> values) {
            this(id, counts, level, weight, values, null, null, null);
        }

        /**
         * Identity of the item inside the block: the criterion, and the component when it has one. The same
         * criterion can appear once for each component.
         * @return the key that must be unique in the block
         */
        public String key() {
            return component == null ? criterionId : criterionId + "__" + component;
        }

        /**
         * The language the criterion is measured with.
         * @param blockLanguage the language of the rubric
         * @return the language of the component, or the one of the rubric when the item has no component
         */
        public ProgrammingLanguage languageIn(ProgrammingLanguage blockLanguage) {
            return componentLanguage == null ? blockLanguage : componentLanguage;
        }
    }
}
