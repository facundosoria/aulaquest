package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** Tema 04 engine deactivation check response.
 * @param allowed whether the challenge may be archived
 * @param reasons reasons for refusal, if any
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TheoreticalDeactivationCheckResponse(Boolean allowed, List<String> reasons) {
    /** @return refusal reasons, or an empty list when absent */
    public List<String> safeReasons() {
        return reasons == null ? List.of() : List.copyOf(reasons);
    }
}
