package ar.edu.utn.frc.tup.p4.dtos.external;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * One row of the users roster lookup by id (POST /api/users/roster/by-ids), keeping
 * only what Courses reads from it. A row with {@code found} false carries only the id.
 *
 * @param userId the requested account id
 * @param found whether the organization has a non-deleted account with that id
 * @param firstNames given names of the account
 * @param lastNames family names of the account
 * @param email institutional email of the account, lowercase
 * @param legajo student number of the account, absent when it has none
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserRosterByIdDto(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("found") boolean found,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("email") String email,
        @JsonProperty("legajo") String legajo) {
}
