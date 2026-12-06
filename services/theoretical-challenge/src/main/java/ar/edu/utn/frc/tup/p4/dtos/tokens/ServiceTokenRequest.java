package ar.edu.utn.frc.tup.p4.dtos.tokens;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * HU23: el pedido de un token {@code client_credentials} a {@code POST /api/users/public/auth/token}.
 *
 * <p>Los nombres son los que acepta users-service ({@code ClientCredentialsRequest} en {@code tpi-users},
 * {@code develop}), en snake_case como el resto del wire de la plataforma. {@code audience} es
 * obligatoria: sin ella users-service responde 400.</p>
 *
 * @param clientId     el id del cliente de servicio
 * @param clientSecret el secreto del cliente de servicio
 * @param grantType    siempre {@value #CLIENT_CREDENTIALS}
 * @param scope        la operacion que se va a hacer en el destino
 * @param audience     el servicio destino
 */
public record ServiceTokenRequest(@JsonProperty("client_id") String clientId,
                                  @JsonProperty("client_secret") String clientSecret,
                                  @JsonProperty("grant_type") String grantType,
                                  String scope,
                                  String audience) {

    /** El unico {@code grant_type} que acepta el endpoint. */
    public static final String CLIENT_CREDENTIALS = "client_credentials";

    /**
     * Arma el pedido {@code client_credentials}.
     *
     * @param clientId     el id del cliente de servicio
     * @param clientSecret el secreto del cliente de servicio
     * @param scope        la operacion
     * @param audience     el servicio destino
     * @return el pedido
     */
    public static ServiceTokenRequest clientCredentials(final String clientId, final String clientSecret,
                                                        final String scope, final String audience) {
        return new ServiceTokenRequest(clientId, clientSecret, CLIENT_CREDENTIALS, scope, audience);
    }

    /**
     * Sin el secreto: un record lo imprimiria entero en cualquier log o mensaje de error.
     *
     * @return el pedido con el secreto oculto
     */
    @Override
    public String toString() {
        return "ServiceTokenRequest[clientId=" + clientId + ", clientSecret=****, grantType=" + grantType
                + ", scope=" + scope + ", audience=" + audience + "]";
    }
}
