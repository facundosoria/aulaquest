package ar.edu.utn.frc.tup.p4.configs;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Origin check of the requests from the Gateway (US-03 T1). T01 confirmed
 * on 2026-10-06 that the Gateway sends no shared secret, signed header or
 * mTLS: trust relies on network isolation (Docker networks and the
 * per-group Tailscale ACL), so the secret stays empty on the platform. A
 * non-empty secret turns the check on as defense in depth.
 */
@Data
@NoArgsConstructor
@ConfigurationProperties(prefix = "app.security.gateway")
public class GatewayTrustProperties {

    /** Header that carries the shared secret when the check is on. */
    private String headerName = "X-Gateway-Auth";

    /** Shared secret; empty, as T01 decided, turns the check off. */
    private String sharedSecret = "";
}
