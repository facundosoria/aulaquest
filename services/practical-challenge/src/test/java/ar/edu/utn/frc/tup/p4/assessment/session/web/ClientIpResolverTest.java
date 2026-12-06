package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Duration;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private final ClientIpResolver resolver = resolverFor("X-Forwarded-For");

    private static ClientIpResolver resolverFor(String header) {
        return new ClientIpResolver(new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:X", 10,
                Duration.ofHours(1), new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 20,
                        Duration.ofMinutes(2), Set.of(1),
                        new AssessmentProperties.RateLimit(10, Duration.ofMinutes(1), header))));
    }

    private static MockHttpServletRequest request(String headerName, String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
        if (value != null) {
            request.addHeader(headerName, value);
        }
        return request;
    }

    @Test
    void usesTheRightmostForwardedValueBecauseTheLeftOnesCanBeForged() {
        assertThat(resolver.resolve(request("X-Forwarded-For", "6.6.6.6, 203.0.113.9"))).isEqualTo("203.0.113.9");
    }

    @Test
    void aSingleValueIsTheSource() {
        assertThat(resolver.resolve(request("X-Forwarded-For", "203.0.113.9"))).isEqualTo("203.0.113.9");
    }

    @Test
    void skipsEmptyTrailingValues() {
        assertThat(resolver.resolve(request("X-Forwarded-For", "203.0.113.9, , "))).isEqualTo("203.0.113.9");
    }

    @Test
    void fallsBackToTheConnectionWhenTheHeaderIsMissingOrEmpty() {
        assertThat(resolver.resolve(request("X-Forwarded-For", null))).isEqualTo("10.0.0.1");
        assertThat(resolver.resolve(request("X-Forwarded-For", " , "))).isEqualTo("10.0.0.1");
    }

    @Test
    void readsTheConfiguredHeader() {
        ClientIpResolver custom = resolverFor("X-Real-Source");

        assertThat(custom.resolve(request("X-Real-Source", "198.51.100.7"))).isEqualTo("198.51.100.7");
        assertThat(custom.resolve(request("X-Forwarded-For", "198.51.100.7"))).isEqualTo("10.0.0.1");
    }

    @Test
    void aForgedHugeValueCannotInflateTheKeys() {
        String huge = "9".repeat(500);

        assertThat(resolver.resolve(request("X-Forwarded-For", huge))).hasSize(ClientIpResolver.MAX_LENGTH);
    }
}
