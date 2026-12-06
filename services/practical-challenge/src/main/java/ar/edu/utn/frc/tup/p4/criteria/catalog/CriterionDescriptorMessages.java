package ar.edu.utn.frc.tup.p4.criteria.catalog;

import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;

/**
 * Resolves localized automatic criterion names, descriptions and scoring guidance from
 * {@code criterion-descriptors_{es,en,pt}.properties}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CriterionDescriptorMessages {

    /** Base name of the properties bundle under {@code src/main/resources}. */
    private static final String BUNDLE_BASE_NAME = "criterion-descriptors";

    /** Property key suffix for criterion names. */
    private static final String NAME_SUFFIX = ".name";

    /** Property key suffix for criterion descriptions. */
    private static final String DESCRIPTION_SUFFIX = ".description";

    /** Property key suffix for criterion scoring guidance. */
    private static final String GUIDANCE_SUFFIX = ".scoring_guidance";

    /** Property key of the sentence shown while the AI has not graded a criterion yet. */
    private static final String PENDING_FEEDBACK_KEY = "ai.pending.feedback";

    /** All catalog criterion identifiers covered by the bundles. */
    public static final Set<String> CRITERION_IDS = Set.of(
            "short_functions", "single_responsibility", "clear_naming", "no_dead_code",
            "error_handling", "no_debug_code", "no_duplicated_code", "inheritance_polymorphism",
            "sql_no_select_star", "sql_explicit_joins", "sql_clear_aliases", "sql_required_clauses",
            "sql_forbidden_constructs", "required_endpoints", "student_tests", "text_count",
            "project_structure");

    /** All engine dimension identifiers covered by the bundles. */
    public static final Set<String> DIMENSION_IDS = Set.of(
            "CORRECTNESS", "COMPLEXITY", "STYLE", "EXECUTION", "PERFORMANCE", "SECURITY", "CUSTOM_CRITERIA");

    /** Loaded property bundles keyed by supported language ({@code es}, {@code en}, {@code pt}). */
    private static final Map<String, ResourceBundle> BUNDLES = Map.of(
            "es", loadBundle("es"),
            "en", loadBundle("en"),
            "pt", loadBundle("pt"));

    private CriterionDescriptorMessages() {
    }

    private static ResourceBundle loadBundle(String language) {
        return ResourceBundle.getBundle(BUNDLE_BASE_NAME, Locale.forLanguageTag(language),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    private static ResourceBundle bundle(String acceptLanguage) {
        return BUNDLES.getOrDefault(FeedbackLanguageResolver.resolveForRead(acceptLanguage), BUNDLES.get("es"));
    }

    /**
     * Returns the localized name of a catalog criterion.
     * @param criterionId stable criterion id
     * @param acceptLanguage raw {@code Accept-Language} header or language tag
     * @return localized name
     */
    public static String name(String criterionId, String acceptLanguage) {
        return bundle(acceptLanguage).getString(criterionId + NAME_SUFFIX);
    }

    /**
     * Returns the localized description of a catalog criterion.
     * @param criterionId stable criterion id
     * @param acceptLanguage raw {@code Accept-Language} header or language tag
     * @return localized description
     */
    public static String description(String criterionId, String acceptLanguage) {
        return bundle(acceptLanguage).getString(criterionId + DESCRIPTION_SUFFIX);
    }

    /**
     * Returns the localized scoring guidance of a catalog criterion.
     * @param criterionId stable criterion id
     * @param acceptLanguage raw {@code Accept-Language} header or language tag
     * @return localized 1-2 sentence scoring guidance
     */
    public static String scoringGuidance(String criterionId, String acceptLanguage) {
        return bundle(acceptLanguage).getString(criterionId + GUIDANCE_SUFFIX);
    }

    /**
     * Returns the fixed sentence that stands in for the feedback of an AI criterion that is still being graded.
     * @param acceptLanguage raw {@code Accept-Language} header or language tag, null for Spanish
     * @return localized sentence saying the AI is still grading and the grade updates by itself
     */
    public static String pendingFeedback(String acceptLanguage) {
        return bundle(acceptLanguage).getString(PENDING_FEEDBACK_KEY);
    }

    /**
     * Returns the localized description of an engine dimension, the sentence shown next to its score.
     * @param dimensionId dimension name, case-insensitive
     * @param acceptLanguage raw {@code Accept-Language} header or language tag
     * @return localized description
     */
    public static String dimensionDescription(String dimensionId, String acceptLanguage) {
        return bundle(acceptLanguage)
                .getString("dimension." + dimensionId.toUpperCase(Locale.ROOT) + DESCRIPTION_SUFFIX);
    }

    /**
     * Returns the localized description of a style criterion, used to compose the style dimension sentence.
     * @param styleCheckId style criterion id, exactly as in {@code StyleCheck}
     * @param acceptLanguage raw {@code Accept-Language} header or language tag
     * @return localized description
     */
    public static String styleCheckDescription(String styleCheckId, String acceptLanguage) {
        return bundle(acceptLanguage).getString("style_check." + styleCheckId + DESCRIPTION_SUFFIX);
    }

    /**
     * Resolves a localized message with its arguments, using the same bundle as the descriptors.
     * @param key message key of the bundle
     * @param acceptLanguage raw {@code Accept-Language} header or language tag
     * @param arguments arguments of the message
     * @return localized message
     */
    public static String message(String key, String acceptLanguage, Object... arguments) {
        return MessageFormat.format(bundle(acceptLanguage).getString(key), arguments);
    }

    /**
     * Resolves localized {@code (label, description, scoringGuidance)} for a deterministic criterion or engine
     * dimension identifier.
     * @param id criterion id or dimension name (case-insensitive for dimensions)
     * @param acceptLanguage raw {@code Accept-Language} header or language tag
     * @return localized texts when the identifier belongs to the catalog or dimensions
     */
    public static Optional<LocalizedDescriptor> findDeterministic(String id, String acceptLanguage) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        ResourceBundle messages = bundle(acceptLanguage);
        if (CRITERION_IDS.contains(id)) {
            return Optional.of(readDescriptor(messages, id));
        }
        String upper = id.toUpperCase(Locale.ROOT);
        if (DIMENSION_IDS.contains(upper)) {
            return Optional.of(readDescriptor(messages, "dimension." + upper));
        }
        String matchedCriterionId = findCriterionBySpanishName(id);
        return matchedCriterionId == null
                ? Optional.empty()
                : Optional.of(readDescriptor(messages, matchedCriterionId));
    }

    /**
     * Resolves the localized descriptor of a deterministic plan item, trying its pinned reference identity first,
     * then its logical item id and finally its (Spanish authoring) label.
     * @param refId pinned reference identity of the item, may be null
     * @param itemId logical criterion id of the item, may be null
     * @param label stored label of the item, may be null
     * @param acceptLanguage raw {@code Accept-Language} header or language tag, null for Spanish
     * @return localized texts when any of the identities belongs to the catalog or dimensions
     */
    public static Optional<LocalizedDescriptor> findDeterministic(String refId, String itemId, String label,
            String acceptLanguage) {
        return findDeterministic(refId, acceptLanguage)
                .or(() -> findDeterministic(itemId, acceptLanguage))
                .or(() -> findDeterministic(label, acceptLanguage));
    }

    private static LocalizedDescriptor readDescriptor(ResourceBundle messages, String prefix) {
        return new LocalizedDescriptor(
                messages.getString(prefix + NAME_SUFFIX),
                messages.getString(prefix + DESCRIPTION_SUFFIX),
                messages.getString(prefix + GUIDANCE_SUFFIX));
    }

    private static String findCriterionBySpanishName(String label) {
        ResourceBundle spanish = BUNDLES.get("es");
        for (String criterionId : CRITERION_IDS) {
            if (label.equals(spanish.getString(criterionId + NAME_SUFFIX))) {
                return criterionId;
            }
        }
        return null;
    }

    /**
     * Localized criterion metadata for a single language.
     * @param label localized criterion name
     * @param description localized criterion description
     * @param scoringGuidance localized 1-2 sentence full-score guidance
     */
    public record LocalizedDescriptor(String label, String description, String scoringGuidance) {
    }
}
