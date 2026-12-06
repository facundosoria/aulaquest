package ar.edu.utn.frc.tup.p4.shared.integration.theoretical;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Gateway routes and credentials for Tema 04.
 * @param attemptCreationPath opening POST route
 * @param attemptProvisioningStatusPath opening confirmation GET route
 * @param attemptFinalizedPath delivery confirmation GET route
 * @param attemptCorrectionPath grade confirmation GET route
 * @param contentExistsPath content confirmation GET route
 * @param contentCopyPath marketplace copy POST route, proposal pending T1 agreement
 * @param contentCopyStatusPath marketplace copy confirmation GET route, proposal pending T1 agreement
 * @param serviceId token audience
 * @param scope service authorization scope
 * @param copyScope marketplace copy authorization scope, proposal pending T1 agreement
 * @param contentDescriptorPath marketplace content descriptor GET route (G09-HU46)
 * @param deactivationCheckPath Tema 04 engine deactivation check GET route
 */
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.theoretical-challenge")
public record TheoreticalChallengeGatewayProperties(
        String attemptCreationPath,
        String attemptProvisioningStatusPath,
        String attemptFinalizedPath,
        String attemptCorrectionPath,
        String contentExistsPath,
        String contentCopyPath,
        String contentCopyStatusPath,
        String serviceId,
        String scope,
        String copyScope,
        String contentDescriptorPath,
        String deactivationCheckPath) {
}
