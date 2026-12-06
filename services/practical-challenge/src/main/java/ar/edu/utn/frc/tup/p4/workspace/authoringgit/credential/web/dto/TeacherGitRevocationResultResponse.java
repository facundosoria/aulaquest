package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Actual effect of a revocation operation.
 *
 * @param revokedCount credentials newly revoked
 * @param cancelledBootstrapCount pending bootstraps newly cancelled
 */
public record TeacherGitRevocationResultResponse(
        @JsonProperty("revoked_count") int revokedCount,
        @JsonProperty("cancelled_bootstrap_count") int cancelledBootstrapCount) {
}
