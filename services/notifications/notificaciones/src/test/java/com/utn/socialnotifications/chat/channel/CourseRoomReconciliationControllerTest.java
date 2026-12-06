package com.utn.socialnotifications.chat.channel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * HU3/29 T05 acceptance of the endpoint: only an end user with the ADMIN role may run the pass, and it
 * writes nothing unless it is asked to.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
class CourseRoomReconciliationControllerTest {

    private static final String PATH = "/api/chat/admin/course-rooms/reconcile";
    private static final UUID ORGANIZATION_ID = Organizations.ORG_A;

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @MockitoBean
    private CourseRoomReconciler reconciler;

    private HttpResponse<String> post(final String query, final Map<String, String> headers)
            throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + PATH + query))
                .POST(HttpRequest.BodyPublishers.noBody());
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, String> user(final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, UUID.randomUUID().toString(),
                IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString(),
                IdentityHeaders.USER_ROLES, roles);
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        assertEquals(401, post("", Map.of()).statusCode());
        verify(reconciler, never()).reconcile(anyBoolean(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAUserWithoutTheAdminRole() throws Exception {
        assertEquals(403, post("", user("STUDENT")).statusCode());
        verify(reconciler, never()).reconcile(anyBoolean(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void runsAsADryRunByDefaultAndReturnsTheReport() throws Exception {
        final UUID failed = UUID.randomUUID();
        when(reconciler.reconcile(true, ORGANIZATION_ID)).thenReturn(new CourseRoomReconciliationReport(true, 4, 1, 1, 1, 1,
                List.of(new CourseRoomReconciliationReport.Failure(failed, "IllegalStateException: boom"))));

        final HttpResponse<String> response = post("", user("ADMIN"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"dry_run\":true"));
        assertTrue(response.body().contains("\"processed\":4"));
        assertTrue(response.body().contains("\"created\":1"));
        assertTrue(response.body().contains("\"realigned\":1"));
        assertTrue(response.body().contains("\"skipped\":1"));
        assertTrue(response.body().contains("\"failed\":1"));
        assertTrue(response.body().contains(failed.toString()));
        verify(reconciler).reconcile(true, ORGANIZATION_ID);
    }

    @Test
    void writesOnlyWhenDryRunIsFalse() throws Exception {
        when(reconciler.reconcile(false, ORGANIZATION_ID))
                .thenReturn(new CourseRoomReconciliationReport(false, 0, 0, 0, 0, 0, List.of()));

        final HttpResponse<String> response = post("?dry_run=false", user("ADMIN"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"dry_run\":false"));
        verify(reconciler).reconcile(false, ORGANIZATION_ID);
    }
}
