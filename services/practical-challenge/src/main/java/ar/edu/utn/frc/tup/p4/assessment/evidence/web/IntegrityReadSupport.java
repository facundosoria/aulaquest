package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.AttemptEnvironmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * The checks and the audit every teacher read of the integrity panel shares with the evidence read model: the
 * attempt must exist (another organization answers the same not found), the caller must teach its course, the
 * assessment environment must be enabled for it, and every read, granted or refused, leaves a row in the append-only
 * access audit.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class IntegrityReadSupport {

    /** Attempt lookup. */
    private final AttemptJpaRepository attempts;

    /** Access policy of TML-021. */
    private final EvidenceAccessPolicy accessPolicy;

    /** Append-only access audit of TML-023. */
    private final EvidenceAccessAuditService auditService;

    /** Environment mode of the attempt (SES-017). */
    private final AttemptEnvironmentModePort environmentMode;

    /** Master switch of the assessment environment (TML-026). */
    private final AssessmentProperties assessmentProperties;

    /** Source IP resolver. */
    private final ClientIpResolver clientIpResolver;

    /**
     * Authorizes one attempt read, auditing a refusal.
     * @param attemptId the attempt
     * @param callerId the gateway validated caller
     * @param authentication the caller authorities
     * @param request the request, for the audit
     * @param action the audit action of the read
     * @return the attempt
     */
    public AttemptEntity authorize(String attemptId, String callerId, Authentication authentication,
            HttpServletRequest request, String action) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> accessPolicy.missingResource(new EvidenceAttemptNotFoundException(attemptId)));
        if (!accessPolicy.canReadEvidence(callerId, authorities(authentication), attempt)) {
            auditService.denied(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication),
                    action, null, null, clientIpResolver.resolve(request)));
            throw new AssessmentAccessDeniedException();
        }
        if (!assessmentProperties.enabled()
                && environmentMode.modeOf(attemptId) != AttemptEnvironmentModePort.EnvironmentMode.ENVIRONMENT) {
            throw new AttemptEnvironmentDisabledException();
        }
        return attempt;
    }

    /**
     * Records a granted read.
     * @param attemptId the attempt
     * @param callerId the caller
     * @param authentication the caller authorities
     * @param request the request, for the source address
     * @param action the audit action of the read
     * @param items how many items the read returned
     */
    public void granted(String attemptId, String callerId, Authentication authentication,
            HttpServletRequest request, String action, int items) {
        auditService.granted(new EvidenceAccessAuditService.Read(attemptId, callerId, rolesOf(authentication), action,
                null, items, clientIpResolver.resolve(request)));
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(authority -> !"ROLE_PERSON".equals(authority)).collect(Collectors.toSet());
    }

    private String rolesOf(Authentication authentication) {
        return String.join(",", authorities(authentication));
    }
}
