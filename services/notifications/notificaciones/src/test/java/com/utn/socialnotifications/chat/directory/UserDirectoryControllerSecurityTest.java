package com.utn.socialnotifications.chat.directory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Security and integration tests for {@link UserDirectoryController} (L4).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
class UserDirectoryControllerSecurityTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @MockitoBean
    private UserDirectoryPort directoryPort;

    @Autowired(required = false)
    private CacheManager cacheManager;

    @BeforeEach
    void clearCache() {
        if (cacheManager != null) {
            final Cache searchCache = cacheManager.getCache(UserDirectoryCacheConfig.SEARCH);
            if (searchCache != null) {
                searchCache.clear();
            }
            final Cache lookupCache = cacheManager.getCache(UserDirectoryCacheConfig.LOOKUP);
            if (lookupCache != null) {
                lookupCache.clear();
            }
        }
    }

    private HttpResponse<String> get(final String path, final Map<String, String> headers)
            throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, String> user(final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, UUID.randomUUID().toString(),
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString(),
                IdentityHeaders.USER_ROLES, roles);
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        final String path = "/api/notifications/chat/directory/users?q=anon&page=0&size=20";
        assertEquals(401, get(path, Map.of()).statusCode());
    }

    @Test
    void allowsTeacherAndServesTheSearch() throws Exception {
        final String path = "/api/notifications/chat/directory/users?q=teacher-query&page=0&size=20";
        final DirectoryEntry entry = new DirectoryEntry(UUID.randomUUID(), "Ada", "Lovelace",
                "Ada Lovelace", "123", "ada@example.com", "STUDENT", "ACTIVE");
        when(directoryPort.search(anyString(), anyInt(), anyInt(), any(UUID.class)))
                .thenReturn(new DirectorySearchPage(List.of(entry), 0, 20, 1, 1));

        final HttpResponse<String> response = get(path, user("TEACHER"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Ada Lovelace"));
    }

    @Test
    void allowsStudentAndServesTheSearch() throws Exception {
        final String path = "/api/notifications/chat/directory/users?q=student-query&page=0&size=20";
        final DirectoryEntry entry = new DirectoryEntry(UUID.randomUUID(), "Alan", "Turing",
                "Alan Turing", "456", "alan@example.com", "STUDENT", "ACTIVE");
        when(directoryPort.search(anyString(), anyInt(), anyInt(), any(UUID.class)))
                .thenReturn(new DirectorySearchPage(List.of(entry), 0, 20, 1, 1));

        final HttpResponse<String> response = get(path, user("STUDENT"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Alan Turing"));
    }

    @Test
    void allowsTeacherLookupById() throws Exception {
        final UUID targetId = UUID.randomUUID();
        final DirectoryLookup lookup = new DirectoryLookup(targetId, "STUDENT", "ACTIVE",
                "Ada", "Lovelace", "Ada Lovelace");
        when(directoryPort.lookup(any(UUID.class), any(UUID.class))).thenReturn(lookup);

        final String lookupPath = "/api/notifications/chat/directory/users/" + targetId;
        final HttpResponse<String> response = get(lookupPath, user("TEACHER"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Ada Lovelace"));
    }
}
