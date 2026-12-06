package ar.edu.utn.frc.tup.p4.security;

/**
 * Nombres de los headers de identidad que inyecta el gateway de la plataforma.
 *
 * <p>Estan centralizados para que no aparezcan escritos a mano en cada clase que
 * los lea: son un contrato con el G12 y si alguno cambia, cambia en un solo
 * lugar.</p>
 *
 * <p><strong>Leer antes de usarlos (CI-77):</strong> estos headers dicen
 * <em>quien afirma ser</em> el que llama, y no prueban que el request haya
 * entrado por el gateway. Vivimos en {@code backend_net} junto a los otros trece
 * servicios y cualquiera puede mandarlos a mano. Para las operaciones donde el
 * origen importa hace falta una prueba aparte, como la firma que se le exige al
 * G09 en HU16.</p>
 */
public final class IdentityHeaders {

    /** Si quien llama es una persona ({@code user}) o un microservicio ({@code service}). */
    public static final String PRINCIPAL_TYPE = "X-Principal-Type";

    /** Identificador del usuario, cuando el tipo es {@code user}. */
    public static final String USER_ID = "X-User-Id";

    /**
     * The organization UUID injected by the gateway from validated tenant context for users and services.
     */
    public static final String ORGANIZATION_ID = "X-Organization-Id";

    /** Roles del usuario, separados por coma. */
    public static final String USER_ROLES = "X-User-Roles";

    /** Identificador del microservicio, cuando el tipo es {@code service}. */
    public static final String SERVICE_ID = "X-Service-Id";

    /** Permisos del microservicio, separados por coma. */
    public static final String SERVICE_SCOPES = "X-Service-Scopes";

    /** Client id of an AI agent; the gateway sets it only from a signed agent token. */
    public static final String AGENT_CLIENT_ID = "X-Agent-Client-Id";

    /** Correlacion de la request a lo largo de toda la plataforma. */
    public static final String REQUEST_ID = "X-Request-Id";

    /** Valor de {@link #PRINCIPAL_TYPE} para una persona. */
    public static final String PRINCIPAL_TYPE_USER = "user";

    /** Valor de {@link #PRINCIPAL_TYPE} para un microservicio. */
    public static final String PRINCIPAL_TYPE_SERVICE = "service";

    private IdentityHeaders() {
    }
}
