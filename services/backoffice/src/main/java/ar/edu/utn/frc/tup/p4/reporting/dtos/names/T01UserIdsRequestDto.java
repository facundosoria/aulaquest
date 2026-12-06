package ar.edu.utn.frc.tup.p4.reporting.dtos.names;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;
import java.util.UUID;

/**
 * Body of the batch name lookup of users-service (T01),
 * POST /api/users/by-ids: 1 to 200 ids, in snake_case.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class T01UserIdsRequestDto {

    /** Users whose names are asked for. */
    @JsonProperty("user_ids")
    private List<UUID> userIds;
}
