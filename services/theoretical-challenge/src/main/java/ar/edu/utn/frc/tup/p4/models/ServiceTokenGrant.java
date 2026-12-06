package ar.edu.utn.frc.tup.p4.models;

/**
 * Para que destino y que operacion se pide un token de servicio (HU23).
 *
 * <p>Es tambien la clave con la que se guarda el token: uno por destino, porque un token emitido para
 * otra audiencia el gateway lo rechaza con 403 ({@code invalid-audience}).</p>
 *
 * @param audience el id del servicio destino, por ejemplo {@code course-service}
 * @param scope    la operacion, tal como esta en el catalogo de users-service
 */
public record ServiceTokenGrant(String audience, String scope) {

    /**
     * Valida el pedido.
     *
     * @param audience el servicio destino
     * @param scope    la operacion
     * @throws IllegalArgumentException si falta alguno de los dos
     */
    public ServiceTokenGrant {
        if (audience == null || audience.isBlank() || scope == null || scope.isBlank()) {
            throw new IllegalArgumentException("un token de servicio necesita audiencia y scope");
        }
    }
}
