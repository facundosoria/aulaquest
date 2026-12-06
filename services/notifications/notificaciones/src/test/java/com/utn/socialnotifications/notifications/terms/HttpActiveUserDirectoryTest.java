package com.utn.socialnotifications.notifications.terms;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * Unit tests for {@link HttpActiveUserDirectory}, the tpi-users {@code GET /api/users/active-ids} adapter.
 */
@DisplayName("#223 - tpi-users active user ids adapter")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class HttpActiveUserDirectoryTest {

    private static final String URL = "http://gateway:9000/api/users/active-ids";
    private static final String AUDIENCE = "users-service";
    private static final String TOKEN = "tok";
    private static final UUID STUDENT = UUID.fromString("00000000-0000-4000-8000-0000000000b1");
    private static final UUID PROFESSOR = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    private MockRestServiceServer server;
    private ServiceTokenProvider tokenProvider;
    private HttpActiveUserDirectory directory;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.createServer(restTemplate);
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.token(AUDIENCE, List.of(HttpActiveUserDirectory.SCOPE_ACTIVE_IDS), null, null)).thenReturn(TOKEN);
        directory = new HttpActiveUserDirectory(URL, AUDIENCE, restTemplate, 3, tokenProvider);
    }

    @Test
    @DisplayName("is configured, so the fan-out runs")
    void reportsItselfAsConfigured() {
        assertTrue(directory.isConfigured());
    }

    @Test
    @DisplayName("asks for a page with the active-ids scope and reads its ids")
    void readsAPage() {
        server.expect(requestTo(URL + "?page=0&size=2"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(page(0, 2, 3, 2, "\"" + STUDENT + "\",\"" + PROFESSOR + "\""),
                        MediaType.APPLICATION_JSON));

        ActiveUserDirectory.ActiveUserPage result = directory.fetch(0, 2);

        server.verify();
        assertEquals(List.of(STUDENT, PROFESSOR), result.userIds());
        assertFalse(result.last());
        verify(tokenProvider).token(AUDIENCE, List.of(HttpActiveUserDirectory.SCOPE_ACTIVE_IDS), null, null);
    }

    @Test
    @DisplayName("adds the owning organization to the query and on-behalf-of token")
    void readsAnOrganizationScopedPage() {
        when(tokenProvider.token(AUDIENCE, List.of(HttpActiveUserDirectory.SCOPE_ACTIVE_IDS), null, ORGANIZATION))
                .thenReturn(TOKEN);
        server.expect(requestTo(URL + "?page=0&size=2&organization_id=" + ORGANIZATION))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(page(0, 2, 1, 1, "\"" + STUDENT + "\""), MediaType.APPLICATION_JSON));

        assertEquals(List.of(STUDENT), directory.fetch(0, 2, ORGANIZATION).userIds());

        server.verify();
        verify(tokenProvider).token(AUDIENCE, List.of(HttpActiveUserDirectory.SCOPE_ACTIVE_IDS), null, ORGANIZATION);
    }

    @Test
    @DisplayName("marks the page whose number reaches total_pages as the last one")
    void lastPageFromTotalPages() {
        server.expect(requestTo(URL + "?page=1&size=2"))
                .andRespond(withSuccess(page(1, 2, 3, 2, "\"" + STUDENT + "\""), MediaType.APPLICATION_JSON));

        assertTrue(directory.fetch(1, 2).last());
    }

    @Test
    @DisplayName("an empty page is the last one")
    void emptyPageIsLast() {
        server.expect(requestTo(URL + "?page=0&size=100"))
                .andRespond(withSuccess(page(0, 100, 0, 0, ""), MediaType.APPLICATION_JSON));

        ActiveUserDirectory.ActiveUserPage result = directory.fetch(0, 100);

        assertTrue(result.userIds().isEmpty());
        assertTrue(result.last());
    }

    @Test
    @DisplayName("never asks for more than 500 ids per page")
    void clampsThePageSize() {
        server.expect(requestTo(URL + "?page=0&size=500"))
                .andRespond(withSuccess(page(0, 500, 1, 1, "\"" + STUDENT + "\""), MediaType.APPLICATION_JSON));

        directory.fetch(0, 5000);

        server.verify();
    }

    @Test
    @DisplayName("also accepts content items as objects with id or user_id, and skips ids that are not UUIDs")
    void acceptsObjectItems() {
        server.expect(requestTo(URL + "?page=0&size=10"))
                .andRespond(withSuccess(page(0, 10, 3, 1,
                        "{\"id\":\"" + STUDENT + "\"},{\"user_id\":\"" + PROFESSOR + "\"},\"not-a-uuid\""),
                        MediaType.APPLICATION_JSON));

        assertEquals(List.of(STUDENT, PROFESSOR), directory.fetch(0, 10).userIds());
    }

    @Test
    @DisplayName("reads the organization of each id from items, and leaves platform accounts without one")
    void readsTheOrganizationOfEachId() {
        final UUID organization = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        server.expect(requestTo(URL + "?page=0&size=10"))
                .andRespond(withSuccess("{\"content\":[\"" + STUDENT + "\",\"" + PROFESSOR + "\"],"
                        + "\"items\":[{\"user_id\":\"" + STUDENT + "\",\"organization_id\":\"" + organization + "\"},"
                        + "{\"user_id\":\"" + PROFESSOR + "\",\"organization_id\":null}],"
                        + "\"page\":0,\"size\":10,\"total_elements\":2,\"total_pages\":1}",
                        MediaType.APPLICATION_JSON));

        final ActiveUserDirectory.ActiveUserPage result = directory.fetch(0, 10);

        assertEquals(List.of(STUDENT, PROFESSOR), result.userIds());
        assertEquals(organization, result.organizationOf(STUDENT));
        assertEquals(null, result.organizationOf(PROFESSOR));
    }

    @Test
    @DisplayName("a 401 fails at once: the token is not renewed")
    void unauthorizedIsNotRetried() {
        server.expect(ExpectedCount.once(), requestTo(URL + "?page=0&size=10"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThrows(ActiveUserDirectoryException.class, () -> directory.fetch(0, 10));
        server.verify();
    }

    @Test
    @DisplayName("retries a 503 and then reads the page")
    void retriesServerErrors() {
        server.expect(requestTo(URL + "?page=0&size=10")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(URL + "?page=0&size=10"))
                .andRespond(withSuccess(page(0, 10, 1, 1, "\"" + STUDENT + "\""), MediaType.APPLICATION_JSON));

        assertEquals(List.of(STUDENT), directory.fetch(0, 10).userIds());
        server.verify();
    }

    @Test
    @DisplayName("gives up after the configured attempts")
    void failsAfterTheRetries() {
        server.expect(ExpectedCount.times(3), requestTo(URL + "?page=0&size=10"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThrows(ActiveUserDirectoryException.class, () -> directory.fetch(0, 10));
        server.verify();
    }

    @Test
    @DisplayName("a 403 (scope not seeded on the client) fails at once")
    void forbiddenIsNotRetried() {
        server.expect(ExpectedCount.once(), requestTo(URL + "?page=0&size=10"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThrows(ActiveUserDirectoryException.class, () -> directory.fetch(0, 10));
        server.verify();
    }

    @Test
    @DisplayName("a token that cannot be obtained fails without calling tpi-users")
    void tokenFailure() {
        when(tokenProvider.token(AUDIENCE, List.of(HttpActiveUserDirectory.SCOPE_ACTIVE_IDS), null, null))
                .thenThrow(new ServiceTokenUnavailableException());

        assertThrows(ActiveUserDirectoryException.class, () -> directory.fetch(0, 10));
        server.verify();
    }

    private static String page(final int page, final int size, final long total, final int totalPages,
                               final String content) {
        return "{\"content\":[" + content + "],\"page\":" + page + ",\"size\":" + size
                + ",\"total_elements\":" + total + ",\"total_pages\":" + totalPages + "}";
    }
}
