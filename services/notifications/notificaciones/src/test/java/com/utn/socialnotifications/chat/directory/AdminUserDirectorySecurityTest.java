package com.utn.socialnotifications.chat.directory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalMatchers.not;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;


import com.utn.socialnotifications.common.security.IdentityHeaders;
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
 * HU3/5 T04 acceptance: the global user search requires an end user holding the ADMIN role, and the
 * result is served through the Users directory port.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
class AdminUserDirectorySecurityTest {

    private static final String PATH = "/api/chat/admin/users?q=ada&page=0&size=20";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @MockitoBean
    private UserDirectoryPort directoryPort;

    private HttpResponse<String> search(final Map<String, String> headers) throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH)).GET();
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static final UUID ORG = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static Map<String, String> user(final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, UUID.randomUUID().toString(),
                IdentityHeaders.USER_ROLES, roles,
                IdentityHeaders.ORGANIZATION_ID, ORG.toString());
    }

    private static Map<String, String> userWithoutOrganization(final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, UUID.randomUUID().toString(),
                IdentityHeaders.USER_ROLES, roles);
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        assertEquals(401, search(Map.of()).statusCode());
    }

    @Test
    void rejectsAUserWithoutTheAdminRole() throws Exception {
        assertEquals(403, search(user("STUDENT")).statusCode());
    }

    @Test
    void rejectsAServicePrincipal() throws Exception {
        Map<String, String> headers = Map.of(IdentityHeaders.PRINCIPAL_TYPE, "service",
                IdentityHeaders.SERVICE_ID, "notifications-worker",
                IdentityHeaders.SERVICE_SCOPES, "MS",
                IdentityHeaders.ORGANIZATION_ID, ORG.toString());

        assertEquals(403, search(headers).statusCode());
        verifyNoInteractions(directoryPort);
    }

    @Test
    void allowsAnAdminAndServesTheSearch() throws Exception {
        final DirectoryEntry entry = new DirectoryEntry(UUID.randomUUID(), "Ada", "Lovelace",
                "Ada Lovelace", "123", "ada@example.com", "STUDENT", "ACTIVE");
        when(directoryPort.search(anyString(), anyInt(), anyInt(), eq(ORG)))
                .thenReturn(new DirectorySearchPage(List.of(entry), 0, 20, 1, 1));

        final HttpResponse<String> response = search(user("ADMIN"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Ada Lovelace"));
    }

    @Test
    void searchesOnlyInsideTheCallersOrganization() throws Exception {
        final UUID other = UUID.fromString("22222222-2222-4222-8222-222222222222");
        when(directoryPort.search(anyString(), anyInt(), anyInt(), eq(other)))
                .thenReturn(new DirectorySearchPage(List.of(), 0, 20, 0, 0));

        assertEquals(200, search(Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, UUID.randomUUID().toString(), IdentityHeaders.USER_ROLES, "ADMIN",
                IdentityHeaders.ORGANIZATION_ID, other.toString())).statusCode());

        verify(directoryPort).search(anyString(), anyInt(), anyInt(), eq(other));
        verify(directoryPort, never()).search(anyString(), anyInt(), anyInt(), not(eq(other)));
    }

    @Test
    void anAdminWithoutOrganizationContextGetsNotFound() throws Exception {
        assertEquals(404, search(userWithoutOrganization("ADMIN")).statusCode());

        verifyNoInteractions(directoryPort);
    }
}
