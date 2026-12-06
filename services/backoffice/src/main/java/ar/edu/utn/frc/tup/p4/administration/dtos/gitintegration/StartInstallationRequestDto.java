package ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Optional body to start the installation of the GitHub App. The organization is
 * never accepted from the browser; the only navigation input is a relative
 * return path under the strict allowlist of the service.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StartInstallationRequestDto {

    /** Legacy GitHub login; deprecated and ignored as a source of authority. */
    private String organization;

    /** Relative route to return to after the callback; validated by the service. */
    @JsonProperty("return_path")
    private String returnPath;

    /**
     * Rejects every property other than the legacy organization and return_path.
     * @param name name of the unexpected property
     * @param value its value, never used
     */
    @JsonAnySetter
    public void rejectUnknownProperty(String name, Object value) {
        throw new IllegalArgumentException("Only 'return_path' can be sent; the organization comes from the Gateway");
    }
}
