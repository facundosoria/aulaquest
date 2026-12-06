package ar.edu.utn.frc.tup.p4.reporting.dtos.names;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One row of the answer of users-service (T01) to POST /api/users/by-ids,
 * read in snake_case. A row with found false carries only the id; the role
 * and the account status are not read.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T01UserByIdDto {

    /** User the row is about. */
    @JsonProperty("user_id")
    private String userId;

    /** Whether the account exists, in any status. */
    private boolean found;

    /** First names; absent when the user was not found. */
    @JsonProperty("first_names")
    private String firstNames;

    /** Last names; absent when the user was not found. */
    @JsonProperty("last_names")
    private String lastNames;
}
