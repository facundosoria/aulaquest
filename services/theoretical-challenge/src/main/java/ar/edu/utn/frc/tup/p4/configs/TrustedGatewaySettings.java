package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.TrustedGatewayMode;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * SEC-01 - De donde puede venir un pedido al puerto de trafico.
 *
 * <p>El contrato del gateway (SkillHub, {@code api-gateway-contract-for-services-behind-it}) dice que los headers
 * de identidad son confiables porque el gateway borra los que trae el cliente. Eso solo vale para lo que pasa por
 * el gateway: quien llega directo al micro los escribe a mano ({@code micro-on-the-tailscale-mesh}, "Safety").
 * La ACL de Tailscale es la primera barrera y no se puede verificar desde el repo; esta es la segunda, en el
 * micro.</p>
 *
 * <p>Sin {@code addresses} se confia en el host de {@code app.gateway-url}, que prod ya exige: es el mismo gateway
 * al que le pedimos los tokens, asi que un despliegue que hoy funciona no necesita una variable nueva.</p>
 *
 * @param mode       que hacer con un origen que no es el gateway
 * @param addresses  IPs, rangos CIDR o nombres de host del gateway; vacio = el host de {@code gatewayUrl}
 * @param gatewayUrl la direccion del gateway, {@code app.gateway-url}
 * @param refresh    cada cuanto se vuelve a resolver un nombre de host
 */
@ConfigurationProperties(prefix = "app.security.trusted-gateway")
public record TrustedGatewaySettings(TrustedGatewayMode mode, List<String> addresses, URI gatewayUrl,
                                     Duration refresh) {

    /**
     * Valida que haya de quien confiar cuando el modo mira el origen.
     *
     * @param mode       el modo
     * @param addresses  las direcciones declaradas
     * @param gatewayUrl la direccion del gateway
     * @param refresh    el intervalo de resolucion
     */
    public TrustedGatewaySettings {
        mode = mode == null ? TrustedGatewayMode.OFF : mode;
        addresses = addresses == null ? List.of()
                : addresses.stream().map(String::trim).filter(address -> !address.isEmpty()).toList();
        if (refresh == null || refresh.isNegative() || refresh.isZero()) {
            throw new IllegalArgumentException("app.security.trusted-gateway.refresh tiene que ser positivo");
        }
        if (mode != TrustedGatewayMode.OFF && addresses.isEmpty() && hostOf(gatewayUrl) == null) {
            throw new IllegalArgumentException("app.security.trusted-gateway.addresses (APP_TRUSTED_GATEWAY_ADDRESSES)"
                    + " o app.gateway-url (GATEWAY_URL) es obligatorio con el modo " + mode);
        }
    }

    /**
     * Las direcciones de confianza efectivas.
     *
     * @return las declaradas, o el host del gateway si no se declaro ninguna
     */
    public List<String> trustedSources() {
        if (!addresses.isEmpty()) {
            return addresses;
        }
        final String host = hostOf(gatewayUrl);
        return host == null ? List.of() : List.of(host);
    }

    private static String hostOf(final URI url) {
        if (url == null || url.getHost() == null || url.getHost().isBlank()) {
            return null;
        }
        final String host = url.getHost();
        // URI deja los corchetes de una IPv6 literal; IpAddressMatcher la espera sin ellos.
        return host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    }
}
