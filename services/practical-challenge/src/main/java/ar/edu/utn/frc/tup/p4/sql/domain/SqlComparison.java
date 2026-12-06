package ar.edu.utn.frc.tup.p4.sql.domain;

import java.util.Map;

/** Comparison metadata used by feedback; the comparison algorithm lives only in Sandbox.
 * @param matches equivalence verdict
 * @param reason human-readable reason
 * @param code stable feedback reason
 * @param params safe visible parameters
 */
@SuppressWarnings("PMD.CommentSize")
public record SqlComparison(boolean matches, String reason, SqlFeedbackReason code, Map<String, Object> params) {
    /** @return matching metadata */
    public static SqlComparison same() {
        return new SqlComparison(true, null, SqlFeedbackReason.MATCH, Map.of());
    }

    /** Creates differing metadata.
     * @param reason explanation
     * @param code feedback reason
     * @param params safe parameters
     * @return comparison metadata
     */
    public static SqlComparison differs(String reason, SqlFeedbackReason code, Map<String, Object> params) {
        return new SqlComparison(false, reason, code, params);
    }
}
