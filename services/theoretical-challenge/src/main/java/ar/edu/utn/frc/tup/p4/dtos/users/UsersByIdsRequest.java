package ar.edu.utn.frc.tup.p4.dtos.users;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * El cuerpo de {@code POST /api/users/by-ids}.
 *
 * @param userIds las personas a resolver, de 1 a 200
 */
public record UsersByIdsRequest(@JsonProperty("user_ids") List<UUID> userIds) {
}
