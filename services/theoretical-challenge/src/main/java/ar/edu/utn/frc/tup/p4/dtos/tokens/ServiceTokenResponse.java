package ar.edu.utn.frc.tup.p4.dtos.tokens;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * HU23: lo que responde users-service al pedir un token {@code client_credentials}.
 *
 * <p>Son los campos de {@code TokenController} en {@code tpi-users} ({@code develop}). {@code expires_in}
 * sale de la configuracion de users-service (5 minutos por defecto), y es lo que dice cuanto se puede
 * guardar el token.</p>
 *
 * @param accessToken el JWT que va en {@code Authorization: Bearer}
 * @param tokenType   siempre {@code Bearer}
 * @param expiresIn   cuantos segundos vale el token
 */
public record ServiceTokenResponse(@JsonProperty("access_token") String accessToken,
                                   @JsonProperty("token_type") String tokenType,
                                   @JsonProperty("expires_in") long expiresIn) {

    /**
     * Sin el token: un record lo imprimiria entero en cualquier log o mensaje de error.
     *
     * @return la respuesta con el token oculto
     */
    @Override
    public String toString() {
        return "ServiceTokenResponse[accessToken=****, tokenType=" + tokenType + ", expiresIn=" + expiresIn + "]";
    }
}
