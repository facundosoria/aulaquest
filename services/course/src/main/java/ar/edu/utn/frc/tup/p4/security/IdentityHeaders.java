package ar.edu.utn.frc.tup.p4.security;

/**
 * Contrato de cabeceras del API Gateway. Este micro no inventa estos nombres:
 * los recibe ya validados. El gateway borra las cinco cabeceras de identidad
 * entrantes antes de inyectar las reales, asi que no hay constante agregada que
 * mantener: el micro nunca las elimina.
 */
public final class IdentityHeaders {

    /** Indica si el principal es una persona o un servicio. */
    public static final String PRINCIPAL_TYPE = "X-Principal-Type";

    /** Identificador del usuario autenticado. */
    public static final String USER_ID = "X-User-Id";

    /** Sesion del usuario autenticado, la misma que lleva su access token. */
    public static final String SESSION_ID = "X-Session-Id";

    /** Roles del usuario autenticado, separados por coma. */
    public static final String USER_ROLES = "X-User-Roles";

    /** Identificador del servicio autenticado. */
    public static final String SERVICE_ID = "X-Service-Id";

    /** Scopes del servicio autenticado, separados por coma. */
    public static final String SERVICE_SCOPES = "X-Service-Scopes";

    /** Client id of an AI agent; the gateway sets it only from a signed agent token. */
    public static final String AGENT_CLIENT_ID = "X-Agent-Client-Id";

    /** Comma-separated AI token scopes, copied by the gateway from its signed token. */
    public static final String AGENT_SCOPES = "X-Agent-Scopes";

    /** Identificador de correlacion que el gateway devuelve en la respuesta. */
    public static final String REQUEST_ID = "X-Request-Id";

    /** Token o secreto compartido inyectado por el API Gateway para validar su origen. */
    public static final String GATEWAY_TOKEN = "X-Gateway-Token";

    /** Cabecera alternativa de secreto compartido entre el Gateway y el servicio. */
    public static final String GATEWAY_SECRET = "X-Gateway-Secret";

    private IdentityHeaders() {
    }
}
