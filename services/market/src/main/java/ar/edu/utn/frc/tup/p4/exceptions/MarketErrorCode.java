package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Single catalog of the stable codes Mercado emits (US-9515, issue #195).
 * The frontend picks its translated text by {@code code} only, so a constant
 * is never renamed or reused; one that stops being emitted is deprecated.
 * Business codes carry the {@code MARKET_} prefix; generic ones are shared
 * by every platform service with the same meaning and {@code params}.
 */
public enum MarketErrorCode {

    /** 403: the student is not enrolled in the course ({@code courseId}). */
    MARKET_STUDENT_NOT_ENROLLED,

    /**
     * 403: the cohort is not active, so its market is disabled
     * ({@code courseId}).
     */
    MARKET_COURSE_DISABLED,

    /** 403: the professor is not assigned to the course ({@code courseId}). */
    MARKET_PROFESSOR_NOT_ASSIGNED,

    /**
     * 403: the professor only has read access to the course
     * ({@code courseId}).
     */
    MARKET_PROFESSOR_READ_ONLY,

    /**
     * 403: changing an item status requires an administrative role
     * ({@code requiredRole}).
     */
    MARKET_STATUS_CHANGE_ADMIN_ONLY,

    /** 403: the order belongs to another student ({@code orderId}). */
    MARKET_ORDER_ACCESS_DENIED,

    /**
     * 404: the offer does not exist or is not in the course ({@code offerId},
     * {@code courseId}).
     */
    MARKET_OFFER_NOT_FOUND,

    /** 404: the offer is not available in the storefront ({@code offerId}). */
    MARKET_OFFER_NOT_AVAILABLE,

    /** 404: the order does not exist ({@code orderId}). */
    MARKET_ORDER_NOT_FOUND,

    /** 409: the offer is not published ({@code offerId}). */
    MARKET_OFFER_INACTIVE,

    /** 409: the offer has no stock left ({@code offerId}). */
    MARKET_OFFER_OUT_OF_STOCK,

    /** 409: the offer publication expired ({@code offerId}). */
    MARKET_OFFER_EXPIRED,

    /** 409: time-based boosts are disabled ({@code offerId}). */
    MARKET_TTL_BOOST_UNAVAILABLE,

    /**
     * 409: the student already owns the robot skin, or has a purchase of it in
     * flight ({@code skinId}).
     */
    MARKET_ROBOT_SKIN_ALREADY_OWNED,

    /** 409: the idempotency key was already used for another purchase. */
    MARKET_IDEMPOTENCY_KEY_CONFLICT,

    /** 409: invalid order state transition ({@code from}, {@code to}). */
    MARKET_ORDER_ILLEGAL_TRANSITION,

    /**
     * 409: the order cannot be cancelled because it is past the cancellable window
     * ({@code orderId}, {@code currentStatus}).
     */
    MARKET_ORDER_NOT_CANCELLABLE,

    /**
     * 422 and order outcome: the life purchase exceeds the cap
     * ({@code requestedLives}, {@code purchasableLives}, {@code maxLives}).
     */
    MARKET_LIFE_CAP_REACHED,

    /**
     * 400: new stock does not cover sold plus reserved units
     * ({@code unitsSold}, {@code reservedUnits}).
     */
    MARKET_STOCK_BELOW_COMMITTED,

    /**
     * 409: stock counters are inconsistent and must be reconciled
     * ({@code offerId}).
     */
    MARKET_STOCK_RECONCILE_REQUIRED,

    /**
     * 409: purchases are in flight while switching to finite stock
     * ({@code offerId}).
     */
    MARKET_STOCK_PURCHASES_IN_FLIGHT,

    /**
     * 409: the AI credits stock edit is not backed by free packages in the
     * linked LLM capacity pool ({@code offerId}, {@code packagesAvailable}).
     */
    MARKET_STOCK_UNBACKED,

    /** 400: an expired offer cannot be reactivated ({@code offerId}). */
    MARKET_OFFER_EXPIRED_NOT_REACTIVABLE,

    /** 409: a legacy deleted offer is read-only ({@code offerId}). */
    MARKET_OFFER_LEGACY_READ_ONLY,

    /**
     * Field code: the base template does not exist or is inactive
     * ({@code templateId}).
     */
    MARKET_TEMPLATE_NOT_FOUND,

    /**
     * Field code: the item type does not match the template ({@code expected},
     * {@code actual}).
     */
    MARKET_TEMPLATE_TYPE_MISMATCH,

    /** Field code: an explicit expiry and a TTL were both sent. */
    MARKET_EXPIRY_TTL_EXCLUSIVE,

    /**
     * Field code: the expiry is not in the future or not after the current one
     * ({@code currentExpiry}).
     */
    MARKET_EXPIRY_NOT_IN_FUTURE,

    /**
     * Field code: {@code unlimitedStock} and {@code totalStock} were both
     * sent.
     */
    MARKET_STOCK_MODE_EXCLUSIVE,

    /**
     * Field code: {@code from} is after {@code to} ({@code from}, {@code to}).
     */
    MARKET_DATE_RANGE_INVALID,

    /** Success: the purchase order was created and is being processed. */
    MARKET_ORDER_CREATED,

    /** Order outcome: rejected for insufficient coins. */
    MARKET_INSUFFICIENT_FUNDS,

    /** Order outcome: Accounting did not find the coin account. */
    MARKET_COIN_ACCOUNT_NOT_FOUND,

    /** Order outcome: the coin account is inactive. */
    MARKET_COIN_ACCOUNT_INACTIVE,

    /**
     * Order outcome: Accounting rejected the hold for a technical reason
     * ({@code holdReason}).
     */
    MARKET_HOLD_REJECTED,

    /** Order outcome: rejected without a recognized reason. */
    MARKET_PURCHASE_FAILED,

    /**
     * Order outcome: cancelled, the item was not credited and the coins were
     * returned.
     */
    MARKET_ITEM_PROVISION_FAILED,

    /**
     * Order outcome: cancelled, the item was credited but the coins were not
     * charged.
     */
    MARKET_HOLD_NOT_SETTLED,

    /** Order outcome: cancelled because it did not complete in time. */
    MARKET_CONFIRMATION_DEADLINE_EXCEEDED,

    /**
     * Order outcome: cancelled because the student's membership stopped being
     * valid during the saga (US-8403, DEC-021).
     */
    MARKET_MEMBERSHIP_NO_LONGER_VALID,

    /** Order outcome: the coin hold expired. */
    MARKET_HOLD_EXPIRED,

    /** Order outcome: coins were charged but the lives were not credited. */
    MARKET_SETTLED_UNCREDITED,

    /**
     * Field-level ({@code errors[]}, 400): the collective goal closes after
     * the maximum permitted duration ({@code maxDuration}, US-9465).
     */
    MARKET_GOAL_DURATION_EXCEEDED,

    /**
     * 400: a collective goal reward item must be a SHIELD or a PER_EXAM boost
     * (D28, US-9465); also carried in the {@code errors[]} entry.
     */
    MARKET_GOAL_REWARD_TYPE_NOT_ALLOWED,

    /** 404: the collective goal does not exist in the course or was deleted (US-9465). */
    MARKET_GOAL_NOT_FOUND,

    /**
     * 409: the goal edit or operation is not allowed in its current state or
     * would worsen the conditions after the first contribution (D12, optional
     * {@code field}, US-9465).
     */
    MARKET_GOAL_EDIT_NOT_ALLOWED,

    /** 409: the operation requires the collective goal to be OPEN (US-9465). */
    MARKET_GOAL_NOT_OPEN,

    /** 409: the collective goal already reached its target amount (US-9473). */
    MARKET_GOAL_ALREADY_FUNDED,

    /** 409: the student has a contribution waiting for Accounting (D15, US-9473). */
    MARKET_CONTRIBUTION_IN_PROGRESS,

    /** 409: the student reached the goal's per-student cap ({@code max}, US-9473). */
    MARKET_CONTRIBUTION_ABOVE_STUDENT_MAX,

    /** 409: the FIXED goal already has this student's contribution (US-9473). */
    MARKET_FIXED_CONTRIBUTION_ALREADY_MADE,

    /**
     * 400: the first contribution is below the goal minimum ({@code min},
     * D14, US-9473).
     */
    MARKET_CONTRIBUTION_BELOW_MINIMUM,

    /**
     * 400 and field code: the final phase of the auction does not fit the mode
     * (US-5347): missing or not positive in a visible puja, not shorter than
     * its duration, or informed in a blind one.
     */
    MARKET_AUCTION_FINAL_PHASE_INVALID,

    /**
     * 400 and field code: the minimum increment of the auction does not fit
     * (US-5347): not positive in a visible puja, or informed in a blind one.
     */
    MARKET_AUCTION_MIN_INCREMENT_INVALID,

    /** 404: the student has no confirmed bid in the auction (US-8396, Task-11470). */
    MARKET_AUCTION_OWN_BID_NOT_FOUND,

    /**
     * 400: the lot template of a launch is of a type an auction cannot carry,
     * like a life ({@code lot.template_id}, US-5347).
     */
    MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED,

    /** 404: the auction does not exist in the requested course (US-8394). */
    MARKET_AUCTION_NOT_FOUND,

    /**
     * 409: the operation is not allowed in the auction's current state
     * ({@code status}, optional {@code field}, US-8394).
     */
    MARKET_AUCTION_STATE_CONFLICT,

    /**
     * 409: the {@code version} sent in the body is not the auction's current
     * one; nothing changed ({@code currentVersion}, US-8394).
     */
    MARKET_AUCTION_VERSION_CONFLICT,

    /**
     * 409: the auction cannot be closed yet because a bid or bid increase is
     * still waiting for Accounting; nothing changed, retry in a few seconds
     * (US-8397).
     */
    MARKET_AUCTION_CLOSE_PENDING_BIDS,

    /**
     * 404: the chest does not exist in the course or was deleted
     * ({@code chestId}, {@code courseId}, US-12002).
     */
    MARKET_CHEST_NOT_FOUND,

    /**
     * 409: the operation is not allowed in the chest's current state, or a
     * published chest cannot change that field ({@code status}, optional
     * {@code field}, US-12002).
     */
    MARKET_CHEST_STATE_CONFLICT,

    /**
     * 409: the {@code version} sent to edit the chest is not its current one;
     * nothing changed ({@code currentVersion}, US-12002).
     */
    MARKET_CHEST_VERSION_CONFLICT,

    /**
     * 422: the student already has {@code maxPerStudent} purchases of the
     * chest in the current period ({@code chestId}, {@code maxPerStudent},
     * {@code period}, US-12004).
     */
    MARKET_CHEST_LIMIT_REACHED,

    /**
     * 400 field code: the scheduled start of the auction is not strictly in
     * the future ({@code scheduled_start_at}, US-8394).
     */
    MARKET_AUCTION_START_NOT_IN_FUTURE,

    /**
     * 400 field code: the scheduled auction would end after the cohort cutoff
     * ({@code scheduled_start_at}, {@code cutoff}, US-8394).
     */
    MARKET_AUCTION_ENDS_AFTER_COHORT,

    /** 409: bids require an auction whose persisted status is OPEN (US-8395). */
    MARKET_AUCTION_BID_NOT_OPEN,

    /** 409: bidding has not reached the auction's {@code starts_at} (US-8395). */
    MARKET_AUCTION_BID_NOT_STARTED,

    /** 409: bidding reached the auction's exclusive {@code ends_at} (US-8395). */
    MARKET_AUCTION_BID_ENDED,

    /** 400: a bid amount is required (US-8395). */
    MARKET_AUCTION_BID_AMOUNT_REQUIRED,

    /** 400: a bid amount must be strictly positive (US-8395). */
    MARKET_AUCTION_BID_AMOUNT_NOT_POSITIVE,

    /** 400: a bid amount has more than two decimal places (US-8395). */
    MARKET_AUCTION_BID_AMOUNT_SCALE_INVALID,

    /** 400: a bid amount does not fit NUMERIC(19,2) (US-8395). */
    MARKET_AUCTION_BID_AMOUNT_PRECISION_INVALID,

    /** 409: a first bid is below the auction base amount (US-8395). */
    MARKET_AUCTION_BID_BELOW_BASE,

    /** 409: a visible bid does not strictly exceed the best confirmed bid (US-8395). */
    MARKET_AUCTION_BID_NOT_ABOVE_BEST,

    /**
     * 409: a visible bid does not meet the increment over the best confirmed
     * bid (US-8395).
     */
    MARKET_AUCTION_BID_INCREMENT_NOT_MET,

    /**
     * 409: a visible improvement does not exceed the student's confirmed bid
     * (US-8395).
     */
    MARKET_AUCTION_BID_NOT_ABOVE_OWN,

    /**
     * 409: a sealed improvement does not meet the increment over the student's
     * bid (US-8395).
     */
    MARKET_AUCTION_BID_OWN_INCREMENT_NOT_MET,

    /**
     * 409: a final-phase bid does not meet the increment over the frozen
     * visible best (US-8396, DEC-014).
     */
    MARKET_AUCTION_BID_FINAL_PHASE_INCREMENT_NOT_MET,

    /**
     * 409: a final-phase bid is not allowed for a student who never bid in
     * the visible phase (US-8396).
     */
    MARKET_AUCTION_BID_FINAL_PHASE_NOT_ALLOWED,

    /** 403: the student is explicitly excluded from this auction (US-8395). */
    MARKET_AUCTION_BID_STUDENT_EXCLUDED,

    /** 409: another bid attempt by this student is still pending (US-8395). */
    MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS,

    /**
     * 409: only a blind auction allows withdrawing a confirmed bid
     * ({@code mode} tells the current one); a visible auction rejects it in
     * both its phases (US-8395, Task-8413).
     */
    MARKET_AUCTION_BID_WITHDRAWAL_MODE_NOT_ALLOWED,

    /**
     * 400: the auction asks to let a withdrawn student bid again
     * ({@code allow_rebid_after_withdrawal}) but it is not blind or its
     * losing bids pay, so nothing can be withdrawn in it.
     */
    MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID,

    /**
     * 409: the auction makes its losing bids pay their hold
     * ({@code losing_bids_pay}), so no bid can be withdrawn (DEC-048).
     */
    MARKET_AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY,

    /**
     * 409: the auction is not open or its window already passed, so nothing
     * can be withdrawn ({@code status}, {@code startsAt}, {@code endsAt}).
     */
    MARKET_AUCTION_BID_WITHDRAWAL_CLOSED,

    /**
     * 409: the student has no bid, or the bid is not in a withdrawable state
     * ({@code status} is the current one) (US-8395, Task-8413).
     */
    MARKET_AUCTION_BID_NOT_WITHDRAWABLE,

    /**
     * 503: a dependency did not answer ({@code dependency}, optional
     * {@code retryAfterSeconds}).
     */
    SERVICE_UNAVAILABLE,

    /** 400: invalid request; one entry per field in {@code errors[]}. */
    VALIDATION_ERROR,

    /** 403: insufficient role. */
    FORBIDDEN,

    /** 401: no validated identity headers. */
    UNAUTHENTICATED,

    /** 404: the route does not exist. */
    ROUTE_NOT_FOUND,

    /** 405: method not supported ({@code method}, {@code allowed}). */
    METHOD_NOT_ALLOWED,

    /** 415: content type not supported ({@code allowed}). */
    UNSUPPORTED_MEDIA_TYPE,

    /** 406: no representation matches the {@code Accept} header. */
    NOT_ACCEPTABLE,

    /** 500: any unexpected failure, without internal details. */
    INTERNAL_ERROR,

    /** Field code: the value is required. */
    VALIDATION_REQUIRED,

    /** Field code: the value is shorter than allowed ({@code min}). */
    VALIDATION_TOO_SHORT,

    /** Field code: the value is longer than allowed ({@code max}). */
    VALIDATION_TOO_LONG,

    /**
     * Field code: the value is outside the allowed range ({@code min},
     * {@code max}).
     */
    VALIDATION_OUT_OF_RANGE,

    /** Field code: the value has an invalid format or type. */
    VALIDATION_INVALID_FORMAT,

    /**
     * Field code: the value is not one of the accepted values
     * ({@code allowed}).
     */
    VALIDATION_INVALID_VALUE
}
