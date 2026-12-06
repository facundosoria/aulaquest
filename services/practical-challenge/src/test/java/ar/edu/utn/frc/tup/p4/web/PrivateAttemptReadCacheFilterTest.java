package ar.edu.utn.frc.tup.p4.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PrivateAttemptReadCacheFilterTest {
    private final PrivateAttemptReadCacheFilter filter = new PrivateAttemptReadCacheFilter("/private");

    @Test
    void protectsEveryPrivateAttemptReadIncludingErrorsAndContextPaths() throws Exception {
        for (String read : List.of("/attempts/attempt", "/attempts/attempt/correction",
                "/attempts/attempt/correction/summary", "/attempts/attempt/corrections/correction-id",
                "/attempts/attempt/submission", "/attempts/attempt/submission/files",
                "/attempts/attempt/submission/diff", "/attempts/attempt/code-reviews",
                "/assessment/attempts/attempt/grade-adjustments",
                "/assessment/attempts/attempt/regrades", "/assessment/attempts/attempt/regrades/regrade-id",
                "/assessment/attempts/attempt/code-reviews",
                "/assessment/attempts/attempt/code-reviews/published")) {
            for (int status : List.of(200, 403, 404, 409, 413, 503)) {
                var request = new MockHttpServletRequest("GET", "/context/private" + read);
                request.setContextPath("/context");
                var response = new MockHttpServletResponse();
                filter.doFilter(request, response, (incoming, outgoing) -> {
                    assertEquals("no-store", ((MockHttpServletResponse) outgoing).getHeader(HttpHeaders.CACHE_CONTROL));
                    ((MockHttpServletResponse) outgoing).setStatus(status);
                });
                assertEquals("no-store", response.getHeader(HttpHeaders.CACHE_CONTROL));
                assertEquals(status, response.getStatus());
            }
        }
    }

    @Test
    void doesNotChangeOtherRoutes() throws Exception {
        for (String path : List.of("/public/attempts/attempt/submission", "/private/attempts/attempt/workspace/files",
                "/private/attempts/attempt/submission/files/extra",
                "/private/assessment/attempts/attempt/grade-adjustments/extra",
                "/private/assessment/attempts/attempt/regrades/regrade-id/extra")) {
            var response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", path), response, (incoming, outgoing) -> { });
            assertNull(response.getHeader(HttpHeaders.CACHE_CONTROL));
        }
    }

    @Test
    void onlyMarksReads() throws Exception {
        for (String method : List.of("POST", "PATCH", "DELETE")) {
            var response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest(method, "/private/attempts/attempt"), response,
                    (incoming, outgoing) -> { });
            assertNull(response.getHeader(HttpHeaders.CACHE_CONTROL));
        }
    }
}
