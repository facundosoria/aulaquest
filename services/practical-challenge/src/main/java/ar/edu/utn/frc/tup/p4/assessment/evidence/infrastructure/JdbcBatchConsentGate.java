package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.BatchConsentGate;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Reads the consent a session accepted and refuses the events it does not cover. */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class JdbcBatchConsentGate implements BatchConsentGate {

    /** Version reported for a batch that needs no particular consent. */
    private static final int NO_CONSENT_REQUIRED = 1;

    /** Shared datasource JDBC access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the gate.
     * @param evidenceJdbcTemplate shared datasource JDBC operations
     */
    public JdbcBatchConsentGate(JdbcTemplate evidenceJdbcTemplate) {
        this.jdbc = evidenceJdbcTemplate;
    }

    @Override
    public void require(UUID sessionId, AssessmentBatch batch) {
        int required = BatchConsentGate.requiredVersion(batch);
        if (required <= NO_CONSENT_REQUIRED) {
            return;
        }
        int accepted = acceptedVersion(sessionId);
        if (accepted < required) {
            throw new IllegalArgumentException(
                    "The batch has events that need consent version " + required + " or later");
        }
    }

    /**
     * The consent version recorded for a session.
     * @param sessionId the session
     * @return the version, 0 when none is recorded or it is not a number
     */
    int acceptedVersion(UUID sessionId) {
        return jdbc.queryForList("""
                SELECT consent_version FROM assessment_consents WHERE session_id = ?
                ORDER BY accepted_at DESC LIMIT 1
                """, String.class, sessionId).stream().findFirst().map(JdbcBatchConsentGate::parse).orElse(0);
    }

    private static int parse(String version) {
        try {
            return Integer.parseInt(version.strip());
        } catch (NumberFormatException notNumeric) {
            return 0;
        }
    }
}
