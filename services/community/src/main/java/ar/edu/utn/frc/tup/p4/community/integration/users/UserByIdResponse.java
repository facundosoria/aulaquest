package ar.edu.utn.frc.tup.p4.community.integration.users;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One row of {@code POST /api/users/by-ids}. A {@code found=false} row only
 * carries {@code user_id}; {@code role} is not read here.
 * @param userId the requested id, echoed
 * @param found whether a non-deleted account has that id, in any status
 * @param firstNames given names
 * @param lastNames family names
 * @param accountStatus ACTIVE, PENDING_EMAIL, PENDING_COURSE or DEACTIVATED
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserByIdResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("found") boolean found,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("account_status") String accountStatus
) {
}
