package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;

import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the {@code X-Assessment-Contract} header every public route must carry
 * (CON-200): {@code MAJOR.MINOR}, with a major the server supports (CON-900). A
 * missing or malformed header is refused like an unsupported one.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ContractVersionPolicy {

    /**
     * Contract version the desktop app sends since the 4-value AI policy ({@code ASSISTED}, {@code AGENT})
     * and {@code attempt_mode}. The negotiation is major-based, so every {@code 1.x} is still accepted.
     */
    public static final String CURRENT_VERSION = "1.1";

    /** Shape of the header value. */
    private static final Pattern VERSION = Pattern.compile("^(\\d{1,4})\\.(\\d{1,4})$");

    /** Module configuration. */
    private final AssessmentProperties properties;

    /**
     * Creates the policy.
     * @param assessmentProperties module configuration
     */
    public ContractVersionPolicy(AssessmentProperties assessmentProperties) {
        this.properties = assessmentProperties;
    }

    /**
     * Requires a supported contract version.
     * @param header the header value, possibly null
     * @throws UnsupportedContractVersionException when it is missing, malformed or of an unsupported major
     */
    public void require(String header) {
        Matcher matcher = header == null ? null : VERSION.matcher(header.trim());
        if (matcher == null || !matcher.matches()
                || !properties.session().supportedContractMajors().contains(Integer.valueOf(matcher.group(1)))) {
            throw new UnsupportedContractVersionException();
        }
    }
}
