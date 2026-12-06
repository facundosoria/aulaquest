package ar.edu.utn.frc.tup.p4.configs;

/**
 * Names and references of the error examples registered as OpenAPI
 * components in {@link SpringDocConfig}. Controllers use the references
 * so a typo cannot silently produce a dangling example.
 */
public final class OpenApiExamples {

    /**
     * Prefix every reference to a registered example starts with.
     */
    public static final String REFERENCE_PREFIX = "#/components/examples/";

    /**
     * Name of the 400 example.
     */
    public static final String BAD_REQUEST_400 = "BadRequest400Example";

    /**
     * Reference to the 400 example.
     */
    public static final String BAD_REQUEST_400_REF = REFERENCE_PREFIX + BAD_REQUEST_400;

    /**
     * Name of the 401 example.
     */
    public static final String UNAUTHORIZED_401 = "Unauthorized401Example";

    /**
     * Reference to the 401 example.
     */
    public static final String UNAUTHORIZED_401_REF = REFERENCE_PREFIX + UNAUTHORIZED_401;

    /**
     * Name of the 403 example.
     */
    public static final String FORBIDDEN_403 = "Forbidden403Example";

    /**
     * Reference to the 403 example.
     */
    public static final String FORBIDDEN_403_REF = REFERENCE_PREFIX + FORBIDDEN_403;

    /**
     * Name of the 403 course market disabled example.
     */
    public static final String COURSE_MARKET_DISABLED_403 = "CourseMarketDisabled403Example";

    /**
     * Reference to the 403 course market disabled example.
     */
    public static final String COURSE_MARKET_DISABLED_403_REF = REFERENCE_PREFIX + COURSE_MARKET_DISABLED_403;

    /**
     * Name of the 403 student not enrolled (or withdrawn) example.
     */
    public static final String STUDENT_NOT_ENROLLED_403 = "StudentNotEnrolled403Example";

    /**
     * Reference to the 403 student not enrolled (or withdrawn) example.
     */
    public static final String STUDENT_NOT_ENROLLED_403_REF = REFERENCE_PREFIX + STUDENT_NOT_ENROLLED_403;

    /**
     * Name of the 403 professor not assigned to the course example (US-5347).
     */
    public static final String PROFESSOR_NOT_ASSIGNED_403 = "ProfessorNotAssigned403Example";

    /**
     * Reference to the 403 professor not assigned to the course example (US-5347).
     */
    public static final String PROFESSOR_NOT_ASSIGNED_403_REF = REFERENCE_PREFIX + PROFESSOR_NOT_ASSIGNED_403;

    /**
     * Name of the 403 read-only professor example (US-5347).
     */
    public static final String PROFESSOR_READ_ONLY_403 = "ProfessorReadOnly403Example";

    /**
     * Reference to the 403 read-only professor example (US-5347).
     */
    public static final String PROFESSOR_READ_ONLY_403_REF = REFERENCE_PREFIX + PROFESSOR_READ_ONLY_403;

    /**
     * Name of the 400 auction duration out of range example (US-5347).
     */
    public static final String AUCTION_DURATION_OUT_OF_RANGE_400 = "AuctionDurationOutOfRange400Example";

    /**
     * Reference to the 400 auction duration out of range example (US-5347).
     */
    public static final String AUCTION_DURATION_OUT_OF_RANGE_400_REF =
            REFERENCE_PREFIX + AUCTION_DURATION_OUT_OF_RANGE_400;

    /**
     * Name of the 400 auction final phase invalid example (US-5347).
     */
    public static final String AUCTION_FINAL_PHASE_INVALID_400 = "AuctionFinalPhaseInvalid400Example";

    /**
     * Reference to the 400 auction final phase invalid example (US-5347).
     */
    public static final String AUCTION_FINAL_PHASE_INVALID_400_REF =
            REFERENCE_PREFIX + AUCTION_FINAL_PHASE_INVALID_400;

    /**
     * Name of the 400 auction minimum increment invalid example (US-5347).
     */
    public static final String AUCTION_MIN_INCREMENT_INVALID_400 = "AuctionMinIncrementInvalid400Example";

    /**
     * Reference to the 400 auction minimum increment invalid example (US-5347).
     */
    public static final String AUCTION_MIN_INCREMENT_INVALID_400_REF =
            REFERENCE_PREFIX + AUCTION_MIN_INCREMENT_INVALID_400;

    /**
     * Name of the 400 auction re-bid after withdrawal invalid example.
     */
    public static final String AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400 =
            "AuctionRebidAfterWithdrawalInvalid400Example";

    /**
     * Reference to the 400 auction re-bid after withdrawal invalid example.
     */
    public static final String AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400_REF =
            REFERENCE_PREFIX + AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400;

    /**
     * Name of the 400 auction offer type not allowed example (US-5347).
     */
    public static final String AUCTION_OFFER_TYPE_NOT_ALLOWED_400 = "AuctionOfferTypeNotAllowed400Example";

    /**
     * Reference to the 400 auction offer type not allowed example (US-5347).
     */
    public static final String AUCTION_OFFER_TYPE_NOT_ALLOWED_400_REF =
            REFERENCE_PREFIX + AUCTION_OFFER_TYPE_NOT_ALLOWED_400;

    /**
     * Name of the 404 example.
     */
    public static final String NOT_FOUND_404 = "NotFound404Example";

    /**
     * Reference to the 404 example.
     */
    public static final String NOT_FOUND_404_REF = REFERENCE_PREFIX + NOT_FOUND_404;

    /**
     * Name of the 409 example.
     */
    public static final String CONFLICT_409 = "Conflict409Example";

    /**
     * Reference to the 409 example.
     */
    public static final String CONFLICT_409_REF = REFERENCE_PREFIX + CONFLICT_409;

    /**
     * Name of the 409 order not cancellable example (US-9733).
     */
    public static final String ORDER_NOT_CANCELLABLE_409 = "OrderNotCancellable409Example";

    /**
     * Reference to the 409 order not cancellable example (US-9733).
     */
    public static final String ORDER_NOT_CANCELLABLE_409_REF = REFERENCE_PREFIX + ORDER_NOT_CANCELLABLE_409;

    /**
     * Name of the 400 contribution below the goal minimum example (US-9473).
     */
    public static final String CONTRIBUTION_BELOW_MINIMUM_400 = "ContributionBelowMinimum400Example";

    /**
     * Reference to the 400 contribution below the goal minimum example (US-9473).
     */
    public static final String CONTRIBUTION_BELOW_MINIMUM_400_REF = REFERENCE_PREFIX + CONTRIBUTION_BELOW_MINIMUM_400;

    /**
     * Name of the 404 collective goal not found example (US-9473).
     */
    public static final String GOAL_NOT_FOUND_404 = "GoalNotFound404Example";

    /**
     * Reference to the 404 collective goal not found example (US-9473).
     */
    public static final String GOAL_NOT_FOUND_404_REF = REFERENCE_PREFIX + GOAL_NOT_FOUND_404;

    /**
     * Name of the 400 invalid chest parameters example (US-12002).
     */
    public static final String CHEST_INVALID_PARAMETERS_400 = "ChestInvalidParameters400Example";

    /**
     * Reference to the 400 invalid chest parameters example (US-12002).
     */
    public static final String CHEST_INVALID_PARAMETERS_400_REF = REFERENCE_PREFIX + CHEST_INVALID_PARAMETERS_400;

    /**
     * Name of the 404 chest not found example (US-12002).
     */
    public static final String CHEST_NOT_FOUND_404 = "ChestNotFound404Example";

    /**
     * Reference to the 404 chest not found example (US-12002).
     */
    public static final String CHEST_NOT_FOUND_404_REF = REFERENCE_PREFIX + CHEST_NOT_FOUND_404;

    /**
     * Name of the 409 chest state conflict example (US-12002).
     */
    public static final String CHEST_STATE_CONFLICT_409 = "ChestStateConflict409Example";

    /**
     * Reference to the 409 chest state conflict example (US-12002).
     */
    public static final String CHEST_STATE_CONFLICT_409_REF = REFERENCE_PREFIX + CHEST_STATE_CONFLICT_409;

    /**
     * Name of the 409 chest version conflict example (US-12002).
     */
    public static final String CHEST_VERSION_CONFLICT_409 = "ChestVersionConflict409Example";

    /**
     * Reference to the 409 chest version conflict example (US-12002).
     */
    public static final String CHEST_VERSION_CONFLICT_409_REF = REFERENCE_PREFIX + CHEST_VERSION_CONFLICT_409;

    /**
     * Name of the 409 goal not open example (US-9473).
     */
    public static final String GOAL_NOT_OPEN_409 = "GoalNotOpen409Example";

    /**
     * Reference to the 409 goal not open example (US-9473).
     */
    public static final String GOAL_NOT_OPEN_409_REF = REFERENCE_PREFIX + GOAL_NOT_OPEN_409;

    /**
     * Name of the 409 goal already funded example (US-9473).
     */
    public static final String GOAL_ALREADY_FUNDED_409 = "GoalAlreadyFunded409Example";

    /**
     * Reference to the 409 goal already funded example (US-9473).
     */
    public static final String GOAL_ALREADY_FUNDED_409_REF = REFERENCE_PREFIX + GOAL_ALREADY_FUNDED_409;

    /**
     * Name of the 409 contribution in progress example (US-9473).
     */
    public static final String CONTRIBUTION_IN_PROGRESS_409 = "ContributionInProgress409Example";

    /**
     * Reference to the 409 contribution in progress example (US-9473).
     */
    public static final String CONTRIBUTION_IN_PROGRESS_409_REF = REFERENCE_PREFIX + CONTRIBUTION_IN_PROGRESS_409;

    /**
     * Name of the 409 contribution above the student max example (US-9473).
     */
    public static final String CONTRIBUTION_ABOVE_STUDENT_MAX_409 = "ContributionAboveStudentMax409Example";

    /**
     * Reference to the 409 contribution above the student max example (US-9473).
     */
    public static final String CONTRIBUTION_ABOVE_STUDENT_MAX_409_REF =
            REFERENCE_PREFIX + CONTRIBUTION_ABOVE_STUDENT_MAX_409;

    /**
     * Name of the 409 fixed contribution already made example (US-9473).
     */
    public static final String FIXED_CONTRIBUTION_ALREADY_MADE_409 = "FixedContributionAlreadyMade409Example";

    /**
     * Reference to the 409 fixed contribution already made example (US-9473).
     */
    public static final String FIXED_CONTRIBUTION_ALREADY_MADE_409_REF =
            REFERENCE_PREFIX + FIXED_CONTRIBUTION_ALREADY_MADE_409;

    /**
     * Name of the 409 contribution idempotency key conflict example (US-9473).
     */
    public static final String CONTRIBUTION_IDEMPOTENCY_CONFLICT_409 = "ContributionIdempotencyConflict409Example";

    /**
     * Reference to the 409 contribution idempotency key conflict example (US-9473).
     */
    public static final String CONTRIBUTION_IDEMPOTENCY_CONFLICT_409_REF =
            REFERENCE_PREFIX + CONTRIBUTION_IDEMPOTENCY_CONFLICT_409;

    /**
     * Name of the 422 example.
     */
    public static final String UNPROCESSABLE_ENTITY_422 = "UnprocessableEntity422Example";

    /**
     * Reference to the 422 example.
     */
    public static final String UNPROCESSABLE_ENTITY_422_REF = REFERENCE_PREFIX + UNPROCESSABLE_ENTITY_422;

    /**
     * Name of the 500 example.
     */
    public static final String INTERNAL_ERROR_500 = "InternalError500Example";

    /**
     * Reference to the 500 example.
     */
    public static final String INTERNAL_ERROR_500_REF = REFERENCE_PREFIX + INTERNAL_ERROR_500;

    /**
     * Name of the 503 example.
     */
    public static final String SERVICE_UNAVAILABLE_503 = "ServiceUnavailable503Example";

    /**
     * Reference to the 503 example.
     */
    public static final String SERVICE_UNAVAILABLE_503_REF = REFERENCE_PREFIX + SERVICE_UNAVAILABLE_503;

    /** Name of the 403 persisted auction-bid exclusion example. */
    public static final String AUCTION_BID_EXCLUDED_403 = "AuctionBidExcluded403Example";

    /** Reference to the 403 persisted auction-bid exclusion example. */
    public static final String AUCTION_BID_EXCLUDED_403_REF = REFERENCE_PREFIX + AUCTION_BID_EXCLUDED_403;

    /** Name of the 409 pending auction-bid attempt example. */
    public static final String AUCTION_BID_PENDING_409 = "AuctionBidPending409Example";

    /** Reference to the 409 pending auction-bid attempt example. */
    public static final String AUCTION_BID_PENDING_409_REF = REFERENCE_PREFIX + AUCTION_BID_PENDING_409;

    /** Name of the 409 auction-bid idempotency conflict example. */
    public static final String AUCTION_BID_IDEMPOTENCY_CONFLICT_409 = "AuctionBidIdempotencyConflict409Example";

    /** Reference to the 409 auction-bid idempotency conflict example. */
    public static final String AUCTION_BID_IDEMPOTENCY_CONFLICT_409_REF =
            REFERENCE_PREFIX + AUCTION_BID_IDEMPOTENCY_CONFLICT_409;

    /** Name of the 409 below-base auction-bid example. */
    public static final String AUCTION_BID_BELOW_BASE_409 = "AuctionBidBelowBase409Example";

    /** Reference to the 409 below-base auction-bid example. */
    public static final String AUCTION_BID_BELOW_BASE_409_REF = REFERENCE_PREFIX + AUCTION_BID_BELOW_BASE_409;

    /** Name of the 409 withdrawal-in-a-visible-auction example. */
    public static final String AUCTION_BID_WITHDRAWAL_MODE_409 = "AuctionBidWithdrawalMode409Example";

    /** Reference to the 409 withdrawal-in-a-visible-auction example. */
    public static final String AUCTION_BID_WITHDRAWAL_MODE_409_REF =
            REFERENCE_PREFIX + AUCTION_BID_WITHDRAWAL_MODE_409;

    /** Name of the 409 withdrawal-when-losing-bids-pay example (DEC-048). */
    public static final String AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY_409 =
            "AuctionBidWithdrawalLosingBidsPay409Example";

    /** Reference to the 409 withdrawal-when-losing-bids-pay example. */
    public static final String AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY_409_REF =
            REFERENCE_PREFIX + AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY_409;

    /** Name of the 409 withdrawal-outside-the-window example. */
    public static final String AUCTION_BID_WITHDRAWAL_CLOSED_409 = "AuctionBidWithdrawalClosed409Example";

    /** Reference to the 409 withdrawal-outside-the-window example. */
    public static final String AUCTION_BID_WITHDRAWAL_CLOSED_409_REF =
            REFERENCE_PREFIX + AUCTION_BID_WITHDRAWAL_CLOSED_409;

    /** Name of the 409 non-withdrawable auction-bid example. */
    public static final String AUCTION_BID_NOT_WITHDRAWABLE_409 = "AuctionBidNotWithdrawable409Example";

    /** Reference to the 409 non-withdrawable auction-bid example. */
    public static final String AUCTION_BID_NOT_WITHDRAWABLE_409_REF =
            REFERENCE_PREFIX + AUCTION_BID_NOT_WITHDRAWABLE_409;

    /** Name of the 404 own bid not found example. */
    public static final String AUCTION_OWN_BID_NOT_FOUND_404 = "AuctionOwnBidNotFound404Example";

    /** Reference to the 404 own bid not found example. */
    public static final String AUCTION_OWN_BID_NOT_FOUND_404_REF = REFERENCE_PREFIX + AUCTION_OWN_BID_NOT_FOUND_404;

    /** Name of the 409 final phase increment not met example. */
    public static final String AUCTION_BID_FINAL_PHASE_INCREMENT_409 = "AuctionBidFinalPhaseIncrementNotMet409Example";

    /** Reference to the 409 final phase increment not met example. */
    public static final String AUCTION_BID_FINAL_PHASE_INCREMENT_409_REF = REFERENCE_PREFIX + AUCTION_BID_FINAL_PHASE_INCREMENT_409;

    /** Name of the 409 final phase not allowed example. */
    public static final String AUCTION_BID_FINAL_PHASE_NOT_ALLOWED_409 = "AuctionBidFinalPhaseNotAllowed409Example";

    /** Reference to the 409 final phase not allowed example. */
    public static final String AUCTION_BID_FINAL_PHASE_NOT_ALLOWED_409_REF = REFERENCE_PREFIX + AUCTION_BID_FINAL_PHASE_NOT_ALLOWED_409;

    private OpenApiExamples() {
    }
}
