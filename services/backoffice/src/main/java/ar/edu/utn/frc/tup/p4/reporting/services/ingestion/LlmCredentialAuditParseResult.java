package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import lombok.Getter;

/** Outcome of reading a {@code llm.events} envelope as a credential audit event. */
@Getter
public final class LlmCredentialAuditParseResult {

    /** Classification of the envelope after parsing. */
    public enum Outcome {
        /** Supported {@code PROVIDER_CREDENTIAL_*} event with valid facts. */
        PARSED,
        /** Unrelated or out-of-scope event type that should not be projected here. */
        UNSUPPORTED,
        /** Supported {@code PROVIDER_CREDENTIAL_*} event with invalid payload. */
        INVALID
    }

    /** Classification of the parse attempt. */
    private final Outcome outcome;

    /** Parsed credential audit facts when {@link Outcome#PARSED}. */
    private final LlmCredentialAuditEvent event;

    /** Safe field-level rejection reason when {@link Outcome#INVALID}. */
    private final String reason;

    private LlmCredentialAuditParseResult(Outcome outcomeParam, LlmCredentialAuditEvent eventParam,
                                          String reasonParam) {
        this.outcome = outcomeParam;
        this.event = eventParam;
        this.reason = reasonParam;
    }

    /** Builds a valid parse result.
     * @param event normalized credential audit facts
     * @return parsed result */
    public static LlmCredentialAuditParseResult parsed(LlmCredentialAuditEvent event) {
        return new LlmCredentialAuditParseResult(Outcome.PARSED, event, null);
    }

    /** Builds an unsupported result for unrelated event types.
     * @return unsupported result */
    public static LlmCredentialAuditParseResult unsupported() {
        return new LlmCredentialAuditParseResult(Outcome.UNSUPPORTED, null, null);
    }

    /** Builds a safe rejection result for invalid payloads.
     * @param reason field-level diagnostic without payload values
     * @return invalid result */
    public static LlmCredentialAuditParseResult invalid(String reason) {
        return new LlmCredentialAuditParseResult(Outcome.INVALID, null, reason);
    }
}
