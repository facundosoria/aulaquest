package ar.edu.utn.frc.tup.p4.security;

/**
 * SEC-01 - Que hace el micro con un pedido cuyo origen de red no es el gateway.
 *
 * <p>Los tres modos siguen el mismo despliegue gradual que {@code authz.mode}: primero se mira, despues se corta.</p>
 */
public enum TrustedGatewayMode {

    /** No se mira el origen: dev y tests, donde no hay gateway. */
    OFF,

    /** Se deja pasar, pero queda en el log y en la metrica: para confirmar la IP del gateway antes de cortar. */
    REPORT,

    /** Se contesta 403 sin llegar a la cadena de seguridad. El modo de produccion. */
    ENFORCE
}
