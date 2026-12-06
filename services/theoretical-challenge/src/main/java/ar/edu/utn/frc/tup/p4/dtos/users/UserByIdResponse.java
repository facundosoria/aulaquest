package ar.edu.utn.frc.tup.p4.dtos.users;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Una fila de {@code POST /api/users/by-ids}: una por id pedido, en el orden del pedido.
 *
 * @param userId    el id pedido
 * @param found     si hay una cuenta no borrada con ese id en la organizacion, en cualquier estado
 * @param firstNames los nombres, o null si no se encontro
 * @param lastNames los apellidos, o null si no se encontro
 */
public record UserByIdResponse(@JsonProperty("user_id") String userId, boolean found,
                               @JsonProperty("first_names") String firstNames,
                               @JsonProperty("last_names") String lastNames) {
}
