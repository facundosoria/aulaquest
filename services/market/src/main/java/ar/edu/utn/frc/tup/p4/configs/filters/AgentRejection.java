package ar.edu.utn.frc.tup.p4.configs.filters;

/**
 * One reason the agent guard refused a request: the field it concerns and a
 * stable {@code agent.*} code, the same family of codes the agent guards of
 * Cursos, Motor and Teoría answer with.
 *
 * @param field wire path of the field, or {@code body} for the whole request
 * @param code stable {@code agent.*} code
 */
@SuppressWarnings("PMD.CommentSize")
public record AgentRejection(String field, String code) {

    /** The body is not a JSON object. */
    public static final String BODY_INVALID = "agent.body_invalid";

    /** The body is larger than the guard buffers. */
    public static final String BODY_TOO_LARGE = "agent.body_too_large";

    /** The field is not part of what an agent may send. */
    public static final String FIELD_NOT_ALLOWED = "agent.field_not_allowed";

    /** The field has the wrong JSON type. */
    public static final String FIELD_INVALID = "agent.field_invalid";

    /** The text is longer than the agent limit. */
    public static final String TEXT_TOO_LONG = "agent.text_too_long";

    /** The amount is missing, not a number or not positive. */
    public static final String AMOUNT_INVALID = "agent.amount_invalid";

    /** The amount is above the agent limit. */
    public static final String AMOUNT_ABOVE_LIMIT = "agent.amount_above_limit";

    /** An agent offer is always created paused. */
    public static final String ACTIVE_NOT_ALLOWED = "agent.active_not_allowed";

    /** An agent goal is always created as a draft. */
    public static final String PUBLISH_NOT_ALLOWED = "agent.publish_not_allowed";

    /** An agent goal always refunds the contributions when it fails. */
    public static final String FORFEIT_NOT_ALLOWED = "agent.forfeit_not_allowed";

    /** An agent auction never charges the losing bids. */
    public static final String LOSING_BIDS_PAY_NOT_ALLOWED = "agent.losing_bids_pay_not_allowed";

    /** The item type is not one an agent may use (AI credits and coin boosts never are). */
    public static final String ITEM_TYPE_NOT_ALLOWED = "agent.item_type_not_allowed";

    /** The referenced template or offer does not exist in the cohort. */
    public static final String ITEM_REFERENCE_UNKNOWN = "agent.item_reference_unknown";

    /** A chest prize of an agent is always an item, never coins or XP. */
    public static final String REWARD_KIND_NOT_ALLOWED = "agent.reward_kind_not_allowed";

    /** A goal benefit of an agent is always an item, never an external promise. */
    public static final String BENEFIT_TYPE_NOT_ALLOWED = "agent.benefit_type_not_allowed";

    /** An agent offer always has a finite stock. */
    public static final String STOCK_REQUIRED = "agent.stock_required";

    /** An agent chest always limits the purchases per student. */
    public static final String PURCHASE_LIMIT_REQUIRED = "agent.purchase_limit_required";

    /** An item an agent proposes may never be usable in exams. */
    public static final String EXAMS_NOT_ALLOWED = "agent.exams_not_allowed";

    /** An agent chest always shows its probabilities to the students. */
    public static final String HIDDEN_PROBABILITIES_NOT_ALLOWED = "agent.hidden_probabilities_not_allowed";

    /** An agent chest needs at least one prize. */
    public static final String PRIZES_REQUIRED = "agent.prizes_required";

    /** An agent chest has more prizes than the agent limit. */
    public static final String TOO_MANY_PRIZES = "agent.too_many_prizes";

    /** The caller does not teach the cohort; answered as not found so it is not an existence oracle. */
    public static final String COHORT_NOT_FOUND = "agent.cohort_not_found";

    /** The caller only reads the cohort and cannot create in it. */
    public static final String COHORT_READ_ONLY = "agent.cohort_read_only";

    /** Cursos gave no decision on the membership; the guard fails closed. */
    public static final String MEMBERSHIP_UNAVAILABLE = "agent.membership_unavailable";

    /** The agent token was not granted the scope this route needs. */
    public static final String SCOPE_MISSING = "agent.scope_missing";

    /** The body of an agent creation is not JSON in UTF-8. */
    public static final String CONTENT_TYPE_UNSUPPORTED = "agent.content_type_unsupported";

    /** The request carries no valid organization. */
    public static final String ORGANIZATION_REQUIRED = "agent.organization_required";
}
