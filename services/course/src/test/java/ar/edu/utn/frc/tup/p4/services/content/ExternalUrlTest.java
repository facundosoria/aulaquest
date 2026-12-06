package ar.edu.utn.frc.tup.p4.services.content;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Covers the validation of the URL of a link or an external video. */
class ExternalUrlTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com",
            "http://example.com/guia",
            "HTTPS://Example.com/Path?a=1&b=2#frag",
            "https://youtu.be/abc123",
            "https://www.youtube.com/watch?v=abc123",
            "https://drive.google.com/file/d/1abc/view",
            "http://localhost:8080/algo",
            "https://sub.example.com:8443/a/b"})
    void acceptsAnHttpOrHttpsAddressWithAHost(String url) {
        assertThat(ExternalUrl.validate(url)).isEqualTo(url);
    }

    @Test
    void trimsTheSurroundingSpaces() {
        assertThat(ExternalUrl.validate("  https://example.com/guia \n")).isEqualTo("https://example.com/guia");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    void rejectsABlankOrMissingUrl(String url) {
        assertRejected(url);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JaVaScRiPt:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "file:///etc/passwd",
            "ftp://example.com/archivo",
            "mailto:alguien@example.com",
            "//example.com/sin-esquema",
            "example.com/sin-esquema",
            "/ruta/relativa"})
    void rejectsAnySchemeThatIsNotHttpOrHttps(String url) {
        assertRejected(url);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://", "https:///sin-host", "https://:8080/x", "http://?q=1"})
    void rejectsAnAddressWithoutAHost(String url) {
        assertRejected(url);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://usuario@example.com/", "https://usuario:clave@example.com/"})
    void rejectsCredentialsEmbeddedInTheUrl(String url) {
        assertRejected(url);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://exa mple.com",
            "https://example.com/con espacio",
            "https://example.com/\u0000nulo",
            "https://example.com/linea\nnueva",
            "https://exa<mple.com"})
    void rejectsSpacesControlCharactersAndMalformedAddresses(String url) {
        assertRejected(url);
    }

    @Test
    void acceptsTheLongestUrlAndRejectsOneCharacterMore() {
        String prefix = "https://example.com/";
        String longest = prefix + "a".repeat(2048 - prefix.length());

        assertThat(ExternalUrl.validate(longest)).hasSize(2048);
        assertRejected(longest + "a");
    }

    private static void assertRejected(String url) {
        assertThatThrownBy(() -> ExternalUrl.validate(url)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
