package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class TeacherGitSourceResolverTest {
    private final TeacherGitSourceResolver resolver = new TeacherGitSourceResolver(
            new TeacherGitCredentialProperties(null, null, "", null));

    @Test
    void fallsBackToTheConnectionForMissingOrEmptyHeaders() {
        MockHttpServletRequest request = request();
        assertThat(resolver.resolve(request)).isEqualTo("10.0.0.1");
        request.addHeader("X-Forwarded-For", " ,  , ");
        assertThat(resolver.resolve(request)).isEqualTo("10.0.0.1");
    }

    @Test
    void usesTheRightmostNonemptyHopAndIgnoresForgedEarlierHops() {
        MockHttpServletRequest request = request();
        request.addHeader("X-Forwarded-For", "forged, 192.0.2.5,  , ");
        assertThat(resolver.resolve(request)).isEqualTo("192.0.2.5");
    }

    @Test
    void boundsTheStoredSourceKey() {
        MockHttpServletRequest request = request();
        request.addHeader("X-Forwarded-For", "x".repeat(200));
        assertThat(resolver.resolve(request)).isEqualTo("x".repeat(64));
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
        return request;
    }
}
