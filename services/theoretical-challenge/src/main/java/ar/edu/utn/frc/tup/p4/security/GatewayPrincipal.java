package ar.edu.utn.frc.tup.p4.security;

import java.util.UUID;

/**
 * Quien dice ser el que esta haciendo la request, segun los headers del gateway.
 *
 * <p>Se expone como {@code principal} del {@code Authentication}, asi que un
 * controller puede pedirlo con {@code @AuthenticationPrincipal} en vez de volver
 * a leer los headers.</p>
 *
 * <p>The gateway injects {@code organizationId} in {@link IdentityHeaders#ORGANIZATION_ID}. It is {@code null}
 * for a platform account and for a missing or malformed header.</p>
 *
 * @param type           {@code user} o {@code service}, ver {@link IdentityHeaders#PRINCIPAL_TYPE}
 * @param id             el id del usuario o el del microservicio, segun el tipo
 * @param organizationId the organization's UUID, or {@code null}
 */
public record GatewayPrincipal(String type, String id, UUID organizationId) {

    /**
     * Indica si quien llama es una persona.
     *
     * @return true si el tipo es {@code user}
     */
    public boolean isUser() {
        return IdentityHeaders.PRINCIPAL_TYPE_USER.equals(type);
    }

    /**
     * Indica si quien llama es otro microservicio.
     *
     * @return true si el tipo es {@code service}
     */
    public boolean isService() {
        return IdentityHeaders.PRINCIPAL_TYPE_SERVICE.equals(type);
    }

    @Override
    public String toString() {
        return type + ":" + id;
    }
}
