package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import org.junit.jupiter.api.Test;

import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** The bootstrap creation and exchange answers are never cached, including their errors. */
class TeacherGitBootstrapNoStoreFilterTest {

    private static final String PRIVATE = "/api/practical-challenge";
    private static final String CREATION = PRIVATE + "/challenges/challenge-1/git-local/authorizations";
    private static final String EXCHANGE = PRIVATE + "/git-local/bootstrap/exchange";

    private final TeacherGitBootstrapNoStoreFilter filter = new TeacherGitBootstrapNoStoreFilter(PRIVATE);

    @Test
    void marksTheCreationAndExchangeAnswersNoStore() throws Exception {
        assertNoStore("POST", CREATION);
        assertNoStore("POST", CREATION + "/");
        assertNoStore("POST", EXCHANGE);
        assertNoStore("POST", EXCHANGE + "/");
    }

    @Test
    void leavesTheExistingListAndUnrelatedRoutesUntouched() throws Exception {
        assertNotMarked("GET", CREATION);
        assertNotMarked("DELETE", CREATION + "/some-id");
        assertNotMarked("POST", PRIVATE + "/git-local/credential-groups");
        assertNotMarked("POST", "/api/practical-challenge/other");
    }

    @Test
    void normalizesAPrivatePrefixWithATrailingSlash() throws Exception {
        TeacherGitBootstrapNoStoreFilter slashFilter = new TeacherGitBootstrapNoStoreFilter(PRIVATE + "/");
        MockHttpServletResponse response = perform(slashFilter, "POST", EXCHANGE);
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    }

    private void assertNoStore(String method, String uri) throws Exception {
        assertThat(perform(filter, method, uri).getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    }

    private void assertNotMarked(String method, String uri) throws Exception {
        assertThat(perform(filter, method, uri).getHeader(HttpHeaders.CACHE_CONTROL)).isNull();
    }

    private static MockHttpServletResponse perform(TeacherGitBootstrapNoStoreFilter subject, String method,
            String uri) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        subject.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
