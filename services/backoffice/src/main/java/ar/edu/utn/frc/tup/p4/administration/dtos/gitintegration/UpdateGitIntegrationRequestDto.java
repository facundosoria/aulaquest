package ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request to enable or disable the integration. It is the only mutable field:
 * any other property, such as organization or installation_id, is rejected with a
 * 400. The explicit setter is needed because Spring Boot's mapper ignores unknown
 * properties by default, and {@code ignoreUnknown = false} does not override that.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateGitIntegrationRequestDto {

    /** New value of the on/off switch. */
    @NotNull(message = "enabled is required")
    private Boolean enabled;

    /**
     * Rejects every property other than {@code enabled}.
     * @param name name of the unexpected property
     * @param value its value, never used
     */
    @JsonAnySetter
    public void rejectUnknownProperty(String name, Object value) {
        throw new IllegalArgumentException("Only 'enabled' can be changed; a new installation is required to "
                + "change the organization or the installation");
    }
}
