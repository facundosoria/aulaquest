package ar.edu.utn.frc.tup.p4.dtos.llm;

/**
 * Constants for the LLM order closure operation (tpi-llm#434).
 * Single place for paths, field names, error codes and reason codes.
 */
public final class LlmOrderClosureConstants {

    /** Path template for the closure endpoint relative to base path. */
    public static final String CLOSURE_PATH = "/orders/{orderId}/closure";

    /** Default contract version for closure. */
    public static final String DEFAULT_CONTRACT_VERSION = "b8-candidate-1";

    /** Request JSON field name for contract version. */
    public static final String FIELD_CONTRACT_VERSION = "contract_version";

    /** Request JSON field name for coin hold ID. */
    public static final String FIELD_HOLD_ID = "hold_id";

    /** Request JSON field name for closure reason. */
    public static final String FIELD_REASON = "reason";

    /** Response JSON field name for order ID. */
    public static final String FIELD_ORDER_ID = "order_id";

    /** Response JSON field name for reservation ID. */
    public static final String FIELD_RESERVATION_ID = "reservation_id";

    /** Response JSON field name for terminal state. */
    public static final String FIELD_STATE = "state";

    /** Response JSON field name for closure timestamp. */
    public static final String FIELD_CLOSED_AT = "closed_at";

    /** Closure reason when delivery blocked window expires. */
    public static final String REASON_DELIVERY_BLOCKED_TIMEOUT = "DELIVERY_BLOCKED_TIMEOUT";

    /** Terminal state indicating the order was closed without being delivered. */
    public static final String STATE_CLOSED_UNDELIVERED = "CLOSED_UNDELIVERED";

    /** Error code returned by LLM when the order was already delivered. */
    public static final String CODE_ORDER_ALREADY_DELIVERED = "order_already_delivered";

    /** Error code for a successful HTTP response that violates the closure contract. */
    public static final String CODE_INVALID_CLOSURE_RESPONSE = "invalid_closure_response";

    private LlmOrderClosureConstants() {
    }
}
