package com.utn.tpi.roadmap.clients.auth;

/**
 * Puerto para obtener el token técnico propio de Roadmap.
 * Los clientes salientes indican el destino y el scope requerido, pero no
 * conocen clientId, secret, endpoint de emisión ni la caché de tokens.
 */
@FunctionalInterface
public interface TechnicalTokenProvider {

    /**
     * Obtiene un access token vigente para una llamada saliente.
     * @param target audience y scope contractuales del servicio destino
     * @return token sin el prefijo Bearer
     * @throws TechnicalTokenUnavailableException si no puede obtenerse
     */
    String accessToken(TechnicalTokenTarget target);

    /**
     * Token no vacío; audience o scope vacíos cuentan como no disponible.
     * @param audience servicio destino
     * @param scope permiso acordado con el destino
     * @return token sin el prefijo Bearer
     * @throws TechnicalTokenUnavailableException si no puede obtenerse
     */
    default String requireToken(String audience, String scope) {
        TechnicalTokenTarget target;
        try {
            target = new TechnicalTokenTarget(audience, scope);
        } catch (IllegalArgumentException e) {
            throw new TechnicalTokenUnavailableException(e.getMessage(), e);
        }
        String token = accessToken(target);
        if (token == null || token.isBlank()) {
            throw new TechnicalTokenUnavailableException("El proveedor devolvió un token vacío");
        }
        return token;
    }
}
