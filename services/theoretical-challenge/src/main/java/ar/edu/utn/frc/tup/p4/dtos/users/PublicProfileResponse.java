package ar.edu.utn.frc.tup.p4.dtos.users;

import com.fasterxml.jackson.annotation.JsonProperty;

/** HU115: los campos de nombre que devuelve el perfil de Usuarios ({@code ProfileResponse}).
 * Usuarios no expone un nombre armado: se compone con los nombres y los apellidos (THE-001).
 *
 * @param firstNames los nombres del perfil, o null
 * @param lastNames  los apellidos del perfil, o null
 */
public record PublicProfileResponse(@JsonProperty("first_names") String firstNames,
                                    @JsonProperty("last_names") String lastNames) {
}
