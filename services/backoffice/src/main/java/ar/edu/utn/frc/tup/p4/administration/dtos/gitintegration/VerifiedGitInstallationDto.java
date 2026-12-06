package ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Verified GitHub App installation returned by Practical Challenges. The JSON
 * names are explicit because this is a cross-service wire contract.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class VerifiedGitInstallationDto {

    /** Installation id confirmed for the configured App. */
    @JsonProperty("installation_id")
    private Long installationId;

    /** Canonical account login of the organization. */
    @JsonProperty("organization")
    private String organization;

    /** Installation target type; only Organization is accepted. */
    @JsonProperty("target_type")
    private String targetType;
}
