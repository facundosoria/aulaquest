package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.TrustedGatewayMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SEC-01 - De quien se confia y cuando falta configuracion. */
class TrustedGatewaySettingsTest {

    /** El intervalo de resolucion. */
    private static final Duration REFRESH = Duration.ofMinutes(1);

    @Test
    @DisplayName("SEC-01: sin direcciones se confia en el host de GATEWAY_URL")
    void fallsBackToGatewayHost() {
        final TrustedGatewaySettings settings = new TrustedGatewaySettings(TrustedGatewayMode.ENFORCE, List.of(),
                URI.create("http://api-gateway:8080"), REFRESH);
        assertThat(settings.trustedSources()).containsExactly("api-gateway");
    }

    @Test
    @DisplayName("SEC-01: una IPv6 literal en GATEWAY_URL se usa sin corchetes")
    void ipv6GatewayHostLosesBrackets() {
        final TrustedGatewaySettings settings = new TrustedGatewaySettings(TrustedGatewayMode.ENFORCE, null,
                URI.create("http://[fd00::10]:8080"), REFRESH);
        assertThat(settings.trustedSources()).containsExactly("fd00::10");
    }

    @Test
    @DisplayName("SEC-01: las direcciones declaradas ganan y se descartan las vacias")
    void declaredAddressesWin() {
        final TrustedGatewaySettings settings = new TrustedGatewaySettings(TrustedGatewayMode.REPORT,
                Arrays.asList(" 10.0.0.1 ", "", "100.64.0.0/10"), URI.create("http://api-gateway:8080"), REFRESH);
        assertThat(settings.trustedSources()).containsExactly("10.0.0.1", "100.64.0.0/10");
    }

    @Test
    @DisplayName("SEC-01: con un modo que mira el origen y sin gateway ni direcciones no arranca")
    void requiresSomeoneToTrust() {
        assertThatThrownBy(() -> new TrustedGatewaySettings(TrustedGatewayMode.ENFORCE, List.of(), URI.create(""),
                REFRESH)).hasMessageContaining("APP_TRUSTED_GATEWAY_ADDRESSES");
    }

    @Test
    @DisplayName("SEC-01: off arranca sin nada y es el default")
    void offNeedsNothing() {
        final TrustedGatewaySettings settings = new TrustedGatewaySettings(null, null, null, REFRESH);
        assertThat(settings.mode()).isEqualTo(TrustedGatewayMode.OFF);
        assertThat(settings.trustedSources()).isEmpty();
    }

    @Test
    @DisplayName("SEC-01: el refresh tiene que ser positivo")
    void refreshMustBePositive() {
        assertThatThrownBy(() -> new TrustedGatewaySettings(TrustedGatewayMode.OFF, List.of(), null, Duration.ZERO))
                .hasMessageContaining("refresh");
    }
}
